package io.github.michaeltchuangllc.seedvault.demo.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.michaeltchuangllc.seedvault.demo.ui.viewmodel.WalletServiceDemoUiState
import io.github.michaeltchuangllc.seedvault.demo.ui.viewmodel.WalletServiceDemoViewModel
import io.github.michaeltchuangllc.seedvault.sdk.SeedVaultServiceConstants
import io.github.michaeltchuangllc.seedvault.sdk.client.SolanaSeedVaultClient
import io.github.michaeltchuangllc.seedvault.sdk.data.repository.AlgorandRepository
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultAccount
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SeedVaultSeed
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.SolanaAccount

@Composable
fun WalletServiceDemoScreen(
    viewModel: WalletServiceDemoViewModel = viewModel(),
    onAuthorizeApp: () -> Unit = {},
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            Text(
                text = "Seed Vault Service Demo",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
            )

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Algorand") },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Solana") },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Algo Light Client") },
                )
            }

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
            ) {
                when (selectedTab) {
                    0 -> AlgorandTab(uiState, viewModel, onAuthorizeApp)
                    1 -> SolanaTab(uiState, viewModel)
                    else -> LightClientTab()
                }
            }
        }
    }
}

/**
 * Falcon-1024 accounts from Seed Vault Service (over AIDL) on Algorand TestNet. This app talks to
 * algod; the vault only builds and signs.
 */
@Composable
private fun ColumnScope.AlgorandTab(
    uiState: WalletServiceDemoUiState,
    viewModel: WalletServiceDemoViewModel,
    onAuthorizeApp: () -> Unit,
) {
    val context = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (uiState.serviceConnected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
            ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Seed Vault Service",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (uiState.serviceConnected) "✓ Connected" else "✗ Not Connected",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = { viewModel.connectToService() },
            modifier = Modifier.weight(1f),
            enabled = !uiState.loading,
        ) {
            Text("Connect")
        }

        Button(
            onClick = { viewModel.fetchSeedVaultSeeds() },
            modifier = Modifier.weight(1f),
            enabled = uiState.serviceConnected && !uiState.loading,
        ) {
            Text("Fetch Seeds")
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Asks the user in Seed Vault Service which seeds this app may use
        Button(
            onClick = onAuthorizeApp,
            modifier = Modifier.weight(1f),
            enabled = uiState.serviceConnected && !uiState.loading,
        ) {
            Text("Authorize Seed Access")
        }

        // Opens the Seed Vault Service app to create, import and manage seeds
        Button(
            onClick = { launchSeedVault(context) },
            modifier = Modifier.weight(1f),
            enabled = !uiState.loading,
        ) {
            Text("Open Seed Vault")
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Button(
        onClick = { viewModel.refreshAlgorandBalances() },
        modifier = Modifier.fillMaxWidth(),
        enabled = !uiState.loading && !uiState.algorandBalanceLoading && uiState.seedVaultSeeds.isNotEmpty(),
    ) {
        Text("Refresh Balances")
    }

    Spacer(modifier = Modifier.height(16.dp))

    StatusMessages(uiState)

    uiState.signResult?.let { ResultCard(it) }

    uiState.algorandPaymentResult?.let { result ->
        ResultCard(
            text = result,
            onOpen =
                uiState.algorandPaymentTxId?.let { txId ->
                    {
                        val url = AlgorandRepository.EXPLORER_TX_URL + txId
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
        )
    }

    if (uiState.algorandBalanceLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    }

    if (uiState.seedVaultSeeds.isNotEmpty()) {
        Text(
            text = "Seed Vault Seeds (${uiState.seedVaultSeeds.size})",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            uiState.seedVaultSeeds.forEach { seed ->
                SeedVaultSeedCard(
                    seed = seed,
                    balances = uiState.algorandBalances,
                    enabled = !uiState.loading,
                    onSign = { address -> viewModel.signDemoMessage(seed, address) },
                    onSendZero = { address -> viewModel.sendZeroAlgoPayment(seed, address) },
                )
            }
        }
    }
}

/**
 * Accounts from the Solana Mobile Seed Vault on Solana DevNet. Independent of Seed Vault Service,
 * whose Falcon-1024 keys cannot sign Solana transactions.
 */
@Composable
private fun ColumnScope.SolanaTab(
    uiState: WalletServiceDemoUiState,
    viewModel: WalletServiceDemoViewModel,
) {
    SolanaSeedVaultStatusCard(uiState)

    Spacer(modifier = Modifier.height(16.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = { viewModel.refreshSolanaSeeds() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            enabled = !uiState.loading,
        ) {
            Text(
                text = "Fetch Solana Accounts",
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }

        Button(
            onClick = { viewModel.authorizeNewSeed() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            enabled = !uiState.loading && uiState.hasUnauthorizedSeeds,
        ) {
            Text(
                text = "Authorize Seed",
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Button(
        onClick = { viewModel.fetchAllAccountBalances() },
        modifier = Modifier.fillMaxWidth(),
        enabled = !uiState.loading && !uiState.balanceLoading && uiState.seeds.isNotEmpty(),
    ) {
        Text("Refresh Balances")
    }

    Spacer(modifier = Modifier.height(16.dp))

    StatusMessages(uiState)

    // Solana Accounts List (Flat - All accounts from all seeds)
    if (uiState.seeds.isNotEmpty()) {
        // Calculate total accounts count
        val totalAccounts = uiState.seeds.sumOf { it.accounts.size }

        Text(
            text = "Solana Accounts ($totalAccounts)",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(),
        )

        // Show total balance if available
        if (uiState.totalBalance != null) {
            Text(
                text = "Total Balance: %.4f SOL".format(uiState.totalBalance),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Show balance loading indicator
        if (uiState.balanceLoading) {
            LinearProgressIndicator(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
            )
            Text(
                text = "Fetching on-chain balances...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Show balance error if any
        uiState.balanceError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ==================== SOL Transfer Section ====================
        Spacer(modifier = Modifier.height(24.dp))

        // Transfer Form - only show if there are accounts with balance
        val accountsWithBalance = uiState.seeds.flatMap { it.accounts }.filter { (it.balance ?: 0.0) > 0 }
        if (accountsWithBalance.isNotEmpty()) {
            TransferSection(
                accounts = accountsWithBalance,
                onTransfer = { fromPublicKey, toPublicKey, amount ->
                    viewModel.createTransferTransaction(fromPublicKey, toPublicKey, amount)
                },
                transferLoading = uiState.transferLoading,
            )
        }

        if (uiState.hasUnauthorizedSeeds) {
            Text(
                text = "Unauthorized seeds available",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        uiState.seedVaultLimits?.let { limits ->
            Text(
                text =
                    "Max Signing Requests: ${limits.maxSigningRequests}, " +
                        "Max Signatures: ${limits.maxRequestedSignatures}, " +
                        "Max Public Keys: ${limits.maxRequestedPublicKeys}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Flat list of all accounts from all seeds
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            uiState.seeds.forEach { seed ->
                seed.accounts.forEach { account ->
                    FlatAccountCard(
                        account = account,
                        seedName = seed.name,
                        balanceLoading = uiState.balanceLoading,
                        onSignMessage = { viewModel.signSolanaDemoMessage(seed, account) },
                        onSendZero = { viewModel.sendZeroSolTransfer(account) },
                        onBatchSign = { viewModel.signSolanaDemoBatch(seed, account) },
                        enabled = !uiState.transferLoading,
                    )
                }
            }
        }
        uiState.solanaMessageResult?.let { ResultCard(it) }
        TransferStatus(
            loading = uiState.transferLoading,
            error = uiState.transferError,
            signature = uiState.lastTransferSignature,
        )
    }
}

/** Progress, error and the Solana Explorer link of the last transfer, from the form or "Send 0 SOL". */
@Composable
private fun TransferStatus(
    loading: Boolean,
    error: String?,
    signature: String?,
) {
    val context = LocalContext.current
    if (loading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    error?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    signature?.let {
        val explorerUrl = "https://explorer.solana.com/tx/$it?cluster=devnet"
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, explorerUrl.toUri())) },
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Transfer Sent Successfully!",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Signature: ${it.take(20)}...${it.takeLast(20)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tap to view on Solana Explorer",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * Status of the Solana Mobile Seed Vault. It is not a bound service: this app reaches it through
 * the Seed Vault SDK (content provider and activities), so there is nothing to connect to. What
 * can be checked is whether the Seed Vault app is installed, whether this app holds its
 * permission, and which seeds are authorized.
 */
@Composable
private fun SolanaSeedVaultStatusCard(uiState: WalletServiceDemoUiState) {
    val context = LocalContext.current
    val isInstalled = SolanaSeedVaultClient.isAvailable(context)
    val hasPermission = SolanaSeedVaultClient.hasPermission(context)
    val isReady = isInstalled && hasPermission

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isReady) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
            ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Solana Seed Vault",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isInstalled) "✓ Seed Vault app installed" else "✗ Seed Vault app not installed",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = if (hasPermission) "✓ Permission granted" else "✗ Permission not granted",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (isReady) {
                val accountCount = uiState.seeds.sumOf { it.accounts.size }
                Text(
                    text =
                        "${uiState.seeds.size} authorized seed(s), $accountCount account(s)" +
                            if (uiState.hasUnauthorizedSeeds) ", more seeds available to authorize" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** Loading spinner and error card shared by both tabs. */
@Composable
private fun ColumnScope.StatusMessages(uiState: WalletServiceDemoUiState) {
    if (uiState.loading) {
        CircularProgressIndicator()
    }

    if (uiState.errorMessage != null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors =
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
        ) {
            Text(
                text = uiState.errorMessage ?: "",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }

    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun ColumnScope.ResultCard(
    text: String,
    onOpen: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            if (onOpen != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onOpen) {
                    Text("View on TestNet explorer")
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(16.dp))
}

/**
 * Open the Seed Vault Service app.
 */
private fun launchSeedVault(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(SeedVaultServiceConstants.PACKAGE)
    if (intent == null) {
        Toast.makeText(context, "Seed Vault Service is not installed", Toast.LENGTH_SHORT).show()
        return
    }
    context.startActivity(intent)
}

/**
 * One Seed Vault Service seed and a section for each of its accounts, in the order the service
 * returns them. Today that is index 0 (every signature needs the user's fingerprint on the confirm
 * sign screen) and index 1 (autosign, no prompt while the user allows it).
 */
@Composable
fun SeedVaultSeedCard(
    seed: SeedVaultSeed,
    balances: Map<String, Long>,
    enabled: Boolean,
    onSign: (address: String) -> Unit,
    onSendZero: (address: String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = seed.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )

            if (seed.accounts.isEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "No accounts: update Seed Vault Service",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            seed.accounts.forEach { account ->
                SeedAddressSection(
                    title = account.title(),
                    subtitle = account.subtitle(),
                    address = account.address,
                    publicKey = account.publicKey,
                    balanceMicroAlgos = balances[account.address],
                    enabled = enabled,
                    onSign = { onSign(account.address) },
                    onSendZero = { onSendZero(account.address) },
                )
            }
        }
    }
}

private fun SeedVaultAccount.title(): String = "Index $index · " + if (isAutosign) "Autosign" else "Fingerprint sign"

// requiresApproval is only as of the last Fetch Seeds: the vault checks autosign on every signature
private fun SeedVaultAccount.subtitle(): String =
    when {
        !isAutosign -> "Every signature is approved with your fingerprint in Seed Vault"
        !requiresApproval -> "Autosign was on at last fetch: signs without a prompt"
        else ->
            "Autosign was off at last fetch: turn it on in Seed Vault > Security, " +
                "otherwise it needs your fingerprint"
    }

@Composable
private fun SeedAddressSection(
    title: String,
    subtitle: String,
    address: String,
    publicKey: String,
    balanceMicroAlgos: Long?,
    enabled: Boolean,
    onSign: () -> Unit,
    onSendZero: () -> Unit,
) {
    val context = LocalContext.current

    Spacer(modifier = Modifier.height(12.dp))
    HorizontalDivider()
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = address.take(10) + "..." + address.takeLast(10),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )

        Button(
            onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Falcon-1024 Address", address))
                Toast.makeText(context, "Address copied!", Toast.LENGTH_SHORT).show()
            },
            modifier =
                Modifier
                    .padding(start = 8.dp)
                    .height(28.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = "Copy",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
    Text(
        text = "Public key: ${publicKey.take(24)}...",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text =
            if (balanceMicroAlgos != null) {
                "Balance: %.6f ALGO (TestNet)".format(balanceMicroAlgos / AlgorandRepository.MICRO_ALGOS_PER_ALGO)
            } else {
                "Balance: tap Refresh Balances"
            },
        style = MaterialTheme.typography.bodySmall,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onSign, modifier = Modifier.weight(1f), enabled = enabled) {
            Text("Sign bytes")
        }
        Button(onClick = onSendZero, modifier = Modifier.weight(1f), enabled = enabled) {
            Text("Send 0 ALGO")
        }
    }
    OutlinedButton(
        onClick = {
            val url = AlgorandRepository.testnetDispenserUrl(address)
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: ActivityNotFoundException) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("TestNet dispenser link", url))
                Toast.makeText(context, "No browser here, dispenser link copied", Toast.LENGTH_LONG).show()
            }
        },
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Text("Get TestNet ALGO (dispenser)")
    }
}

/**
 * Displays a single Solana account in a flat list format.
 * Shows account name, balance, public key, and the seed it belongs to.
 */
@Composable
fun FlatAccountCard(
    account: SolanaAccount,
    seedName: String,
    balanceLoading: Boolean,
    onSignMessage: () -> Unit,
    onSendZero: () -> Unit,
    onBatchSign: () -> Unit,
    enabled: Boolean,
) {
    val context = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Account Name with Seed Tag
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )

                // Seed name tag
                Text(
                    text = seedName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier =
                        Modifier
                            .padding(start = 8.dp),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Public Key (truncated for display)
            Text(
                text = account.publicKeyEncoded.take(10) + "..." + account.publicKeyEncoded.takeLast(10),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Full public key with copy button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = account.publicKeyEncoded,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )

                // Copy button
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = ClipData.newPlainText("Solana Address", account.publicKeyEncoded)
                        clipboard.setPrimaryClip(clip)
                        Toast.makeText(context, "Address copied!", Toast.LENGTH_SHORT).show()
                    },
                    modifier =
                        Modifier
                            .padding(start = 8.dp)
                            .height(28.dp),
                    contentPadding =
                        androidx.compose.foundation.layout
                            .PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Balance display
            when {
                balanceLoading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = "Loading balance...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                account.balance != null -> {
                    Log.d("WalletServiceDemo", "Displaying balance for ${account.name}: ${account.balance} SOL")
                    Text(
                        text = "%.4f SOL".format(account.balance),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                else -> {
                    // Balance fetch failed (null but not loading)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "⚠",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = "Balance: Error (tap Refresh)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onSignMessage, modifier = Modifier.weight(1f)) {
                    Text("Sign message")
                }
                // A transfer needs SOL for the fee, so fund the account on DevNet first
                Button(onClick = onSendZero, modifier = Modifier.weight(1f), enabled = enabled) {
                    Text("Send 0 SOL")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Two messages in one Seed Vault request: one approval, one signature each
            Button(onClick = onBatchSign, modifier = Modifier.fillMaxWidth()) {
                Text("Batch sign 2 messages")
            }
        }
    }
}

/**
 * Transfer section UI component for sending SOL between accounts.
 */
@Composable
fun TransferSection(
    accounts: List<SolanaAccount>,
    onTransfer: (fromPublicKey: String, toPublicKey: String, amount: Double) -> Unit,
    transferLoading: Boolean,
) {
    var selectedFromAccount by remember { mutableStateOf<SolanaAccount?>(accounts.firstOrNull()) }
    var recipientPublicKey by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
        ) {
            Text(
                text = "Send SOL",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // From Account Selection
            Text(
                text = "From Account",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )

            // Show all available accounts as selectable cards
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                accounts.forEach { account ->
                    val isSelected = selectedFromAccount?.publicKeyEncoded == account.publicKeyEncoded
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            CardDefaults.cardColors(
                                containerColor =
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                            ),
                        onClick = { selectedFromAccount = account },
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = account.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                )
                                Text(
                                    text = account.publicKeyEncoded.take(8) + "..." + account.publicKeyEncoded.takeLast(8),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "%.4f SOL".format(account.balance ?: 0.0),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // To Address Input
            OutlinedTextField(
                value = recipientPublicKey,
                onValueChange = { recipientPublicKey = it },
                label = { Text("Recipient Public Key") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !transferLoading,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Amount Input
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (SOL)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !transferLoading,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Transfer Button
            Button(
                onClick = {
                    val amount = amountText.toDoubleOrNull() ?: 0.0
                    selectedFromAccount?.let { fromAccount ->
                        if (recipientPublicKey.isNotBlank() && amount >= 0) {
                            onTransfer(fromAccount.publicKeyEncoded, recipientPublicKey, amount)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled =
                    !transferLoading &&
                        selectedFromAccount != null &&
                        recipientPublicKey.isNotBlank() &&
                        amountText.toDoubleOrNull() != null &&
                        amountText.toDoubleOrNull()!! >= 0,
            ) {
                if (transferLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Create Transfer Transaction")
                }
            }
        }
    }
}
