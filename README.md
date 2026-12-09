# seed-vault-service

[![Maven Central - seed-vault-sdk](https://img.shields.io/maven-central/v/io.github.michaeltchuangllc.seedvault/seed-vault-sdk.svg?label=seed-vault-sdk)](https://central.sonatype.com/artifact/io.github.michaeltchuangllc.seedvault/seed-vault-sdk)

Companion Android service for the Seed Vault Trusty applet.

> [!WARNING]
> **This project is experimental and has not been security audited.** Do not use it to hold real funds without your own review. The Trusty applet build currently uses development defaults: it runs unsigned WASM modules, with access to native account key material (`SEED_VAULT_WASM_ALLOW_UNSIGNED` in `seed-vault-rs/trusty/app/seed_vault_ta/rules.mk`), it trusts a public development publisher key, and the NXP i.MX95 app is signed with NXP's public development key. It is provided "as is", without warranty (see [License](#license)).

## Modules

- **seed-vault-service**: Android Seed Vault app in the Solana Seed Vault style (settings, seed details, authorized apps). Generates and imports 25-word Falcon-1024 seed phrases, stores them in Room (encrypted with a StrongBox/TEE Android Keystore key that needs a fresh fingerprint or screen lock to use, or kept in the Trusty applet when available) and exposes a bound AIDL service to authorized apps.
- **seed-vault-sdk**: UI-free Android client library for the Falcon-1024 Seed Vault service and the Solana Mobile Seed Vault, including AIDL, account access, networking and payment flows.
- **seed-vault-demo-app**: Sample wallet that consumes `seed-vault-sdk` for its Algorand and Solana tabs.
- **seed-vault-rs**: Rust side of the Seed Vault: the Trusty applet, its core crates and the Android client for it. A Cargo workspace; its Android client is also the Gradle module `:trusty_seed_vault` (see [seed-vault-rs](#seed-vault-rs)).

## How to use the SDK

Add the following to your `build.gradle.kts`:

```kotlin
dependencies {
    implementation("io.github.michaeltchuangllc.seedvault:seed-vault-sdk:2026.4.0")
}
```

> **Note:** Check [Maven Central](https://central.sonatype.com/artifact/io.github.michaeltchuangllc.seedvault/seed-vault-sdk) for the latest version. The Algorand features also need the `seed-vault-service` app installed on the device.

## Embedded libraries

These are checked in as local `.aar` files in `seed-vault-service/libs/` and referenced with `implementation(files("libs/..."))`:

- **`algokit_crypto.aar`**, **`algokit_transact.aar`**, **`algokit_composer.aar`**: algokit-core Rust FFI. Falcon-1024 seed phrases, keys and addresses, and signing and encoding Algorand transactions.
- **`wallet_sdk_core.aar`**: `wallet-sdk-core` from `algokit-walletsdk-kmp` (Keystore encryption, MVI base classes).

## seed-vault-rs

| Path | What it is |
|---|---|
| `crates/seed_vault` | The applet's logic: IPC protocol, account creation, storage trait. `no_std`. |
| `crates/seed_vault_ffi` | Client bindings (uniffi) for the applet, with an in-process emulator for devices without it. |
| `crates/wasm_runtime` | `no_std` WebAssembly sandbox (wasmi). |
| `crates/seed_vault_wasm` | Optional WASM signing programs for the applet, including the light client guest. |
| `trusty/app/seed_vault_ta` | The Trusty applet. |
| `trusty/vendor` | Trusty `rules.mk` files for third-party crates; their sources are fetched from crates.io. |
| `packages/android/trusty_seed_vault` | The Gradle module `:trusty_seed_vault`, the applet's Android client. |
| `tools/build_pkgs`, `crates/uniffi-bindgen` | `cargo pkg`, which builds the module's native libraries and Kotlin bindings. |

### algokit_crypto

The crates depend on `algokit_crypto` for Falcon-1024, and no published release has that yet. Cargo pulls it from the `f1024` branch of algokit-core ([algokit-core#359](https://github.com/algorandecosystem/algokit-core/pull/359)), and `Cargo.lock` pins the commit. The Trusty build does not use Cargo, so its workflows copy the crate from Cargo's checkout (`trusty/algokit_crypto_dir.sh`), which keeps both on the same commit.

To pick up new commits on the branch, run `cargo update -p algokit_crypto` and commit `Cargo.lock`. Once the PR is merged, change the dependency in `seed-vault-rs/Cargo.toml` to a release tag.

### Build and test

Needs `rustup` (the toolchain and Android targets are pinned in `rust-toolchain.toml`) and a C compiler.

```
cd seed-vault-rs
cargo test -p seed_vault -p wasm_runtime -p seed_vault_wasm -p seed_vault_ffi
cargo test --release --manifest-path crates/seed_vault_wasm/guest/light_client/Cargo.toml
```

### The Android client

`seed-vault-service` depends on the `:trusty_seed_vault` module, so it is always built from the Rust sources of the same commit. Before building it, Gradle runs `build_android_natives.sh`, which writes the native libraries and Kotlin bindings (neither is checked in).

**Building the service therefore needs Rust**: `rustup`, [`cargo-ndk`](https://github.com/bbqsrc/cargo-ndk) (`cargo install cargo-ndk --locked`), a C compiler and an Android NDK, besides the Android SDK and a JDK (21 or newer). `seed-vault-sdk` and `seed-vault-demo-app` do not need them. The script needs `bash`, so on Windows use WSL.

To build only the `.aar`, from the repository root:

```
./gradlew :trusty_seed_vault:assembleRelease
```

### Release

Push a `vX.Y.Z` tag. `.github/workflows/release.yml` builds and tests the applet and runs the Android client's emulator tests, then, only if all of that passes:

| What | Where | To finish by hand |
|---|---|---|
| `io.github.michaeltchuangllc.seedvault:seed-vault-sdk` | Maven Central | Release the deployment in the Central Portal |
| Applet binaries | Artifacts of the workflow run (kept 88 days; 8 for runs that are not a tag) | Nothing; there is no GitHub release while in testing |

The Android client is not released on its own: it is part of `seed-vault-service`.

`seed-vault-service` built from the tag contains the client from that tag. The release does not publish the app: run the Play Store workflow with the tag selected.

### CI

`.github/workflows/trusty_client_test.yml` runs the Android client's instrumented tests on an emulator (Android CI builds it and runs its unit tests and lint). Two more workflows test the crates, then build the applet in Google's Trusty tree. All three run on changes under `seed-vault-rs/` (pull requests and pushes to `main`), or manually.

| Workflow | Artifacts |
|---|---|
| `.github/workflows/trusty_client_test.yml` | none |
| `.github/workflows/cuttlefish_ci.yml` | arm64 and x86_64 Trusty binaries, and `trusty_security_vm.elf` for Cuttlefish |
| `.github/workflows/nxp95_ci.yml` | `seed_vault_ta.app`, a loadable app for NXP i.MX95, signed with NXP's public development key |

## Database

`seed-vault-service` keeps its metadata in Room (`seed_vault.db`, schema version 1, exported to `seed-vault-service/schemas/`). Secrets are only in the database when the seed's `storage` is `ROOM`; for `TRUSTY` they stay in the TEE and the encrypted columns (`seed.encrypted_entropy`, `seed_account.encrypted_private_key`) are empty.

`seed` holds the seed phrase entropy; each account in `seed_account` holds its own Falcon-1024 key pair, address and PQ address salt. Every seed has two accounts: index 0 is the human sign account (each signature needs the user's approval), index 1 is the autosign account (signs without a prompt while autosign is on in Security). The two accounts have different key pairs: index 0 is the key from the 25 words, which other wallets restore, and index 1 is a separate key derived from the same seed with SHA512/256("SeedVaultAutosign" || index || entropy), the applet's own derivation, so Trusty and other phones make the same addresses and index 1 cannot sign for index 0. Deleting a seed cascades to its accounts and authorized apps.

```mermaid
erDiagram
    seed ||--|{ seed_account : "has accounts"
    seed ||--o{ authorized_app : "is authorized for"

    seed {
        INTEGER id PK "autoincrement"
        TEXT name
        INTEGER is_backed_up
        BLOB encrypted_entropy "empty for TRUSTY"
        TEXT storage "ROOM or TRUSTY"
    }

    seed_account {
        INTEGER seed_id PK, FK "seed.id, on delete cascade"
        INTEGER address_index PK "0 human sign, 1 autosign"
        TEXT address UK
        INTEGER salt "PQ address salt"
        BLOB public_key
        BLOB encrypted_private_key "empty for TRUSTY"
    }

    authorized_app {
        INTEGER seed_id PK, FK "seed.id, on delete cascade"
        TEXT package_name PK
        TEXT label
        INTEGER is_privileged
    }
```

## Build and test

```
./gradlew :seed-vault-service:ktlintFormat
./gradlew :seed-vault-service:testDebugUnitTest :seed-vault-service:ktlintCheck :seed-vault-service:assembleDebug :seed-vault-demo-app:assembleDebug
```

Install `seed-vault-service` before `seed-vault-demo-app` so the permission exists when the client is installed. After a package rename or a Room schema change, uninstall the app first: the database has no migrations yet.

## License

[MIT](LICENSE). `seed-vault-rs` depends on code from [algokit-core](https://github.com/algorandecosystem/algokit-core), whose copyright notice is kept in the license file.
