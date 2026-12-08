package io.github.michaeltchuangllc.seedvault.sdk

/**
 * Names for reaching the Seed Vault Service app. Must match SeedVaultContract in seed-vault-service.
 */
object SeedVaultServiceConstants {
    const val PACKAGE = "io.github.michaeltchuangllc.seedvault.service"

    /** Permission needed to bind to the service. */
    const val PERMISSION_ACCESS_SEED_VAULT = "$PACKAGE.ACCESS_SEED_VAULT"

    /** Action to bind to the ISeedVaultService AIDL service. */
    const val ACTION_SEED_VAULT_SERVICE = "$PACKAGE.SEED_VAULT_SERVICE"

    /** Action of the activity where the user authorizes this app. Started with startActivityForResult. */
    const val ACTION_AUTHORIZE_APP = "$PACKAGE.AUTHORIZE_APP"

    /** Action of the activity where the user approves a signature. Started with startActivityForResult. */
    const val ACTION_CONFIRM_SIGN = "$PACKAGE.CONFIRM_SIGN"
    const val EXTRA_ADDRESS = "address"
    const val EXTRA_DATA = "data"
    const val EXTRA_TRANSACTION = "transaction"
    const val EXTRA_TRANSACTIONS = "transactions"

    /** Most transactions one confirmation covers (the size of an Algorand group). */
    const val MAX_BATCH_TRANSACTIONS = 16
    const val EXTRA_DOMAIN = "domain"
    const val EXTRA_INFO = "info"
    const val EXTRA_LENGTH = "length"

    /** Domains for deriveKeyMaterial must start with this. */
    const val DERIVE_DOMAIN_PREFIX = "passkey/"
    const val DERIVE_MIN_LENGTH = 32
    const val DERIVE_MAX_LENGTH = 64
}
