package io.github.michaeltchuangllc.seedvault.sdk.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import io.github.michaeltchuangllc.seedvault.sdk.SeedVaultServiceConstants
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.LightClientStatus
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultSeed
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.StateProof
import io.github.michaeltchuangllc.seedvault.service.ISeedVaultService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Client helper for binding to Seed Vault Service over AIDL.
 */
class SeedVaultServiceClient(
    private val context: Context,
) {
    private var service: ISeedVaultService? = null
    private var connection: ServiceConnection? = null
    private val _connected = MutableStateFlow(false)

    /**
     * Whether calls can reach the service right now. It turns false when the service goes away, for example
     * when Seed Vault Service is updated or its process dies; [bindAsync] connects again.
     */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Bind to the service, or return the existing connection. A connection whose service went away is
     * replaced, so calling this before each use is enough to recover from an update of Seed Vault Service.
     * Throws if the service app is not installed or this app lacks the ACCESS_SEED_VAULT permission.
     */
    suspend fun bindAsync(): ISeedVaultService =
        suspendCancellableCoroutine { continuation ->
            service?.let {
                continuation.resume(it)
                return@suspendCancellableCoroutine
            }
            // Bound but the service is gone: start over rather than keep a second binding
            unbind()

            val newConnection =
                object : ServiceConnection {
                    override fun onServiceConnected(
                        name: ComponentName?,
                        binder: IBinder?,
                    ) {
                        Log.d(TAG, "Service connected")
                        val svc = ISeedVaultService.Stub.asInterface(binder)
                        service = svc
                        _connected.value = true
                        if (continuation.isActive) continuation.resume(svc)
                    }

                    /** The process died; Android binds again by itself when the service restarts. */
                    override fun onServiceDisconnected(name: ComponentName?) {
                        Log.d(TAG, "Service disconnected")
                        service = null
                        _connected.value = false
                    }

                    /** The binding will not come back (e.g. Seed Vault Service was updated): drop it. */
                    override fun onBindingDied(name: ComponentName?) {
                        Log.d(TAG, "Service binding died")
                        if (connection === this) unbind()
                        if (continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException("Seed Vault Service binding died"))
                        }
                    }

                    override fun onNullBinding(name: ComponentName?) {
                        Log.w(TAG, "Service returned no binder")
                        if (connection === this) unbind()
                        if (continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException("Seed Vault Service returned no binder"))
                        }
                    }
                }

            val intent =
                Intent(SeedVaultServiceConstants.ACTION_SEED_VAULT_SERVICE).apply {
                    setPackage(SeedVaultServiceConstants.PACKAGE)
                }
            try {
                if (context.bindService(intent, newConnection, Context.BIND_AUTO_CREATE)) {
                    connection = newConnection
                    continuation.invokeOnCancellation { unbind() }
                } else {
                    // bindService keeps a pending connection even when it returns false
                    context.unbindService(newConnection)
                    continuation.resumeWithException(
                        IllegalStateException("Could not bind to Seed Vault Service"),
                    )
                }
            } catch (e: SecurityException) {
                continuation.resumeWithException(e)
            }
        }

    fun unbind() {
        service = null
        _connected.value = false
        val current = connection ?: return
        connection = null
        try {
            context.unbindService(current)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Not bound to service", e)
        }
    }

    fun isConnected(): Boolean = service != null

    private fun requireService(): ISeedVaultService =
        service ?: throw IllegalStateException("Not connected to Seed Vault Service. Call bindAsync() first.")

    /** Seeds the user has authorized this app to use. */
    fun getAuthorizedSeeds(): List<SeedVaultSeed> = json.decodeFromString(requireService().authorizedSeeds)

    /**
     * Sign [data] with the Falcon-1024 key of the account at [address]. Throws SecurityException if
     * this app is not authorized for the address.
     */
    fun signBytes(
        address: String,
        data: ByteArray,
    ): ByteArray? = requireService().signBytes(address, data)

    /**
     * Sign an unsigned Algorand [transaction] (msgpack, as built by [AlgorandTransactions] or any other
     * builder) with the account at [address], which must be its sender. Returns the signed transaction,
     * ready to send to algod. Throws SecurityException if this app is not authorized for the address or
     * the user has not approved this transaction, IllegalArgumentException if the bytes are not a
     * transaction from [address].
     */
    fun signTransaction(
        address: String,
        transaction: ByteArray,
    ): ByteArray? = requireService().signTransaction(address, transaction)

    /**
     * Derive [length] bytes for [address] that only this seed can produce, e.g. the private key of a
     * passkey. Same result every time for the same inputs, also after a restore from the seed phrase.
     * Check [io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultAccount.supportsKeyDerivation] first.
     *
     * [domain] must start with [SeedVaultServiceConstants.DERIVE_DOMAIN_PREFIX]. [info] is your context,
     * e.g. origin, user handle and a counter. Always needs the user: start [confirmDeriveKeyMaterialIntent]
     * with the same values and call this after RESULT_OK. Throws SecurityException without an approval or
     * authorization, IllegalArgumentException for a refused value, UnsupportedOperationException if the
     * seed cannot derive, and also when the installed Seed Vault app is too old to have this method.
     */
    fun deriveKeyMaterial(
        address: String,
        domain: String,
        info: ByteArray,
        length: Int = SeedVaultServiceConstants.DERIVE_MAX_LENGTH,
    ): ByteArray? =
        try {
            requireService().deriveKeyMaterial(address, domain, info, length)
        } catch (e: android.os.RemoteException) {
            throw UnsupportedOperationException("This Seed Vault app does not support deriveKeyMaterial", e)
        }

    /**
     * What the Seed Vault light client has verified for [network] ("TESTNET" or "MAINNET"). Needs only the
     * ACCESS_SEED_VAULT permission. Most apps should use
     * [io.github.michaeltchuangllc.seedvault.sdk.data.repository.LightClientRepository], which also fetches the state
     * proofs. Throws IllegalStateException if the Trusty applet cannot run it, and UnsupportedOperationException
     * if the installed Seed Vault app is too old to have a light client.
     */
    fun getLightClientStatus(network: String): LightClientStatus = lightClient { json.decodeFromString(it.getLightClientStatus(network)) }

    /** Starts the light client of [network] from the state proof the vault knows. Does nothing if it already runs. */
    fun startLightClient(network: String): LightClientStatus = lightClient { json.decodeFromString(it.startLightClient(network)) }

    /**
     * Throws away what the light client of [network] has verified and starts it again from the state proof the
     * vault knows. For a light client that is stuck.
     */
    fun resetLightClient(network: String): LightClientStatus = lightClient { json.decodeFromString(it.resetLightClient(network)) }

    /**
     * Has the light client of [network] verify [stateProof], which must be the one for its next interval
     * (`nextRound` to `nextRound + intervalSize - 1` of the status). Throws IllegalArgumentException if it is
     * for another interval and IllegalStateException if the applet does not accept it.
     */
    fun advanceLightClient(
        network: String,
        stateProof: StateProof,
    ): LightClientStatus =
        lightClient { json.decodeFromString(it.advanceLightClient(network, json.encodeToString(stateProof.message), stateProof.proof)) }

    private fun <T> lightClient(call: (ISeedVaultService) -> T): T =
        try {
            call(requireService())
        } catch (e: android.os.RemoteException) {
            throw UnsupportedOperationException("This Seed Vault app does not support the light client", e)
        }

    /** Intent for the authorization screen. Start it with startActivityForResult. */
    fun authorizeAppIntent(): Intent =
        Intent(SeedVaultServiceConstants.ACTION_AUTHORIZE_APP).apply {
            setPackage(SeedVaultServiceConstants.PACKAGE)
        }

    /**
     * Intent for the screen where the user approves signing [data] and verifies themselves. Start it
     * with startActivityForResult and call [signBytes] with the same values after RESULT_OK.
     */
    fun confirmSignBytesIntent(
        address: String,
        data: ByteArray,
    ): Intent = confirmSignIntent(address).putExtra(SeedVaultServiceConstants.EXTRA_DATA, data)

    /**
     * Same for [signTransaction]: the user is shown what the transaction does. Pass the same
     * [transaction] to [signTransaction] after RESULT_OK.
     */
    fun confirmSignTransactionIntent(
        address: String,
        transaction: ByteArray,
    ): Intent = confirmSignIntent(address).putExtra(SeedVaultServiceConstants.EXTRA_TRANSACTION, transaction)

    /**
     * One confirmation for several transactions of [address], e.g. the transactions of an Algorand group.
     * After RESULT_OK call [signTransaction] for each of them within a minute, with exactly these bytes.
     * Needs a Seed Vault app that has this ([SeedVaultServiceConstants.EXTRA_TRANSACTIONS]); an older one refuses
     * the screen, so fall back to [confirmSignTransactionIntent] for each transaction.
     */
    fun confirmSignTransactionsIntent(
        address: String,
        transactions: List<ByteArray>,
    ): Intent {
        require(transactions.isNotEmpty() && transactions.size <= SeedVaultServiceConstants.MAX_BATCH_TRANSACTIONS) {
            "A confirmation covers 1 to ${SeedVaultServiceConstants.MAX_BATCH_TRANSACTIONS} transactions"
        }
        return confirmSignIntent(address).putStringArrayListExtra(
            SeedVaultServiceConstants.EXTRA_TRANSACTIONS,
            ArrayList(transactions.map { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }),
        )
    }

    /** Same for [deriveKeyMaterial]: pass the same values to it after RESULT_OK. */
    fun confirmDeriveKeyMaterialIntent(
        address: String,
        domain: String,
        info: ByteArray,
        length: Int = SeedVaultServiceConstants.DERIVE_MAX_LENGTH,
    ): Intent =
        confirmSignIntent(address)
            .putExtra(SeedVaultServiceConstants.EXTRA_DOMAIN, domain)
            .putExtra(SeedVaultServiceConstants.EXTRA_INFO, info)
            .putExtra(SeedVaultServiceConstants.EXTRA_LENGTH, length)

    private fun confirmSignIntent(address: String): Intent =
        Intent(SeedVaultServiceConstants.ACTION_CONFIRM_SIGN)
            .setPackage(SeedVaultServiceConstants.PACKAGE)
            .putExtra(SeedVaultServiceConstants.EXTRA_ADDRESS, address)

    private companion object {
        const val TAG = "SeedVaultServiceClient"
    }
}
