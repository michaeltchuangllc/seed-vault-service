#!/usr/bin/env bash
# Prints the directory of the `algokit_crypto` sources Cargo uses: its checkout
# of algokit-core at the commit recorded in Cargo.lock. The Trusty build, which
# does not use Cargo, copies the crate from there.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root"

cargo metadata --locked --format-version 1 |
  python3 -c '
import json, os, sys
for package in json.load(sys.stdin)["packages"]:
    if package["name"] == "algokit_crypto":
        print(os.path.dirname(package["manifest_path"]))
        break
else:
    sys.exit("algokit_crypto is not in the dependency graph")
'
