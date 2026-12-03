#!/bin/bash
# The unsigned iOS IPA and its AltStore source into $3, for marketing version $1, build number $2,
# optional IPA filename $4 (default: PokeFlower.ipa), and optional release tag $5 (default: v$1).
# The Xcode project is generated first (XcodeGen).
set -euxo pipefail
version="$1"; build="$2"; out="$3"
ipa_name="${4:-PokeFlower.ipa}"
tag="${5:-v$version}"
derived="$(mktemp -d)"
xcodebuild -project iosApp/PokeDaisy.xcodeproj -scheme PokeDaisy \
    -configuration Debug -sdk iphoneos -destination 'generic/platform=iOS' \
    -derivedDataPath "$derived" ARCHS=arm64 CODE_SIGNING_ALLOWED=NO \
    MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$build" build
app="$derived/Build/Products/Debug-iphoneos/PokeDaisy.app"
test "$(plutil -extract CFBundleShortVersionString raw "$app/Info.plist")" = "$version"
test "$(plutil -extract CFBundleVersion raw "$app/Info.plist")" = "$build"
xcrun vtool -show-build "$app/PokeDaisy" | grep -E 'platform[[:space:]]+IOS$'
pkg="$(mktemp -d)"
mkdir -p "$pkg/Payload" "$out"
ditto "$app" "$pkg/Payload/PokeDaisy.app"
(cd "$pkg" && ditto -c -k --keepParent Payload "$OLDPWD/$out/$ipa_name")
python3 scripts/generate_altstore_source.py "$out/$ipa_name" "$tag" > "$out/source.json"
ls -l "$out"
