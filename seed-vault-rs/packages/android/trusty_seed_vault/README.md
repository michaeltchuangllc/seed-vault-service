# trusty_seed_vault

Android client (AAR) for the `seed_vault_ta` Trusty applet, generated from
`crates/seed_vault_ffi` with uniffi. The wire format comes from
`crates/seed_vault/src/protocol.rs`, the same code the applet is built
from, so the client and applet can't drift apart.

## Building

This is the `:trusty_seed_vault` module of the repository's Gradle build. From
the repository root:

```sh
./gradlew :trusty_seed_vault:assembleRelease
```

Gradle first builds the native library for each ABI into `src/main/jniLibs`
and generates the Kotlin bindings into `src/main/kotlin` (neither is checked
in). See the root README for the tools this needs.

## Using

`seed-vault-service` depends on the module:

```kotlin
dependencies {
    implementation(project(":trusty_seed_vault"))
}
```

No workflow publishes it to Maven.

Most devices have no seed vault, so check first (off the main thread):

```kotlin
val vault = SeedVaultClient()
when (val status = vault.status()) {
    is SeedVaultStatus.Available -> { /* show seed vault features */ }
    is SeedVaultStatus.NotSupported -> { /* no Trusty on this device */ }
    is SeedVaultStatus.PermissionDenied -> { /* SELinux / device node permissions */ }
    is SeedVaultStatus.ServiceNotFound -> { /* Trusty without seed_vault_ta */ }
    is SeedVaultStatus.IncompatibleVersion -> { /* app and applet need updating together */ }
}
```

Every other call throws a `SeedVaultException` subclass (`NotSupported`,
`PermissionDenied`, `ServiceNotFound`, `Transport`, `Applet(code)`,
`MalformedResponse`, `InvalidArgument`).

## Testing

```sh
./gradlew :trusty_seed_vault:testDebugUnitTest    # host: no-vault behaviour
./gradlew :trusty_seed_vault:connectedAndroidTest # device/emulator
```

`SeedVaultClientInstrumentedTest` checks that a stock emulator reports the
vault as unavailable. `SeedVaultEndToEndTest` runs create / list / reveal /
import / delete / sign against a real `seed_vault_ta`. It is skipped unless
`status()` is `Available`, e.g. on Cuttlefish with the applet built into
Trusty (`adb root && adb shell setenforce 0` for local bring-up).

To also submit a signed payment to a node, pass a funded account:

```sh
./gradlew :trusty_seed_vault:connectedAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.algodUrl=https://testnet-api.algonode.cloud \
  -Pandroid.testInstrumentationRunnerArguments.fundedMnemonic="word1 ... word25" \
  -Pandroid.testInstrumentationRunnerArguments.fundedAlgorithm=ALGO25_ED25519
```
