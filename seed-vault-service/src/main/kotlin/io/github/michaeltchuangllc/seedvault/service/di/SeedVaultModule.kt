package io.github.michaeltchuangllc.seedvault.service.di

import com.michaeltchuang.walletsdk.core.foundation.EventDelegate
import com.michaeltchuang.walletsdk.core.foundation.StateDelegate
import io.github.michaeltchuangllc.seedvault.service.data.auth.OsUserAuthenticator
import io.github.michaeltchuangllc.seedvault.service.data.auth.TrustyUserAuthenticator
import io.github.michaeltchuangllc.seedvault.service.data.auth.UserAuthenticators
import io.github.michaeltchuangllc.seedvault.service.data.database.SeedVaultDatabase
import io.github.michaeltchuangllc.seedvault.service.data.lightclient.lightClientEngines
import io.github.michaeltchuangllc.seedvault.service.data.repository.SeedVaultRepositoryImpl
import io.github.michaeltchuangllc.seedvault.service.data.settings.AutosignSettings
import io.github.michaeltchuangllc.seedvault.service.data.settings.SharedPreferencesAutosignSettings
import io.github.michaeltchuangllc.seedvault.service.data.vault.KeystoreSecretCipher
import io.github.michaeltchuangllc.seedvault.service.data.vault.RoomSeedKeyVault
import io.github.michaeltchuangllc.seedvault.service.data.vault.TrustySeedKeyVault
import io.github.michaeltchuangllc.seedvault.service.domain.repository.SeedVaultRepository
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.AddSeed
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.AuthorizeApp
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.DeleteSeed
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.DeriveKeyMaterial
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GenerateSeedPhrase
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GenerateSeedPhraseUseCase
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GetPublicKey
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GetSeed
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GetSeedPhrase
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.GetSeeds
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.RenameSeed
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.RenameSeedUseCase
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.RevokeAuthorizedApp
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.RevokeAuthorizedAppUseCase
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.SignBytes
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.SignTransaction
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.ValidateSeedPhrase
import io.github.michaeltchuangllc.seedvault.service.domain.usecase.ValidateSeedPhraseUseCase
import io.github.michaeltchuangllc.seedvault.service.remote.AlgokitTransactionDecoder
import io.github.michaeltchuangllc.seedvault.service.remote.SignApprovalCoordinator
import io.github.michaeltchuangllc.seedvault.service.remote.TransactionDecoder
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.AddSeedViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.AuthorizeAppViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.AuthorizedAppsViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.ImportSeedViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.RevealSeedPhraseViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.SeedDetailsViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.SeedPhraseViewModel
import io.github.michaeltchuangllc.seedvault.service.ui.viewmodel.SeedVaultSettingsViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val seedVaultModule =
    module {
        // Data
        single { SeedVaultDatabase.build(androidContext()) }
        single { get<SeedVaultDatabase>().seedDao() }
        single {
            RoomSeedKeyVault(
                cipher = KeystoreSecretCipher(KeystoreSecretCipher.USER_AUTH_KEY_ALIAS, requiresUserAuth = true),
                autosignCipher = KeystoreSecretCipher(KeystoreSecretCipher.AUTOSIGN_KEY_ALIAS, requiresUserAuth = false),
            )
        }
        single { TrustySeedKeyVault() }
        single { UserAuthenticators(trusty = TrustyUserAuthenticator(), os = OsUserAuthenticator(androidContext())) }
        single<AutosignSettings> { SharedPreferencesAutosignSettings(androidContext()) }
        single<SeedVaultRepository> { SeedVaultRepositoryImpl(get(), get<RoomSeedKeyVault>(), get<TrustySeedKeyVault>()) }

        single { lightClientEngines(androidContext()) }

        single { SignApprovalCoordinator() }
        single<TransactionDecoder> { AlgokitTransactionDecoder }

        // Domain
        factory { GetSeeds(get<SeedVaultRepository>()::getSeeds) }
        factory { GetSeed(get<SeedVaultRepository>()::getSeed) }
        factory<GenerateSeedPhrase> { GenerateSeedPhraseUseCase() }
        factory<ValidateSeedPhrase> { ValidateSeedPhraseUseCase() }
        factory { AddSeed(get<SeedVaultRepository>()::addSeed) }
        factory { GetSeedPhrase(get<SeedVaultRepository>()::getSeedPhrase) }
        factory { AuthorizeApp(get<SeedVaultRepository>()::authorizeApp) }
        factory { SignBytes(get<SeedVaultRepository>()::signBytes) }
        factory { SignTransaction(get<SeedVaultRepository>()::signTransaction) }
        factory { DeriveKeyMaterial(get<SeedVaultRepository>()::deriveKeyMaterial) }
        factory { GetPublicKey(get<SeedVaultRepository>()::getPublicKey) }
        factory<RenameSeed> { RenameSeedUseCase(get()) }
        factory { DeleteSeed(get<SeedVaultRepository>()::deleteSeed) }
        factory<RevokeAuthorizedApp> { RevokeAuthorizedAppUseCase(get()) }

        // UI
        viewModel {
            SeedVaultSettingsViewModel(
                getSeeds = get(),
                stateDelegate = StateDelegate(),
            )
        }
        viewModel { (seedId: Long) ->
            SeedDetailsViewModel(
                seedId = seedId,
                getSeed = get(),
                renameSeed = get(),
                deleteSeed = get(),
                stateDelegate = StateDelegate(),
                eventDelegate = EventDelegate(),
            )
        }
        viewModel { (appPackageName: String, appLabel: String) ->
            AuthorizeAppViewModel(
                appPackageName = appPackageName,
                appLabel = appLabel,
                getSeeds = get(),
                authorizeApp = get(),
                stateDelegate = StateDelegate(),
                eventDelegate = EventDelegate(),
            )
        }
        viewModel { (seedId: Long) ->
            AuthorizedAppsViewModel(
                seedId = seedId,
                getSeed = get(),
                revokeAuthorizedApp = get(),
                stateDelegate = StateDelegate(),
            )
        }
        viewModel {
            AddSeedViewModel(
                generateSeedPhrase = get(),
                addSeed = get(),
                stateDelegate = StateDelegate(),
                eventDelegate = EventDelegate(),
            )
        }
        viewModel {
            ImportSeedViewModel(
                validateSeedPhrase = get(),
                addSeed = get(),
                stateDelegate = StateDelegate(),
                eventDelegate = EventDelegate(),
            )
        }
        viewModel {
            RevealSeedPhraseViewModel(
                stateDelegate = StateDelegate(),
            )
        }
        viewModel { (seedId: Long) ->
            SeedPhraseViewModel(
                seedId = seedId,
                getSeed = get(),
                getSeedPhrase = get(),
                stateDelegate = StateDelegate(),
                eventDelegate = EventDelegate(),
            )
        }
    }
