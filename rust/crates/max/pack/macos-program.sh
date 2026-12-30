#!/usr/bin/env bash
# Builds the program for one kind of Mac, on either kind. pack/macos.sh puts both kinds together.
# Usage: pack/macos-program.sh aarch64|x86_64 OUTPUT_FILE
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
target=$1-apple-darwin
export MACOSX_DEPLOYMENT_TARGET=11.0
rustup target add "$target"
(cd "$here" && cargo build --release --bin nuvio-max --target "$target")
mkdir -p "$(dirname "$2")"
cp "${CARGO_TARGET_DIR:-$here/../../target}/$target/release/nuvio-max" "$2"
