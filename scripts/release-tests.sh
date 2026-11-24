#!/usr/bin/env bash
# Release test suite (app/app/src/androidTest/java/net/moesli/scan7/ui/e2e, @ReleaseTest): the game
# rules scenarios, ~170 UI tests, ~13 min on the managed device. Run before a release, not after every commit.
#
#   scripts/release-tests.sh                       # Gradle Managed Device (headless ATD emulator, API 34)
#   scripts/release-tests.sh --device localhost:5565 [Class …]   # an emulator that is already running,
#                                                  # class by class with `am instrument` (2 GB mini emulators:
#                                                  # a single run of everything can get OOM-killed)
#   CLASSES='SkyjoScenarios GameEndScenarios' scripts/release-tests.sh --device localhost:5561
#
# Managed device: downloads the google_atd image once (~1 GB), boots one emulator on this Mac (16 GB:
# never two at a time), installs, runs every @ReleaseTest and writes the report to
# app/app/build/outputs/androidTest-results/managedDevice/. Device mode: builds + installs the
# `.e2e` debug copy (-Pscan7.idSuffix=.e2e), prints one summary line per class, uninstalls at the end.
# Never use the user's phone (a device that isn't an emulator is refused, exit 2, unless ALLOW_PHONE=1). Failures marked "KNOWN BUG <id>" are listed in docs/dev/TEST_FINDINGS.md.
set -euo pipefail
cd "$(dirname "$0")/../app"
export JAVA_HOME=${JAVA_HOME:-"$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"}
export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"

ALL_CLASSES="Flip7ScoringScenarios VengeanceScoringScenarios BrutalModeScenarios SkyjoScenarios GameEndScenarios
RoundFlowScenarios AdjustTotalScenarios PlayersScenarios SoloScenarios NavigationScenarios TargetScenarios EdgeCaseScenarios"
SUFFIX=.e2e
PKG=net.moesli.scan7$SUFFIX

if [[ ${1:-} != --device ]]; then
    exec ./gradlew -Pscan7.releaseTests=true pixel6Api34AtdDebugAndroidTest "$@"
fi

SERIAL=${2:?usage: release-tests.sh --device <serial> [Class …]}
shift 2
# However the phone is reached (mDNS, IP, SSH tunnel on localhost).
if [[ "${ALLOW_PHONE:-}" != 1 && "$(adb -s "$SERIAL" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]]; then
    echo "Refusing to run on $SERIAL: not an emulator, or not reachable (ALLOW_PHONE=1 allows a phone)." >&2
    exit 2
fi
read -r -a CLASS_LIST <<<"$(echo ${*:-${CLASSES:-$ALL_CLASSES}})"
OUT=${OUT:-build/release-tests}
mkdir -p "$OUT"

./gradlew -q -Pscan7.idSuffix=$SUFFIX assembleDebug assembleDebugAndroidTest
adb -s "$SERIAL" install -r -t app/build/outputs/apk/debug/app-debug.apk | tail -1
adb -s "$SERIAL" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | tail -1

failed=0
for c in "${CLASS_LIST[@]}"; do
    log="$OUT/$c.txt"
    for attempt in 1 2; do
        adb -s "$SERIAL" shell am instrument -w -e class "net.moesli.scan7.ui.e2e.$c" \
            "$PKG.test/androidx.test.runner.AndroidJUnitRunner" >"$log" 2>&1 || true
        # "Process crashed" without a result: on the 2 GB mini emulators usually the low-memory
        # killer (adb logcat | grep lowmemorykiller). One more try after a pause.
        grep -qE '^OK \(|^Tests run' "$log" && break
        [[ $attempt == 1 ]] && { echo "    $c: no result, retrying once"; sleep 20; }
    done
    summary=$(grep -E '^OK \(|^Tests run' "$log" | tail -1 || true)
    [[ -z $summary ]] && summary="no result (crashed / OOM-killed?): see $log"
    printf '%-28s %s\n' "$c" "$summary"
    grep -qE '^OK \(' "$log" || failed=1
    grep -E '^[0-9]+\) ' "$log" | sed 's/^/    /' || true
done

adb -s "$SERIAL" uninstall "$PKG.test" >/dev/null || true
adb -s "$SERIAL" uninstall "$PKG" >/dev/null || true
echo "Logs: app/$OUT/"
exit $failed
