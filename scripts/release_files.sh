#!/usr/bin/env bash
# Write the two files a release needs beside its installers:
#   latest.properties   what the app's updater (src/Updater.java) reads: the version, and each
#                       installer's (and update zip's) name, size and SHA-256
#   release-notes.md    this version's section of CHANGELOG.md
#
# Usage: scripts/release_files.sh <version> <folder with the installers> [--allow-missing]
#   --allow-missing     don't insist on every platform's installer (for local update tests)
set -eo pipefail
V="$1"; DIR="$2"; ALLOW="${3:-}"
[ -n "$V" ] && [ -d "$DIR" ] || { echo "usage: $0 <version> <folder> [--allow-missing]" >&2; exit 2; }
HERE="$(cd "$(dirname "$0")/.." && pwd)"

sha_of() { if command -v shasum >/dev/null; then shasum -a 256 < "$1"; else sha256sum < "$1"; fi | cut -d' ' -f1; }

OUT="$DIR/latest.properties"
echo "version=$V" > "$OUT"
add() {   # add <key> <file>
    if [ ! -f "$DIR/$2" ]; then
        [ "$ALLOW" = --allow-missing ] && return 0
        echo "error: $DIR/$2 is missing" >&2; exit 1
    fi
    { echo "$1.file=$2"; echo "$1.size=$(wc -c < "$DIR/$2" | tr -d ' ')"; echo "$1.sha256=$(sha_of "$DIR/$2")"; } >> "$OUT"
}
add windows-setup    "Orrerium-$V-setup.exe"
add windows-portable "Orrerium-$V-windows-x64.zip"
add mac-arm64        "Orrerium-$V-MacOS-AppleSilicon.dmg"
add mac-x64          "Orrerium-$V-MacOS-Intel.dmg"
# The same apps as in the .dmg files: a copy that updates itself fetches only the changed files from these.
add mac-arm64-zip    "Orrerium-$V-MacOS-AppleSilicon-update.zip"
add mac-x64-zip      "Orrerium-$V-MacOS-Intel-update.zip"

tr -d '\r' < "$HERE/CHANGELOG.md" | awk -v h="## [$V]" '
    index($0, h) == 1 { on = 1; next }
    /^## / { on = 0 }
    on { print }' > "$DIR/release-notes.md"
if [ "$ALLOW" != --allow-missing ] && ! grep -q '^- ' "$DIR/release-notes.md"; then
    echo "error: CHANGELOG.md has no entry for $V" >&2; exit 1
fi
# While the Mac app isn't notarized, macOS stops its first launch: say how to open it. (CI sets APPLE_ID when it is.)
if [ -z "$APPLE_ID" ]; then
    cat >> "$DIR/release-notes.md" <<'EOF'

### Opening it on a Mac the first time
macOS says it "could not verify" that Orrerium is free of malware, because the app isn't registered with Apple. It has not found any. If you downloaded it from this page:

1. Click **Done**, not Move to Trash.
2. Open **System Settings > Privacy & Security**, scroll down and click **Open Anyway**. The button is there for about an hour after you try to open the app.
3. Confirm with your password. You only do this once.

On macOS 14 and earlier, Control-click the app and choose **Open** instead. If your Mac says the app **will damage your computer** or contains malware, don't open it, and please report it.
EOF
fi
cat "$OUT"
