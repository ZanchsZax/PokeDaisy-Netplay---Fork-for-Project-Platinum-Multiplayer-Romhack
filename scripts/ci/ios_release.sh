#!/bin/bash
# The unsigned iOS IPA and its AltStore source into $3, for version $1, build number $2 (.gitlab-ci.yml's ios-release;
# was ios-release.yml). The Xcode project is generated first (XcodeGen).
set -euxo pipefail
version="$1"; build="$2"; out="$3"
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
(cd "$pkg" && ditto -c -k --keepParent Payload "$OLDPWD/$out/PokeDaisy.ipa")
python3 scripts/generate_altstore_source.py "$out/PokeDaisy.ipa" "v$version" > "$out/source.json"
ls -l "$out"
