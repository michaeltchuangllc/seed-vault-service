package io.github.michaeltchuangllc.seedvault.demo.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.michaeltchuangllc.seedvault.demo.ui.foundation.EventDelegate
import io.github.michaeltchuangllc.seedvault.demo.ui.foundation.EventViewModel
import io.github.michaeltchuangllc.seedvault.demo.ui.foundation.StateDelegate
import io.github.michaeltchuangllc.seedvault.demo.ui.foundation.StateViewModel
import io.github.michaeltchuangllc.seedvault.sdk.client.AlgorandPaymentClient
import io.github.michaeltchuangllc.seedvault.sdk.client.SeedVaultServiceClient
import io.github.michaeltchuangllc.seedvault.sdk.client.SolanaSeedVaultClient
import io.github.michaeltchuangllc.seedvault.sdk.client.SolanaTransferSession
import io.github.michaeltchuangllc.seedvault.sdk.data.repository.AlgorandRepository
import io.github.michaeltchuangllc.seedvault.sdk.data.repository.SolanaBalanceRepository
import io.github.michaeltchuangllc.seedvault.sdk.data.repository.SolanaBalanceRepository.Cluster
import io.github.michaeltchuangllc.seedvault.sdk.data.repository.SolanaTransferRepository
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultAccount
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultLimits
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultSeed
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SolanaAccount
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SolanaSeed
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SolanaSigningRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI State for the Wallet Service Demo screen.
 */
data class WalletServiceDemoUiState(
    val serviceConnected: Boolean = false,
    val loading: Boolean = false,
    val balanceLoading: Boolean = false, // Separate loading state for balance fetching
    val errorMessage: String? = null,
    val seedVaultSeeds: List<SeedVaultSeed> = emptyList(), // Falcon-1024 seeds from Seed Vault Service
    val signResult: String? = null,
    // Algorand (TestNet) balances in microAlgos by address, and the last payment sent
    val algorandBalances: Map<String, Long> = emptyMap(),
    val algorandBalanceLoading: Boolean = false,
    val algorandPaymentResult: String? = null,
    val algorandPaymentTxId: String? = null,
    val seeds: List<SolanaSeed> = emptyList(),
    val hasUnauthorizedSeeds: Boolean = false,
    val seedVaultLimits: SeedVaultLimits? = null,
    val totalBalance: Double? = null, // Sum of all fetched balances
    val balanceError: String? = null, // Separate error for balance operations
    // Transfer-related fields
    val transferLoading: Boolean = false,
    val transferError: String? = null,
    val lastTransferSignature: String? = null,
    // Result of the last Solana "Sign message" button press
    val solanaMessageResult: String? = null,
    // Network info
    val currentNetwork: String = "DEVNET", // Always defaults to DEVNET
)

/**
 * ViewModel for the Wallet Service Demo screen.
 * Manages connection to the wallet service and account data fetching.
 */
class WalletServiceDemoViewModel private constructor(
    application: Application,
    private val stateDelegate: StateDelegate<WalletServiceDemoUiState>,
    private val eventDelegate: EventDelegate<ViewModelEvent>,
) : AndroidViewModel(application),
    StateViewModel<WalletServiceDemoUiState> by stateDelegate,
    EventViewModel<ViewModelEvent> by eventDelegate {
    // `viewModels()` needs a constructor that takes only the Application
    constructor(application: Application) : this(application, StateDelegate(), EventDelegate())

    init {
        stateDelegate.setDefaultState(WalletServiceDemoUiState())
    }

    private val seedVaultClient = SeedVaultServiceClient(application)
    private val solanaVaultClient = SolanaSeedVaultClient(application)
    private val algorandRepository = AlgorandRepository()
    private val algorandPaymentClient = AlgorandPaymentClient(seedVaultClient, algorandRepository)
    private val balanceRepository = SolanaBalanceRepository()
    private val transferRepository = SolanaTransferRepository()

    private val transferSession = SolanaTransferSession(transferRepository)

    init {
        // Auto-connect on start
        connectToService()
        observeServiceConnection()

        // Observe Seed Vault content changes to auto-refresh UI
        observeSeedVaultContentChanges()
    }

    /**
     * Connect to the wallet service.
     */
    fun connectToService() {
        stateDelegate.updateState { it.copy(loading = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                seedVaultClient.bindAsync()
                stateDelegate.updateState {
                    it.copy(
                        serviceConnected = true,
                        errorMessage = null,
                        loading = false,
                    )
                }
            } catch (e: Exception) {
                stateDelegate.updateState {
                    it.copy(
                        serviceConnected = false,
                        errorMessage = "Failed to connect: ${e.message}\n\nIs Seed Vault Service installed, and is its permission granted?",
                        loading = false,
                    )
                }
            }
        }
    }

    /**
     * Mirrors the connection in the UI. When it drops after having worked (Seed Vault Service was updated
     * or its process died), connects again so the user does not have to tap Connect.
     */
    private fun observeServiceConnection() {
        viewModelScope.launch {
            var wasConnected = false
            seedVaultClient.connected.collect { connected ->
                stateDelegate.updateState { it.copy(serviceConnected = connected) }
                if (wasConnected && !connected) reconnect()
                wasConnected = connected
            }
        }
    }

    /**
     * Connects again after the connection dropped. While Seed Vault Service is being updated a new binding dies
     * straight away, so it waits a little longer before each try.
     */
    private fun reconnect() {
        viewModelScope.launch {
            for (attempt in 1..RECONNECT_ATTEMPTS) {
                delay(RECONNECT_DELAY_MS * attempt)
                if (seedVaultClient.isConnected()) return@launch
                Log.i("WalletServiceDemo", "Seed Vault Service connection lost, connecting again (try $attempt)")
                try {
                    seedVaultClient.bindAsync()
                    stateDelegate.updateState { it.copy(errorMessage = null) }
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("WalletServiceDemo", "Reconnect try $attempt failed", e)
                }
            }
            stateDelegate.updateState { it.copy(errorMessage = "Lost the connection to Seed Vault Service, tap Connect") }
        }
    }

    /**
     * Fetch the Falcon-1024 seeds this app is authorized to use from Seed Vault Service, then the
     * TestNet balance of each of their accounts.
     */
    fun fetchSeedVaultSeeds() {
        if (!stateDelegate.state.value.serviceConnected) {
            stateDelegate.updateState { it.copy(errorMessage = "Not connected to service") }
            return
        }

        stateDelegate.updateState { it.copy(loading = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                seedVaultClient.bindAsync()
                val seeds = withContext(Dispatchers.IO) { seedVaultClient.getAuthorizedSeeds() }
                stateDelegate.updateState {
                    it.copy(
                        seedVaultSeeds = seeds,
                        errorMessage = if (seeds.isEmpty()) "No authorized seeds. Tap Authorize Seed Access to choose seeds." else null,
                        loading = false,
                    )
                }
                if (seeds.isNotEmpty()) refreshAlgorandBalances()
            } catch (e: Exception) {
                stateDelegate.updateState {
                    it.copy(
                        errorMessage = "Failed to fetch seeds: ${e.message}",
                        loading = false,
                    )
                }
            }
        }
    }

    /**
     * Sign [SIGN_DEMO_MESSAGE] with one of a seed's addresses over AIDL and show the size and start of
     * the signature. The human sign address goes through the confirm sign screen (fingerprint); the
     * autosign address signs straight away while the user allows autosign.
     */
    fun signDemoMessage(
        seed: SeedVaultSeed,
        address: String,
    ) {
        val data = SIGN_DEMO_MESSAGE.toByteArray()
        val signer = "${seed.name} (${seed.addressLabel(address)})"
        stateDelegate.updateState { it.copy(loading = true, errorMessage = null, signResult = null) }

        signWithApproval(
            autosign = seed.signsWithoutApproval(address),
            confirmationIntent = { seedVaultClient.confirmSignBytesIntent(address, data) },
            sign = { withContext(Dispatchers.IO) { seedVaultClient.signBytes(address, data) } },
            onSigned = { signature ->
                stateDelegate.updateState {
                    it.copy(
                        signResult =
                            if (signature == null) {
                                "Signing failed for $signer"
                            } else {
                                "$signer signed \"$SIGN_DEMO_MESSAGE\": ${signature.size} bytes, " +
                                    signature.take(16).joinToString("") { b -> "%02x".format(b) } + "..."
                            },
                        loading = false,
                    )
                }
            },
            onError = { e ->
                Log.e("WalletServiceDemo", "Signing failed", e)
                stateDelegate.updateState { it.copy(errorMessage = "Failed to sign: ${e.message}", loading = false) }
            },
        )
    }

    /** Fetch the TestNet ALGO balance of every address of every authorized seed from algod. */
    fun refreshAlgorandBalances() {
        val seeds = stateDelegate.state.value.seedVaultSeeds
        if (seeds.isEmpty()) {
            stateDelegate.updateState { it.copy(errorMessage = "No authorized seeds. Tap Fetch Seeds first.") }
            return
        }

        stateDelegate.updateState { it.copy(algorandBalanceLoading = true, errorMessage = null) }

        viewModelScope.launch {
            val balances = mutableMapOf<String, Long>()
            var failed = 0
            seeds.flatMap { seed -> seed.accounts.map { it.address } }.forEach { address ->
                try {
                    balances[address] = algorandRepository.getBalanceMicroAlgos(address)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    Log.e("WalletServiceDemo", "Algorand balance failed for $address", e)
                }
            }
            stateDelegate.updateState {
                it.copy(
                    algorandBalances = it.algorandBalances + balances,
                    algorandBalanceLoading = false,
                    errorMessage = if (failed > 0) "Failed to fetch $failed Algorand balance(s)" else null,
                )
            }
        }
    }

    /**
     * Send a 0 ALGO payment from one of a seed's addresses to itself on TestNet. The SDK builds the
     * unsigned transaction, the vault signs it over signTransaction, and the SDK submits it. Approval
     * works as in [signDemoMessage].
     */
    fun sendZeroAlgoPayment(
        seed: SeedVaultSeed,
        address: String,
    ) {
        val sender = "${seed.name} (${seed.addressLabel(address)})"
        val onError = { e: Exception ->
            Log.e("WalletServiceDemo", "Algorand payment failed", e)
            stateDelegate.updateState { it.copy(errorMessage = "Algorand payment failed: ${e.message}", loading = false) }
        }
        stateDelegate.updateState {
            it.copy(loading = true, errorMessage = null, algorandPaymentResult = null, algorandPaymentTxId = null)
        }

        viewModelScope.launch {
            val payment =
                try {
                    algorandPaymentClient.preparePayment(address, address, 0L)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onError(e)
                    return@launch
                }
            signWithApproval(
                autosign = seed.signsWithoutApproval(address),
                confirmationIntent = { payment.confirmationIntent },
                sign = { algorandPaymentClient.signAndSend(payment) },
                onSigned = { txId ->
                    stateDelegate.updateState {
                        it.copy(
                            algorandPaymentResult = "$sender sent a 0 ALGO payment to itself",
                            algorandPaymentTxId = txId,
                            loading = false,
                        )
                    }
                    refreshAlgorandBalances()
                },
                onError = onError,
            )
        }
    }

    /**
     * Runs [sign] once the vault will accept it. With [autosign] it signs right away; if the vault
     * still wants an approval (autosign was turned off since the seeds were fetched), it falls back to
     * the confirm sign screen. Without [autosign] the user approves first.
     */
    private fun <T> signWithApproval(
        autosign: Boolean,
        confirmationIntent: () -> Intent,
        sign: suspend () -> T,
        onSigned: (T) -> Unit,
        onError: (Exception) -> Unit,
    ) {
        fun signNow(fallBackToApproval: Boolean) {
            stateDelegate.updateState { it.copy(loading = true, errorMessage = null) }
            viewModelScope.launch {
                try {
                    // The service may have gone away while the user approved (e.g. it was updated)
                    seedVaultClient.bindAsync()
                    onSigned(sign())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SecurityException) {
                    if (fallBackToApproval) {
                        Log.i("WalletServiceDemo", "Autosign refused, asking for approval", e)
                        requestConfirmation(confirmationIntent()) { signNow(fallBackToApproval = false) }
                    } else {
                        onError(e)
                    }
                } catch (e: Exception) {
                    onError(e)
                }
            }
        }

        if (autosign) {
            signNow(fallBackToApproval = true)
        } else {
            requestConfirmation(confirmationIntent()) { signNow(fallBackToApproval = false) }
        }
    }

    /**
     * Seed Vault Service only signs what the user approved on its confirm screen, which this app has
     * to open itself. [onApproved] runs when the user approved and verified themselves.
     */
    private fun requestConfirmation(
        intent: Intent,
        onApproved: () -> Unit,
    ) {
        viewModelScope.launch {
            eventDelegate.sendEvent(
                ViewModelEvent.ConfirmSign(
                    intent = intent,
                    onApproved = onApproved,
                    onDenied = {
                        stateDelegate.updateState { it.copy(loading = false, errorMessage = "Signature not approved") }
                    },
                ),
            )
        }
    }

    /** Intent for the Seed Vault Service screen where the user authorizes this app. */
    fun authorizeAppIntent() = seedVaultClient.authorizeAppIntent()

    /**
     * Clear any error message.
     */
    fun clearError() {
        stateDelegate.updateState { it.copy(errorMessage = null) }
    }

    // ==================== Solana Balance Fetching Methods ====================

    /**
     * Initialize the Solana balance repository with network connection.
     * @param cluster The Solana network cluster (default: DEVNET)
     */
    fun initializeBalanceRepository(cluster: Cluster = Cluster.DEVNET) {
        balanceRepository.initialize(cluster)
        stateDelegate.updateState { it.copy(currentNetwork = cluster.name) }
        Log.d("WalletServiceDemo", "Balance repository initialized for ${cluster.name} at ${balanceRepository.getRpcEndpoint()}")
    }

    /**
     * Switch to a different Solana network cluster.
     * This reinitializes both balance and transfer repositories.
     * @param cluster The network cluster to switch to
     */
    fun switchNetwork(cluster: Cluster) {
        if (stateDelegate.state.value.transferLoading) return
        clearTransferState()
        // Close existing connections
        balanceRepository.close()
        transferRepository.close()

        // Reinitialize with new cluster
        balanceRepository.initialize(cluster)
        transferRepository.initialize(
            when (cluster) {
                Cluster.MAINNET_BETA -> SolanaTransferRepository.Cluster.MAINNET_BETA
                Cluster.DEVNET -> SolanaTransferRepository.Cluster.DEVNET
                Cluster.TESTNET -> SolanaTransferRepository.Cluster.TESTNET
            },
        )

        stateDelegate.updateState { it.copy(currentNetwork = cluster.name) }
        Log.d(
            "WalletServiceDemo",
            "Switched to ${cluster.name} - Balance: ${balanceRepository.getRpcEndpoint()}, Transfer: ${transferRepository.getRpcEndpoint()}",
        )

        // Refresh balances if seeds are available
        val seeds = stateDelegate.state.value.seeds
        if (seeds.isNotEmpty()) {
            viewModelScope.launch {
                fetchBalancesForSeeds()
            }
        }
    }

    /**
     * Fetch on-chain balance for a specific account.
     * @param publicKeyBase58 The account's public key in base58 format
     */
    fun fetchAccountBalance(publicKeyBase58: String) {
        if (!balanceRepository.isInitialized()) {
            stateDelegate.updateState {
                it.copy(
                    errorMessage = "Balance repository not initialized. Call initializeBalanceRepository() first.",
                )
            }
            return
        }

        stateDelegate.updateState { it.copy(loading = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val balance = balanceRepository.fetchBalance(publicKeyBase58)
                if (balance != null) {
                    Log.d("WalletServiceDemo", "Fetched balance: $balance SOL for $publicKeyBase58")
                    // You could update UI state here with balance info
                    stateDelegate.updateState {
                        it.copy(
                            errorMessage = "Balance: $balance SOL",
                            loading = false,
                        )
                    }
                } else {
                    stateDelegate.updateState {
                        it.copy(
                            errorMessage = "Failed to fetch balance for $publicKeyBase58",
                            loading = false,
                        )
                    }
                }
            } catch (e: Exception) {
                stateDelegate.updateState {
                    it.copy(
                        errorMessage = "Error fetching balance: ${e.message}",
                        loading = false,
                    )
                }
            }
        }
    }

    /**
     * Fetch balances for all derived accounts from Seed Vault.
     * Call this after refreshSolanaSeeds() to get on-chain balances.
     */
    fun fetchAllAccountBalances() {
        if (stateDelegate.state.value.seeds
                .isEmpty()
        ) {
            stateDelegate.updateState { it.copy(errorMessage = "No seeds available. Call refreshSolanaSeeds() first.") }
            return
        }

        if (!balanceRepository.isInitialized()) {
            balanceRepository.initialize(Cluster.DEVNET)
            stateDelegate.updateState { it.copy(currentNetwork = Cluster.DEVNET.name) }
        }

        stateDelegate.updateState { it.copy(errorMessage = null) }

        // Writes the balances into the account cards, which is what the button is for
        viewModelScope.launch {
            fetchBalancesForSeeds()
        }
    }

    // ==================== Solana Seed Vault Methods ====================

    /**
     * Refresh Solana seeds and implementation limits from Seed Vault.
     * Automatically initializes the balance repository and fetches on-chain balances.
     */
    fun refreshSolanaSeeds() {
        stateDelegate.updateState { it.copy(loading = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                // Auto-initialize balance repository if not already initialized
                if (!balanceRepository.isInitialized()) {
                    balanceRepository.initialize(Cluster.DEVNET)
                    stateDelegate.updateState { it.copy(currentNetwork = Cluster.DEVNET.name) }
                    Log.d("WalletServiceDemo", "Auto-initialized balance repository for DEVNET at ${balanceRepository.getRpcEndpoint()}")
                }

                // First fetch seeds from Seed Vault
                loadSolanaSnapshot()

                // Auto-fetch balances if repository is initialized and we have seeds
                if (balanceRepository.isInitialized() &&
                    stateDelegate.state.value.seeds
                        .isNotEmpty()
                ) {
                    fetchBalancesForSeeds()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                stateDelegate.updateState {
                    it.copy(
                        errorMessage = "Failed to refresh seeds: ${e.message}",
                        loading = false,
                    )
                }
            }
        }
    }

    /**
     * Authorize a new seed from the Seed Vault.
     * This emits an event that the UI should handle to launch the authorization intent.
     */
    fun authorizeNewSeed() {
        viewModelScope.launch {
            eventDelegate.sendEvent(ViewModelEvent.AuthorizeNewSeed)
        }
    }

    private suspend fun loadSolanaSnapshot() {
        val snapshot = solanaVaultClient.getSnapshot()
        stateDelegate.updateState {
            it.copy(
                seeds = snapshot.seeds,
                hasUnauthorizedSeeds = snapshot.hasUnauthorizedSeeds,
                seedVaultLimits = snapshot.limits,
                totalBalance = null,
                balanceError = null,
                loading = false,
                errorMessage =
                    if (snapshot.seeds.isEmpty()) {
                        "No authorized seeds found. Make sure you have created seeds in the Seed Vault."
                    } else {
                        null
                    },
            )
        }
    }

    /**
     * Fetch balances for all accounts in the current seeds.
     * Updates the UI state with balance information.
     */
    private suspend fun fetchBalancesForSeeds() {
        val currentSeeds = stateDelegate.state.value.seeds
        if (currentSeeds.isEmpty()) {
            Log.d("WalletServiceDemo", "No seeds to fetch balances for")
            return
        }

        stateDelegate.updateState { it.copy(balanceLoading = true, balanceError = null) }

        // Collect all public keys
        val allAccounts = currentSeeds.flatMap { it.accounts }
        val publicKeys = allAccounts.map { it.publicKeyEncoded }

        Log.d("WalletServiceDemo", "========================================")
        Log.d("WalletServiceDemo", "FETCHING BALANCES FOR ${publicKeys.size} ACCOUNTS:")
        Log.d("WalletServiceDemo", "Network: ${balanceRepository.getRpcEndpoint()}")
        Log.d("WalletServiceDemo", "Addresses:")
        publicKeys.forEachIndexed { index, address ->
            Log.d("WalletServiceDemo", "  [$index] $address")
        }
        Log.d("WalletServiceDemo", "========================================")

        // Fetch all balances
        val balances =
            try {
                balanceRepository.fetchBalances(publicKeys)
            } catch (e: CancellationException) {
                stateDelegate.updateState { it.copy(balanceLoading = false) }
                throw e
            } catch (e: Exception) {
                stateDelegate.updateState { it.copy(balanceLoading = false, balanceError = "Failed to fetch balances: ${e.message}") }
                return
            }

        // Calculate total balance
        val totalBalance = balances.values.filterNotNull().sum()
        val successCount = balances.values.count { it != null }
        val failCount = balances.size - successCount

        // Log which accounts failed
        if (failCount > 0) {
            Log.w("WalletServiceDemo", "Failed to fetch balances for:")
            balances.filter { it.value == null }.forEach { (address, _) ->
                Log.w("WalletServiceDemo", "  - $address")
            }
        }

        Log.d("WalletServiceDemo", "Balance fetch complete: $successCount success, $failCount failed, Total: $totalBalance SOL")

        // Update seeds with balance data
        stateDelegate.updateState { state ->
            val updatedSeeds =
                state.seeds.map { seed ->
                    seed.copy(
                        accounts =
                            seed.accounts.map { account ->
                                val balance = balances[account.publicKeyEncoded]
                                Log.d(
                                    "WalletServiceDemo",
                                    "Assigning balance to ${account.name}: ${balance ?: "NULL (failed)"} SOL for ${account.publicKeyEncoded}",
                                )
                                account.copy(balance = balance)
                            },
                    )
                }

            // Log summary
            val allUpdatedAccounts = updatedSeeds.flatMap { it.accounts }
            val totalUpdatedBalance = allUpdatedAccounts.mapNotNull { it.balance }.sum()
            Log.d("WalletServiceDemo", "UI updated with ${allUpdatedAccounts.size} accounts, total balance: $totalUpdatedBalance SOL")

            state.copy(
                seeds = updatedSeeds,
                totalBalance = totalBalance,
                balanceLoading = false,
                balanceError = if (failCount > 0) "Failed to fetch $failCount balance(s)" else null,
            )
        }
    }

    /**
     * Observe Seed Vault content changes and auto-refresh UI state.
     */
    private fun observeSeedVaultContentChanges() {
        // Without the Solana Seed Vault there is no provider to observe, the Solana tab shows it as not installed
        if (!SolanaSeedVaultClient.isAvailable(getApplication())) return
        viewModelScope.launch {
            try {
                solanaVaultClient.observeChanges().collect {
                    try {
                        loadSolanaSnapshot()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        stateDelegate.updateState { it.copy(loading = false, errorMessage = "Failed to refresh seeds: ${e.message}") }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                stateDelegate.updateState { it.copy(errorMessage = "Failed to observe Seed Vault: ${e.message}") }
            }
        }
    }

    /**
     * Mark accounts as user wallets after a seed is authorized/created/imported.
     * Only user-wallet accounts are included in SDK snapshots.
     *
     * @param authToken The authorization token of the newly added seed
     */
    fun markAccountsAsUserWallets(authToken: Long) {
        // Mark two accounts as user wallets. This simulates a real wallet app exploring each
        // account and marking them as containing user funds.
        viewModelScope.launch {
            try {
                solanaVaultClient.markAccountsAsUserWallets(authToken)
                // Refresh UI after marking accounts
                loadSolanaSnapshot()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WalletServiceDemo", "Failed to mark accounts as user wallets", e)
                stateDelegate.updateState {
                    it.copy(
                        loading = false,
                        errorMessage = "Failed to mark accounts as user wallets: ${e.message}",
                    )
                }
            }
        }
    }

    // ==================== SOL Transfer Methods ====================

    /** Sends 0 SOL from [account] to itself on DevNet, so a signature and explorer link can be checked. */
    fun sendZeroSolTransfer(account: SolanaAccount) {
        createTransferTransaction(account.publicKeyEncoded, account.publicKeyEncoded, 0.0)
    }

    /**
     * Create a SOL transfer transaction (unsigned).
     * The SDK session owns the transaction; the UI launches the signing request.
     *
     * @param fromPublicKey The sender's public key
     * @param toPublicKey The recipient's public key
     * @param amountSol The amount of SOL to transfer
     */
    fun createTransferTransaction(
        fromPublicKey: String,
        toPublicKey: String,
        amountSol: Double,
    ) {
        if (stateDelegate.state.value.transferLoading) return
        if (!transferRepository.isInitialized()) {
            transferRepository.initialize(SolanaTransferRepository.Cluster.DEVNET)
            stateDelegate.updateState { it.copy(currentNetwork = SolanaTransferRepository.Cluster.DEVNET.name) }
            Log.d("WalletServiceDemo", "Auto-initialized transfer repository for DEVNET at ${transferRepository.getRpcEndpoint()}")
        }

        stateDelegate.updateState {
            it.copy(
                transferLoading = true,
                transferError = null,
                lastTransferSignature = null,
            )
        }

        viewModelScope.launch {
            try {
                val prepared =
                    transferSession.prepare(
                        seeds = stateDelegate.state.value.seeds,
                        fromPublicKey = fromPublicKey,
                        toPublicKey = toPublicKey,
                        amountSol = amountSol,
                    )
                eventDelegate.sendEvent(
                    ViewModelEvent.SignTransferTransaction(
                        prepared.messageBase64,
                        prepared.authToken,
                        prepared.derivationPath,
                    ),
                )
            } catch (e: CancellationException) {
                transferSession.clear()
                throw e
            } catch (e: Exception) {
                transferSession.clear()
                Log.e("WalletServiceDemo", "Error creating transfer transaction", e)
                stateDelegate.updateState {
                    it.copy(
                        transferError = "Error: ${e.message}",
                        transferLoading = false,
                    )
                }
            }
        }
    }

    /**
     * Send a signed transfer transaction to the network.
     * This should be called after the transaction has been signed by the Seed Vault.
     *
     * @param signatureBase64 The signature as a base64-encoded string
     */
    fun sendSignedTransferTransaction(signatureBase64: String) {
        stateDelegate.updateState {
            it.copy(
                transferLoading = true,
                transferError = null,
            )
        }

        viewModelScope.launch {
            try {
                val result = transferSession.submit(signatureBase64)
                transferSession.clear()

                if (result.success) {
                    Log.d("WalletServiceDemo", "Transfer sent! Signature: ${result.signature}")
                    stateDelegate.updateState {
                        it.copy(
                            lastTransferSignature = result.signature,
                            transferLoading = false,
                            transferError = null,
                        )
                    }
                    // Refresh balances after successful transfer
                    fetchAllAccountBalances()
                } else {
                    stateDelegate.updateState {
                        it.copy(
                            transferError = result.error ?: "Failed to send transfer",
                            transferLoading = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                transferSession.clear()
                throw e
            } catch (e: Exception) {
                transferSession.clear()
                Log.e("WalletServiceDemo", "Error sending transfer", e)
                stateDelegate.updateState {
                    it.copy(
                        transferError = "Error: ${e.message}",
                        transferLoading = false,
                    )
                }
            }
        }
    }

    /**
     * Clear transfer-related state.
     */
    fun clearTransferState() {
        transferSession.clear()
        stateDelegate.updateState {
            it.copy(
                transferError = null,
                lastTransferSignature = null,
                transferLoading = false,
            )
        }
    }

    /** Asks the UI to launch the Solana Mobile Seed Vault to sign [SIGN_DEMO_MESSAGE] with [account]. */
    fun signSolanaDemoMessage(
        seed: SolanaSeed,
        account: SolanaAccount,
    ) {
        stateDelegate.updateState { it.copy(solanaMessageResult = null) }
        viewModelScope.launch {
            eventDelegate.sendEvent(
                ViewModelEvent.SignSolanaMessage(
                    messageBase64 = solanaDemoMessageBase64(),
                    authToken = seed.authToken,
                    derivationPath = account.derivationPath,
                    accountName = account.name,
                    publicKey = account.publicKeyEncoded,
                ),
            )
        }
    }

    /** Asks the UI to sign [SOLANA_BATCH_SIZE] messages with [account] in one Seed Vault request. */
    fun signSolanaDemoBatch(
        seed: SolanaSeed,
        account: SolanaAccount,
    ) {
        stateDelegate.updateState { it.copy(solanaMessageResult = null) }
        val requests =
            (1..SOLANA_BATCH_SIZE).map { number ->
                SolanaSigningRequest(
                    payloadBase64 = Base64.encodeToString("$SIGN_DEMO_MESSAGE #$number".toByteArray(), Base64.NO_WRAP),
                    derivationPaths = listOf(account.derivationPath),
                )
            }
        viewModelScope.launch {
            eventDelegate.sendEvent(
                ViewModelEvent.SignSolanaBatch(
                    authToken = seed.authToken,
                    requests = requests,
                    limits = stateDelegate.state.value.seedVaultLimits,
                    accountName = account.name,
                    publicKey = account.publicKeyEncoded,
                ),
            )
        }
    }

    fun onSolanaBatchSigned(
        accountName: String,
        publicKey: String,
        signatures: List<List<String>>,
        verified: List<Boolean>,
    ) {
        stateDelegate.updateState {
            it.copy(
                solanaMessageResult =
                    "Batch of ${signatures.size} messages signed with $accountName in one request\n" +
                        signatures.indices.joinToString("\n") { index ->
                            "#${index + 1} verified against $publicKey: ${verified[index]}\n" +
                                "  ${signatures[index].joinToString()}"
                        },
            )
        }
    }

    fun solanaDemoMessageBase64(): String = Base64.encodeToString(SIGN_DEMO_MESSAGE.toByteArray(), Base64.NO_WRAP)

    fun onSolanaMessageSigned(
        accountName: String,
        publicKey: String,
        signatureBase64: String,
        verified: Boolean,
    ) {
        // A message signature is off-chain, so there is no explorer link: it is checked against the account's key instead
        stateDelegate.updateState {
            it.copy(
                solanaMessageResult =
                    "Signed \"$SIGN_DEMO_MESSAGE\" with $accountName\n" +
                        "Signature verified against $publicKey: $verified\n" +
                        "Signature (base64): $signatureBase64\n" +
                        "(Off-chain: nothing is sent to the network. Use Send 0 SOL for an explorer link.)",
            )
        }
    }

    fun onSolanaMessageSigningFailed(message: String) {
        stateDelegate.updateState { it.copy(solanaMessageResult = message) }
    }

    fun onTransferSigningFailed(message: String) {
        transferSession.clear()
        stateDelegate.updateState { it.copy(transferLoading = false, transferError = message) }
    }

    override fun onCleared() {
        super.onCleared()
        transferSession.clear()
        seedVaultClient.unbind()
        balanceRepository.close()
        transferRepository.close()
        algorandRepository.close()
    }

    companion object {
        private const val SOLANA_BATCH_SIZE = 2
        private const val SIGN_DEMO_MESSAGE = "Hello from serviceDemoApp"
        private const val RECONNECT_ATTEMPTS = 5
        private const val RECONNECT_DELAY_MS = 1_000L
    }
}

/**
 * Whether to try signing with [address] of this seed without the confirm sign screen first. True for
 * an autosign account whatever [SeedVaultAccount.requiresApproval] says: that is only a snapshot from
 * the last fetch, and the vault decides on every call. If it refuses, the demo asks for approval.
 */
fun SeedVaultSeed.signsWithoutApproval(address: String): Boolean = account(address)?.isAutosign == true

/** Short name of one of this seed's accounts, for results and buttons, e.g. "autosign, index 1". */
fun SeedVaultSeed.addressLabel(address: String): String {
    val account = account(address) ?: return address
    return if (account.isAutosign) "autosign, index ${account.index}" else "index ${account.index}"
}

/**
 * Events emitted by the ViewModel for UI actions that require Activity context.
 */
sealed interface ViewModelEvent {
    data object AuthorizeNewSeed : ViewModelEvent

    data class ConfirmSign(
        val intent: Intent,
        val onApproved: () -> Unit,
        val onDenied: () -> Unit,
    ) : ViewModelEvent

    data class SignSolanaMessage(
        val messageBase64: String,
        val authToken: Long,
        val derivationPath: Uri,
        val accountName: String,
        val publicKey: String,
    ) : ViewModelEvent

    data class SignSolanaBatch(
        val authToken: Long,
        val requests: List<SolanaSigningRequest>,
        val limits: SeedVaultLimits?,
        val accountName: String,
        val publicKey: String,
    ) : ViewModelEvent

    data class SignTransferTransaction(
        val transactionBase64: String,
        val authToken: Long,
        val signerDerivationPath: Uri,
    ) : ViewModelEvent
}
