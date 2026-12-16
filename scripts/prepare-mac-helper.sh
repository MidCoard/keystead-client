#!/bin/bash
# An ad-hoc signature identifies one binary. Keep that exact identity across
# arm64 releases while both the helper source and its embedded plist match.
set -euo pipefail
export LC_ALL=C
unsigned=$1
target=$2
reuse=$3
mkdir -p "$(dirname "$target")"
work=$(mktemp -d "$(dirname "$unsigned")/.mac-helper.XXXXXX")
cleanup() {
    if [[ -d "$work/mount" ]]; then
        hdiutil detach "$work/mount" || exit 1
    fi
    rm -rf "$work"
}
trap cleanup EXIT
staged="$work/keystead-mac-secure-store"

digest() { shasum -a 256 "$1" | awk '{print $1}'; }

# macOS Bash 3.2 can continue past a failed [[ ... ]] even with errexit enabled.
verify_digest() {
    if [[ "$(digest "$1")" != "$2" ]]; then
        echo "Keystead SHA-256 mismatch for $(basename "$1")" >&2
        exit 1
    fi
}

if [[ -n "$reuse" && "$(uname -m)" == arm64 &&
      "$(digest src/main/swift/KeysteadMacSecureStore.swift)" == e387b5dd8405dc2b3a1a50b1242c8e65f448f810505b4ae051575a7e79b48210 &&
      "$(digest src/main/swift/KeysteadMacSecureStore-Info.plist)" == 6848029bbb5a613a4f90c3bb6ea325d7c5ab3da631be9b498daa98fe60122435 ]]; then
    if [[ "$reuse" == release ]]; then
        curl --fail --location --retry 3 --proto '=https' -o "$work/client.dmg" \
            https://github.com/MidCoard/keystead-client/releases/download/v1.2.1/Keystead-1.2.1.dmg
        verify_digest "$work/client.dmg" 1eb2178cc5014e1135dbb5a870ba01b40e53889db3934a47dca4cc95cd6be242
        hdiutil attach -readonly -nobrowse -mountpoint "$work/mount" "$work/client.dmg"
        reuse="$work/mount/Keystead.app/Contents/app/resources/keystead-mac-secure-store"
    fi
    cp "$reuse" "$staged"
    verify_digest "$staged" 5193cded599246f71b549f2efbe3f87dab7cb93f7d0affd5486987435cee8dcc
else
    cp "$unsigned" "$staged"
    codesign --force --sign - --identifier top.focess.keystead.touch-id-helper "$staged"
fi
chmod 755 "$staged"
codesign --verify --strict "$staged"
mv -f "$staged" "$target"
