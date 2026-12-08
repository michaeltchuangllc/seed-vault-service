package io.github.michaeltchuangllc.seedvault.service.domain.model

/**
 * Address index of the standard account of a seed, the one other wallets restore from the seed
 * phrase. Every signature needs the user. Same value as the Trusty applet's `humanSignIndex()`.
 */
const val HUMAN_SIGN_ADDRESS_INDEX = 0

/**
 * Address index of the autosign account of a seed: its own key pair, derived from the same seed. When the
 * user allows autosign, apps authorized for the seed can sign with it without asking. Same value as
 * the Trusty applet's `autosignIndex()`.
 */
const val AUTOSIGN_ADDRESS_INDEX = 1

/** The address indexes every seed gets, in order. */
val SEED_ADDRESS_INDEXES = listOf(HUMAN_SIGN_ADDRESS_INDEX, AUTOSIGN_ADDRESS_INDEX)

/** One Falcon-1024 address of a seed. Each account of a seed has its own key. */
data class VaultAddress(
    val index: Int,
    val address: String,
) {
    val isAutosign get() = index == AUTOSIGN_ADDRESS_INDEX
}

/**
 * A seed stored in the vault, as shown on the Seed Vault settings screens.
 * Only display data lives here: no seed phrase, private key or derivation material.
 *
 * @param addresses the Falcon-1024 accounts of the seed, by index
 * @param supportsKeyDerivation whether apps can derive key material from the seed
 */
data class VaultSeed(
    val id: Long,
    val name: String,
    val isBackedUp: Boolean,
    val authorizedApps: List<AuthorizedApp>,
    val addresses: List<VaultAddress> = emptyList(),
    val supportsKeyDerivation: Boolean = false,
) {
    /** The human sign address, or empty for a seed that has none. */
    val address: String get() = addressAt(HUMAN_SIGN_ADDRESS_INDEX).orEmpty()

    /** The autosign address, or null for a seed that has none. */
    val autosignAddress: String? get() = addressAt(AUTOSIGN_ADDRESS_INDEX)

    fun addressAt(index: Int): String? = addresses.firstOrNull { it.index == index }?.address

    /** The index of [address] in this seed, or null if it is not one of its accounts. */
    fun indexOf(address: String): Int? = addresses.firstOrNull { it.address == address }?.index
}

/**
 * An app that is allowed to request signatures from a seed.
 *
 * @param isPrivileged privileged wallets (e.g. holding ACCESS_SEED_VAULT_PRIVILEGED) cannot be
 * revoked from the settings screen, which matches the disabled "Authorized" button in the design.
 */
data class AuthorizedApp(
    val packageName: String,
    val label: String,
    val isPrivileged: Boolean = false,
)
