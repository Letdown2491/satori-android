#!/usr/bin/env bash
# Builds the Scruple eCash SDK that the app's wallet uses. It isn't on Maven Central, so this
# builds it from a fixed commit of scruple-mint into .scruple-sdk/, where Gradle looks for it.
#
# Needs git, a C compiler, JDK 17, the Android SDK with an NDK, and Rust with the
# aarch64-linux-android target. Run it once, and again whenever SCRUPLE_MINT_REF changes.
set -euo pipefail

SCRUPLE_MINT_REF="e5d110f767152b6f9f623cbc5cfd0d077105ac23"
SCRUPLE_MINT_URL="${SCRUPLE_MINT_URL:-https://github.com/scruple-money/scruple-mint.git}"

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="$root/.scruple-sdk"
stamp="$out/ref"

if [[ -f "$stamp" && "$(cat "$stamp")" == "$SCRUPLE_MINT_REF" ]]; then
  echo "The Scruple SDK is already built from $SCRUPLE_MINT_REF."
  exit 0
fi

work="${SCRUPLE_SDK_WORK:-$(mktemp -d)}"
src="$work/scruple-mint"
if [[ -z "${SCRUPLE_SDK_WORK:-}" ]]; then
  trap 'rm -rf "$work"' EXIT
fi

mkdir -p "$src"
git -C "$src" init -q
git -C "$src" fetch -q --depth 1 "$SCRUPLE_MINT_URL" "$SCRUPLE_MINT_REF"
git -C "$src" checkout -q --force FETCH_HEAD
# A reused folder may hold leftovers. Build folders are ignored by Git and stay.
git -C "$src" clean -fdq

bash "$src/sdk/kotlin/scripts/build-native.sh" android --release --abis arm64-v8a

rm -rf "$out"
mkdir -p "$out/maven"
(cd "$src/sdk/kotlin" && ./gradlew --no-daemon -Dmaven.repo.local="$out/maven" publishToMavenLocal)
echo "$SCRUPLE_MINT_REF" > "$stamp"
echo "Built the Scruple SDK from $SCRUPLE_MINT_REF into $out"
