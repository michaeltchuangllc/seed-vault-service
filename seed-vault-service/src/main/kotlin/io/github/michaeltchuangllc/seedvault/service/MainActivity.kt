package io.github.michaeltchuangllc.seedvault.service

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Base64
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.fragment.app.FragmentActivity
import io.github.michaeltchuangllc.seedvault.service.domain.vault.KeyDerivation
import io.github.michaeltchuangllc.seedvault.service.remote.DecodedTransaction
import io.github.michaeltchuangllc.seedvault.service.remote.SeedVaultContract
import io.github.michaeltchuangllc.seedvault.service.remote.SignApprovalCoordinator
import io.github.michaeltchuangllc.seedvault.service.remote.SignApprovalRequest
import io.github.michaeltchuangllc.seedvault.service.remote.SignOperation
import io.github.michaeltchuangllc.seedvault.service.remote.TransactionDecoder
import io.github.michaeltchuangllc.seedvault.service.ui.navigation.AuthorizeApp
import io.github.michaeltchuangllc.seedvault.service.ui.navigation.ConfirmSign
import io.github.michaeltchuangllc.seedvault.service.ui.navigation.SeedVaultNavHost
import io.github.michaeltchuangllc.seedvault.service.ui.navigation.SeedVaultSettings
import io.github.michaeltchuangllc.seedvault.service.ui.theme.SeedVaultTheme
import org.koin.android.ext.android.inject
import java.math.BigDecimal
import android.graphics.Color as AndroidColor

/**
 * The only activity of Seed Vault. It opens on the settings screen, or straight on:
 * - the authorize screen, for a client app that started it with the AUTHORIZE_APP action and
 *   startActivityForResult. The calling package comes from the system, so an app cannot ask for
 *   authorization on behalf of another one. Without a caller the activity just closes.
 * - the confirm sign screen, for a client app that is about to ask for a signature. It starts it
 *   with the CONFIRM_SIGN action and startActivityForResult, since a service cannot open a screen
 *   from the background, and calls the AIDL sign method after RESULT_OK.
 */
class MainActivity : FragmentActivity() {
    private val signApprovals: SignApprovalCoordinator by inject()
    private val transactionDecoder: TransactionDecoder by inject()
    private var confirmRequestId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startDestination = startDestination()
        if (startDestination == null) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        // The Seed Vault look is dark only, so keep light system bar icons in both modes
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        setContent {
            SeedVaultTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    // The confirm sign sheet floats over the calling app, so nothing is painted behind it
                    color = if (startDestination is ConfirmSign) Color.Transparent else MaterialTheme.colorScheme.background,
                ) {
                    SeedVaultNavHost(
                        onExit = ::finish,
                        startDestination = startDestination,
                        onFlowFinished = ::finishFlow,
                        modifier = Modifier.safeDrawingPadding(),
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        // Leaving the confirm sign screen any other way is a no
        if (isFinishing) confirmRequestId?.let { signApprovals.resolve(it, false) }
        super.onDestroy()
    }

    /** Null when the intent asks for something that cannot be shown. */
    private fun startDestination(): Any? =
        when (intent.action) {
            SeedVaultContract.ACTION_AUTHORIZE_APP -> {
                // Only the system knows who started this activity for a result
                callingActivity?.packageName?.let { AuthorizeApp(it, appLabel(it)) }
            }
            SeedVaultContract.ACTION_CONFIRM_SIGN -> confirmSignDestination()
            else -> SeedVaultSettings
        }

    /**
     * The client starts this screen itself with the values it is about to have signed, then calls
     * the AIDL sign method. Null when the request is malformed or has no caller.
     */
    private fun confirmSignDestination(): Any? {
        val callerPackage = callingActivity?.packageName ?: return null
        val address = intent.getStringExtra(SeedVaultContract.EXTRA_ADDRESS)?.takeIf { it.isNotBlank() } ?: return null
        val transaction = intent.getByteArrayExtra(SeedVaultContract.EXTRA_TRANSACTION)
        val batch = intent.getStringArrayListExtra(SeedVaultContract.EXTRA_TRANSACTIONS)
        val domain = intent.getStringExtra(SeedVaultContract.EXTRA_DOMAIN)
        val operations: List<SignOperation>
        val description: String
        if (batch != null) {
            // Several transactions of one account, approved once: every one is shown and checked like a single transaction
            if (batch.isEmpty() || batch.size > MAX_BATCH_TRANSACTIONS) return null
            val decoded =
                batch.map { encoded ->
                    val bytes = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull() ?: return null
                    bytes to (transactionDecoder.decode(bytes)?.takeIf { it.sender == address } ?: return null)
                }
            operations = decoded.map { (bytes, _) -> SignOperation.transaction(address, bytes) }
            description =
                getString(R.string.confirm_sign_batch, decoded.size) + "\n\n" +
                decoded
                    .mapIndexed { index, (_, tx) ->
                        getString(R.string.confirm_sign_batch_item, index + 1, describe(tx).lines().first())
                    }.joinToString("\n")
        } else if (domain != null) {
            // Derive key material: refuse what the service would refuse, so the user is never asked for it
            val info = intent.getByteArrayExtra(SeedVaultContract.EXTRA_INFO) ?: ByteArray(0)
            val length = intent.getIntExtra(SeedVaultContract.EXTRA_LENGTH, 0)
            if (runCatching { KeyDerivation.requireValid(domain, info, length) }.isFailure) return null
            operations = listOf(SignOperation.deriveKeyMaterial(address, domain, info, length))
            description = getString(R.string.confirm_derive_passkey, domain.removePrefix(KeyDerivation.DOMAIN_PREFIX))
        } else if (transaction != null) {
            // Show what the transaction does, and refuse one the vault would not sign anyway
            val decoded = transactionDecoder.decode(transaction)?.takeIf { it.sender == address } ?: return null
            operations = listOf(SignOperation.transaction(address, transaction))
            description = describe(decoded)
        } else {
            val data = intent.getByteArrayExtra(SeedVaultContract.EXTRA_DATA) ?: return null
            operations = listOf(SignOperation.bytes(address, data))
            description = getString(R.string.confirm_sign_bytes, data.size)
        }
        val requestId =
            signApprovals.begin(
                SignApprovalRequest(callerPackage, appLabel(callerPackage), operations, description),
            )
        confirmRequestId = requestId
        return ConfirmSign(requestId)
    }

    private fun describe(transaction: DecodedTransaction): String {
        val lines = mutableListOf<String>()
        lines +=
            when {
                transaction.isAlgoPayment ->
                    getString(
                        R.string.confirm_sign_payment,
                        BigDecimal(transaction.amount ?: 0L).movePointLeft(MICRO_ALGO_DECIMALS).toPlainString(),
                        transaction.receiver.orEmpty(),
                    )
                transaction.assetId != null ->
                    getString(
                        R.string.confirm_sign_asset_transfer,
                        transaction.amount ?: 0L,
                        transaction.assetId,
                        transaction.receiver.orEmpty(),
                    )
                else -> getString(R.string.confirm_sign_transaction, transaction.type)
            }
        lines +=
            getString(R.string.confirm_sign_fee, BigDecimal(transaction.feeMicroAlgos).movePointLeft(MICRO_ALGO_DECIMALS).toPlainString())
        transaction.closeRemainderTo?.let { lines += getString(R.string.confirm_sign_close_to, it) }
        transaction.rekeyTo?.let { lines += getString(R.string.confirm_sign_rekey_to, it) }
        return lines.joinToString("\n")
    }

    private fun finishFlow(approved: Boolean) {
        setResult(if (approved) Activity.RESULT_OK else Activity.RESULT_CANCELED)
        finish()
    }

    private fun appLabel(packageName: String): String =
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }

    private companion object {
        const val MICRO_ALGO_DECIMALS = 6
        const val MAX_BATCH_TRANSACTIONS = 16
    }
}
