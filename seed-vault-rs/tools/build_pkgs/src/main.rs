//! Builds this workspace's packages. Trimmed from algokit-core's
//! `tools/build_pkgs` to the one package here: the `trusty_seed_vault` AAR.

mod android;

use std::collections::HashMap;
use std::env;
use std::fmt::Display;
use std::path::{Path, PathBuf};
use std::process::Output;

use clap::{Parser, ValueEnum};
use color_eyre::eyre::Result;
use duct::cmd;

#[derive(Clone, Debug, ValueEnum)]
enum Language {
    /// The AAR, through Gradle (which builds `native` first).
    #[value(alias = "aar")]
    Android,
    /// Only the native libraries and Kotlin bindings; Gradle's `buildRust` task.
    Native,
}

#[derive(Clone, Debug, ValueEnum)]
enum Package {
    /// Android-only client for the `seed_vault_ta` Trusty applet.
    #[value(alias = "trusty_seed_vault", alias = "seed_vault")]
    SeedVault,
}

impl Display for Package {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Package::SeedVault => f.write_str("trusty_seed_vault"),
        }
    }
}

impl Package {
    fn crate_name(&self) -> String {
        match self {
            Self::SeedVault => "seed_vault_ffi",
        }
        .to_string()
    }

    fn crate_dir(&self) -> PathBuf {
        get_repo_root().join("crates").join(self.crate_name())
    }

    fn crate_manifest(&self) -> PathBuf {
        self.crate_dir().join("Cargo.toml")
    }

    fn dylib(&self, target: Option<&str>) -> PathBuf {
        let mut prefix = "lib";
        let ext = if target.map_or(cfg!(target_os = "windows"), |t| t.contains("windows")) {
            prefix = "";
            "dll"
        } else if target.map_or(cfg!(target_os = "macos"), |t| t.contains("darwin")) {
            "dylib"
        } else {
            "so"
        };

        let mut lib_path = get_repo_root().join("target");

        if let Some(target) = target {
            lib_path = lib_path.join(target);
        }

        lib_path
            .join("release")
            .join(format!("{}{}.{}", prefix, self.crate_name(), ext))
    }
}

#[derive(Parser, Debug)]
#[command(author, version, about, long_about = None)]
#[command(propagate_version = true)]
struct Args {
    package: Package,
    #[arg(default_value = "android")]
    language: Language,
}

/// The `seed-vault-rs` directory.
fn get_repo_root() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent() // tools/
        .unwrap()
        .parent() // seed-vault-rs/
        .unwrap()
        .to_path_buf()
}

fn run(
    command_str: &str,
    dir: Option<&Path>,
    env_vars: Option<HashMap<String, String>>,
) -> Result<Output> {
    let parsed_command: Vec<String> = shlex::Shlex::new(command_str).collect();

    let dir = get_repo_root().join(dir.unwrap_or(Path::new("")));
    let mut command = cmd(&parsed_command[0], &parsed_command[1..])
        .dir(&dir)
        .stderr_to_stdout();

    if let Some(env_vars) = env_vars {
        for (key, value) in &env_vars {
            command = command.env(key, value);
        }
    }

    println!("Running the following command: {:#?}", command);

    Ok(command.run()?)
}

fn main() -> Result<()> {
    color_eyre::install()?;

    if env::var("RUST_BACKTRACE").is_err() {
        unsafe {
            env::set_var("RUST_BACKTRACE", "full");
        }
    }

    let parsed = Args::parse();
    match parsed.language {
        Language::Android => android::build(&parsed.package),
        Language::Native => android::build_native(&parsed.package),
    }
}
