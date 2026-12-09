#!/usr/bin/env bash
# Build the iOS app, install it on a simulator and launch it.
# Usage: scripts/ios-run.sh [simulator-name-or-udid]   (default: "iPhone 18 Pro")
set -euo pipefail
cd "$(dirname "$0")/.."

export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
if [ -z "${JAVA_HOME:-}" ] && [ -d /opt/homebrew/opt/openjdk@17 ]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17
fi

DEVICE="${1:-iPhone 18 Pro}"
if [[ "$DEVICE" =~ ^[0-9A-F-]{36}$ ]]; then
  UDID="$DEVICE"
else
  UDID=$(xcrun simctl list devices available | grep -F "    $DEVICE (" | tail -1 | grep -oE '[0-9A-F-]{36}')
fi
[ -n "$UDID" ] || { echo "Simulator '$DEVICE' not found" >&2; exit 1; }

DERIVED="${DERIVED_DATA:-build/ios-derived}"
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug \
  -destination "platform=iOS Simulator,id=$UDID" -derivedDataPath "$DERIVED" \
  CODE_SIGNING_ALLOWED=NO build -quiet

APP=$(find "$DERIVED/Build/Products/Debug-iphonesimulator" -maxdepth 1 -name "*.app" | head -1)
xcrun simctl boot "$UDID" 2>/dev/null || true
xcrun simctl bootstatus "$UDID" -b >/dev/null
xcrun simctl install "$UDID" "$APP"
xcrun simctl terminate "$UDID" com.localtruco.app 2>/dev/null || true
xcrun simctl launch "$UDID" com.localtruco.app
echo "Launched on $DEVICE ($UDID)"
