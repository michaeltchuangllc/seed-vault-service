package io.github.michaeltchuangllc.seedvault.sdk.domain.model

import android.net.Uri

/**
 * Represents a Solana account derived from a seed.
 */
data class SolanaAccount(
    val accountId: Long,
    val name: String,
    val derivationPath: Uri,
    val publicKeyEncoded: String,
    val balance: Double? = null, // Balance in SOL, null if not fetched
)

/**
 * Represents an authorized seed in the Seed Vault with its derived accounts.
 */
data class SolanaSeed(
    val authToken: Long,
    val name: String,
    val authPurpose: Int,
    val isBackedUp: Boolean,
    val accounts: List<SolanaAccount>,
)

/**
 * One payload of a batch signing request and the accounts that sign it.
 *
 * @param payloadBase64 a serialized Solana transaction message, or the message bytes for message signing
 * @param derivationPaths the accounts that sign this payload ([SolanaAccount.derivationPath]); one signature each
 */
data class SolanaSigningRequest(
    val payloadBase64: String,
    val derivationPaths: List<Uri>,
)

/**
 * Implementation limits for the Seed Vault.
 */
data class SeedVaultLimits(
    val maxSigningRequests: Int,
    val maxRequestedSignatures: Int,
    val maxRequestedPublicKeys: Int,
    val firstRequestedPublicKey: String,
    val lastRequestedPublicKey: String,
)
