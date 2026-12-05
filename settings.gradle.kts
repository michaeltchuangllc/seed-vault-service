pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}

rootProject.name = "seed-vault-service"
include(":seed-vault-sdk")
include(":seed-vault-service")
include(":seed-vault-demo-app")

// The Trusty applet's Android client, built from the Rust sources in seed-vault-rs
include(":trusty_seed_vault")
project(":trusty_seed_vault").projectDir = file("seed-vault-rs/packages/android/trusty_seed_vault")
