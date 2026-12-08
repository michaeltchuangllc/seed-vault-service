package io.github.michaeltchuangllc.seedvault.service.remote

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.util.Base64
import io.github.michaeltchuangllc.seedvault.service.ISeedVaultService
import io.github.michaeltchuangllc.seedvault.service.data.lightclient.LightClientEngine
import io.github.michaeltchuangllc.seedvault.service.data.lightclient.LightClientNetwork
import io.github.michaeltchuangllc.seedvault.service.data.lightclient.LightClientProgress
import io.github.michaeltchuangllc.seedvault.service.data.lightclient.StateProofInput
import io.github.michaeltchuangllc.seedvault.service.data.settings.AutosignSettings
import io.github.michaeltchuangllc.seedvault.service.domain.model.AUTOSIGN_ADDRESS_INDEX
import io.github.michaeltchuangllc.seedvault.service.domain.model.VaultSeed
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.DeriveKeyMaterial
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GetPublicKey
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GetSeeds
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.SignBytes
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.SignTransaction
import io.github.michaeltchuangllc.seedvault.service.domain.vault.KeyDerivation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.android.ext.android.inject

/**
 * Bound service behind [ISeedVaultService]. Every call is checked against the app that made it:
 * it needs the ACCESS_SEED_VAULT permission, and can only see and sign with the accounts of seeds it
 * was authorized for by the user. The app is identified by its Binder uid, never by anything it passes in.
 *
 * Signing with a seed's human sign address always needs an approval from the confirm sign screen.
 * Signing with its autosign address does not while the user allows autosign, and does otherwise.
 */
class SeedVaultService : Service() {
    private val getSeeds: GetSeeds by inject()
    private val getPublicKey: GetPublicKey by inject()
    private val signBytesUseCase: SignBytes by inject()
    private val signTransactionUseCase: SignTransaction by inject()
    private val deriveKeyMaterialUseCase: DeriveKeyMaterial by inject()
    private val signApprovals: SignApprovalCoordinator by inject()
    private val transactionDecoder: TransactionDecoder by inject()
    private val autosignSettings: AutosignSettings by inject()
    private val lightClients: List<LightClientEngine> by inject()

    override fun onBind(intent: Intent?): IBinder = binder

    private val binder =
        object : ISeedVaultService.Stub() {
            override fun isServiceReady(): Boolean {
                enforceCallerPermission()
                return true
            }

            override fun getAuthorizedSeeds(): String {
                val packages = callerPackages()
                return runBlocking(Dispatchers.IO) {
                    val seeds = authorizedSeeds(packages).map { it.toRemoteSeed() }
                    Json.encodeToString(seeds)
                }
            }

            override fun signBytes(
                address: String,
                data: ByteArray,
            ): ByteArray? {
                val packages = callerPackages()
                return runBlocking(Dispatchers.IO) {
                    val index = requireAuthorized(packages, address)
                    requireUserApproval(packages, index, SignOperation.bytes(address, data))
                    signBytesUseCase(address, data)
                }
            }

            override fun signTransaction(
                address: String,
                transaction: ByteArray,
            ): ByteArray? {
                val packages = callerPackages()
                // A malformed request is the caller's mistake, not a signing failure
                val decoded =
                    transactionDecoder.decode(transaction)
                        ?: throw IllegalArgumentException("The bytes are not an Algorand transaction")
                require(decoded.sender == address) { "The transaction sender is not $address" }
                return runBlocking(Dispatchers.IO) {
                    val index = requireAuthorized(packages, address)
                    requireUserApproval(packages, index, SignOperation.transaction(address, transaction))
                    signTransactionUseCase(address, transaction)
                }
            }

            override fun deriveKeyMaterial(
                address: String,
                domain: String,
                info: ByteArray,
                length: Int,
            ): ByteArray? {
                val packages = callerPackages()
                // A refused request is the caller's mistake, so it is checked before anything is looked up
                KeyDerivation.requireValid(domain, info, length)
                return runBlocking(Dispatchers.IO) {
                    val index = requireAuthorized(packages, address)
                    // Same rule as a signature with the account: the autosign account needs no approval while autosign is on
                    requireUserApproval(packages, index, SignOperation.deriveKeyMaterial(address, domain, info, length))
                    deriveKeyMaterialUseCase(address, domain, info, length)
                }
            }

            override fun getLightClientStatus(network: String): String {
                enforceCallerPermission()
                val engine = lightClient(network)
                return lightClientCall(engine) { engine.progress() }
            }

            override fun startLightClient(network: String): String {
                enforceCallerPermission()
                val engine = lightClient(network)
                return lightClientCall(engine) { engine.start() }
            }

            override fun resetLightClient(network: String): String {
                enforceCallerPermission()
                val engine = lightClient(network)
                return lightClientCall(engine) { engine.reset() }
            }

            override fun advanceLightClient(
                network: String,
                message: String,
                stateProof: ByteArray,
            ): String {
                enforceCallerPermission()
                val engine = lightClient(network)
                val parsed =
                    try {
                        Json.decodeFromString<RemoteStateProofMessage>(message)
                    } catch (e: SerializationException) {
                        throw IllegalArgumentException("The state proof message is not valid", e)
                    }
                val input =
                    StateProofInput(
                        blockHeadersCommitment = Base64.decode(parsed.blockHeadersCommitment, Base64.DEFAULT),
                        votersCommitment = Base64.decode(parsed.votersCommitment, Base64.DEFAULT),
                        lnProvenWeight = parsed.lnProvenWeight,
                        firstAttestedRound = parsed.firstAttestedRound,
                        lastAttestedRound = parsed.lastAttestedRound,
                    )
                return lightClientCall(engine) { engine.advance(input, stateProof) }
            }
        }

    private fun lightClient(network: String): LightClientEngine {
        val known =
            LightClientNetwork.entries.firstOrNull { it.name == network } ?: throw IllegalArgumentException("Unknown network $network")
        return lightClients.first { it.network == known }
    }

    /**
     * Runs a light client command and returns the status as JSON. Mistakes of the caller keep their type,
     * any other failure (no applet, a proof the program refuses) is an IllegalStateException with the reason.
     */
    private fun lightClientCall(
        engine: LightClientEngine,
        command: suspend () -> LightClientProgress?,
    ): String =
        try {
            val progress = runBlocking(Dispatchers.IO) { command() }
            Json.encodeToString(progress.toRemote(engine.network))
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Throwable) {
            throw IllegalStateException(e.message ?: e::class.java.simpleName)
        }

    private fun LightClientProgress?.toRemote(network: LightClientNetwork) =
        if (this == null) {
            RemoteLightClientStatus(
                network = network.name,
                started = false,
                intervalSize = LightClientNetwork.INTERVAL_SIZE,
                anchorRound = network.anchorRound,
            )
        } else {
            RemoteLightClientStatus(
                network = network.name,
                started = true,
                emulated = emulated,
                verifiedUpToRound = verifiedUpToRound,
                earliestRound = earliestRound,
                nextRound = nextRound,
                intervalSize = LightClientNetwork.INTERVAL_SIZE,
                capacity = capacity,
                lnProvenWeight = lnProvenWeight,
                votersCommitment = Base64.encodeToString(votersCommitment, Base64.NO_WRAP),
                anchorRound = network.anchorRound,
            )
        }

    private fun enforceCallerPermission() {
        if (checkCallingPermission(SeedVaultContract.PERMISSION_ACCESS_SEED_VAULT) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Requires ${SeedVaultContract.PERMISSION_ACCESS_SEED_VAULT}")
        }
    }

    /** Packages that share the uid of the caller. Only valid on the binder thread that was called. */
    private fun callerPackages(): Set<String> {
        enforceCallerPermission()
        return packageManager.getPackagesForUid(Binder.getCallingUid()).orEmpty().toSet()
    }

    /** The address index of [address] in a seed the caller is authorized for. */
    private suspend fun requireAuthorized(
        packages: Set<String>,
        address: String,
    ): Int =
        authorizedSeeds(packages).firstNotNullOfOrNull { it.indexOf(address) }
            ?: throw SecurityException("The calling app is not authorized for address $address")

    /**
     * Every signature needs one the user approved on the confirm sign screen, which the client starts
     * first. The exception is the autosign address while the user allows autosign.
     */
    private fun requireUserApproval(
        packages: Set<String>,
        addressIndex: Int,
        operation: SignOperation,
    ) {
        if (!requiresApproval(addressIndex)) return
        if (!signApprovals.consume(packages, operation)) {
            throw SecurityException("The user has not approved this signature. Start ${SeedVaultContract.ACTION_CONFIRM_SIGN} first")
        }
    }

    /** Whether a signature with the account at [addressIndex] needs the confirm sign screen right now. */
    private fun requiresApproval(addressIndex: Int): Boolean = !(addressIndex == AUTOSIGN_ADDRESS_INDEX && autosignSettings.isEnabled.value)

    private suspend fun authorizedSeeds(packages: Set<String>): List<VaultSeed> =
        getSeeds()
            .first()
            .filter { seed -> seed.authorizedApps.any { it.packageName in packages } }

    private suspend fun VaultSeed.toRemoteSeed() =
        RemoteSeed(
            id = id,
            name = name,
            accounts =
                addresses.map { account ->
                    val publicKey =
                        checkNotNull(getPublicKey(account.address)) { "No public key for ${account.address}" }
                    RemoteAccount(
                        index = account.index,
                        address = account.address,
                        publicKey = Base64.encodeToString(publicKey, Base64.NO_WRAP),
                        isAutosign = account.isAutosign,
                        requiresApproval = requiresApproval(account.index),
                        supportsKeyDerivation = supportsKeyDerivation,
                    )
                },
        )
}
