// Android library (AAR) wrapping the `seed_vault_ffi` crate: uniffi-generated
// Kotlin bindings in src/main/kotlin plus the per-ABI native library in
// src/main/jniLibs. Neither is checked in: `buildRust` produces both before
// every build, so they always match the Rust sources.
//
// This is the `:trusty_seed_vault` module of the repository's Gradle build.
//
// Kotlin is compiled by AGP 9's built-in Kotlin support, so no separate
// Kotlin plugin is applied.
plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.maven.publish)
}

group = "io.github.michaeltchuangllc"

android {
  namespace = "io.github.michaeltchuangllc.seed_vault"
  compileSdk = 36

  defaultConfig {
    minSdk = 28
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }

  lint {
    // The only sources are uniffi-generated bindings, which use `java.lang.ref.Cleaner` (API 33)
    // only after checking at runtime that the class exists, with a JNA fallback
    disable += "NewApi"
  }

  testOptions {
    unitTests {
      all { it.systemProperty("jna.library.path", "src/test/resources") }
    }
  }
}

val buildRust =
  tasks.register<Exec>("buildRust") {
    group = "build"
    description = "Builds the native libraries and Kotlin bindings from seed-vault-rs"
    // No declared inputs: Cargo decides what needs rebuilding
    commandLine("bash", rootProject.file("seed-vault-rs/build_android_natives.sh").absolutePath)
    environment("ANDROID_HOME", androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath)
  }

// `preBuild` covers compiling and packaging; the sources jar published to Maven reads the bindings too
tasks.configureEach {
  if (name == "preBuild" || name.contains("SourcesJar", ignoreCase = true) || name == "sourceReleaseJar") {
    dependsOn(buildRust)
  }
}

dependencies {
  // `api`: the generated bindings expose JNA types to callers.
  api("net.java.dev.jna:jna:5.19.1@aar")
  // Full JNA JAR for host unit tests (includes desktop dispatch libraries).
  testImplementation("net.java.dev.jna:jna:5.19.1")
  testImplementation(libs.junit)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.test.runner)
}

mavenPublishing {
  coordinates(
    "io.github.michaeltchuangllc",
    "trusty-seed-vault",
    System.getenv("VERSION_TAG") ?: "0.0.1-SNAPSHOT"
  )

  pom {
    name.set("Trusty Seed Vault")
    description.set("Android client for the seed_vault_ta Trusty applet")
    url.set("https://github.com/michaeltchuangllc/seed-vault-service")

    licenses {
      license {
        name.set("MIT License")
        url.set("https://opensource.org/licenses/MIT")
      }
    }

    developers {
      developer {
        id.set("michaeltchuang")
        name.set("Michael T Chuang")
        organization.set("Michael T Chuang LLC")
        organizationUrl.set("https://github.com/michaeltchuangllc")
      }
    }

    scm {
      connection.set("scm:git:git://github.com/michaeltchuangllc/seed-vault-service.git")
      developerConnection.set("scm:git:ssh://github.com/michaeltchuangllc/seed-vault-service.git")
      url.set("https://github.com/michaeltchuangllc/seed-vault-service")
    }
  }
}
