#!/usr/bin/env bash
# Builds the native libraries and Kotlin bindings of `:trusty_seed_vault`.
# Gradle runs this before building the module. Android Studio often starts
# Gradle without Cargo on the PATH, so look for it in the usual places.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"

if ! command -v cargo >/dev/null; then
  PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
fi
if ! command -v cargo >/dev/null; then
  for rustup in rustup /opt/homebrew/bin/rustup /usr/local/bin/rustup; do
    if cargo_path="$("$rustup" which cargo 2>/dev/null)"; then
      PATH="$(dirname "$cargo_path"):$PATH"
      break
    fi
  done
fi
if ! command -v cargo >/dev/null; then
  echo "error: cargo not found. Install rustup, see the root README (seed-vault-rs)." >&2
  exit 1
fi
if ! cargo ndk --version >/dev/null 2>&1; then
  echo "error: cargo-ndk not found. Run: cargo install cargo-ndk --locked" >&2
  exit 1
fi

exec cargo pkg seed_vault native
