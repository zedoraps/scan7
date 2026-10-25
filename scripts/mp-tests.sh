#!/usr/bin/env bash
# Multiplayer release test suite on two devices (docs/dev/MULTI_DEVICE.md §11): two emulators (or an
# emulator + a phone) with the debug build's TCP test radio play real shared games, driven from the
# JVM (app/app/src/mptestTest/.../device/*DeviceTest). JVM-only suites run with the normal unit tests.
#
#   scripts/mp-tests.sh --install                       # build + install the .tcp debug app on both, then run all
#   scripts/mp-tests.sh                                 # run all device scenarios (~30–45 min)
#   scripts/mp-tests.sh JoinDeviceTest ScoringDeviceTest # only these classes
#   scripts/mp-tests.sh 'ClaimDeviceTest.twoGuests*'     # a filter (Gradle --tests pattern below the device package)
#   HOST=localhost:5561 GUEST=localhost:5563 scripts/mp-tests.sh --install
#   scripts/mp-tests.sh --uninstall                     # remove the .tcp app + adb forward/reverse again
#
# Networking: the host phone listens on PORT (47070); `adb -s HOST forward tcp:FWD tcp:PORT` makes it
# reachable on this machine (FWD 47071, also for the JVM "fake phones"), `adb -s GUEST reverse
# tcp:PORT tcp:FWD` gives the guest phone 127.0.0.1:PORT. Works through the mini SSH tunnels too.
# Never use the user's phone: HOST / GUEST default to emu-1 / emu-2 (scripts/mini-emulators.sh).
# Evidence of failed scenarios (connection logs, state, screen, logcat): app/app/build/mptest/.
# Results: app/app/build/test-results/testDebugUnitTest/TEST-*DeviceTest.xml; known bugs are
# reported as skipped ("KNOWN BUG MP-…", docs/dev/TEST_FINDINGS.md).
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"
if [[ -z "${JAVA_HOME:-}" && -d "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]]; then
  export JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi

HOST=${HOST:-localhost:5561}
GUEST=${GUEST:-localhost:5563}
SUFFIX=${SUFFIX:-.tcp}
PKG=net.moesli.scan7$SUFFIX
PORT=${PORT:-47070}
FWD=${FWD:-47071}
GRADLE=(./gradlew "-Pscan7.idSuffix=$SUFFIX")

install=false
filters=()
for a in "$@"; do
  case $a in
    --install) install=true ;;
    --uninstall)
      for s in $HOST $GUEST; do adb -s "$s" uninstall "$PKG" || true; done
      adb -s "$HOST" forward --remove "tcp:$FWD" || true
      adb -s "$GUEST" reverse --remove "tcp:$PORT" || true
      exit 0 ;;
    *) filters+=("$a") ;;
  esac
done

for s in $HOST $GUEST; do
  adb -s "$s" get-state >/dev/null || { echo "device $s not connected (scripts/mini-emulators.sh start)"; exit 1; }
done

cd app
if $install; then
  "${GRADLE[@]}" assembleDebug
  apk=app/build/outputs/apk/debug/app-debug.apk
  adb -s "$HOST" install -r -t "$apk" &
  adb -s "$GUEST" install -r -t "$apk"
  wait
fi

adb -s "$HOST" forward "tcp:$FWD" "tcp:$PORT"
adb -s "$GUEST" reverse "tcp:$PORT" "tcp:$FWD"

tests=()
if ((${#filters[@]} == 0)); then
  tests=(--tests 'net.moesli.scan7.mptest.device.*')
else
  for f in "${filters[@]}"; do tests+=(--tests "net.moesli.scan7.mptest.device.$f"); done
fi

rm -f app/build/known-bugs.txt
SCAN7_MP_HOST=$HOST SCAN7_MP_GUEST=$GUEST SCAN7_MP_PKG=$PKG SCAN7_MP_PORT=$PORT SCAN7_MP_FWD=$FWD \
  "${GRADLE[@]}" testDebugUnitTest "${tests[@]}" --rerun -i | grep -E '^mptest:|KNOWN BUG|FAILED|PASSED|SKIPPED|tests completed|BUILD' || true

# Summary from the JUnit XML.
python3 - <<'EOF'
import glob, os, xml.etree.ElementTree as ET
tot = {"pass": 0, "fail": 0, "known": 0, "skip": 0}
known = {}
if os.path.exists("app/build/known-bugs.txt"):
    for line in open("app/build/known-bugs.txt"):
        bug, test, msg = (line.rstrip("\n").split("\t") + ["", ""])[:3]
        known[test] = f"{bug}: {msg}"
for f in sorted(glob.glob("app/build/test-results/testDebugUnitTest/TEST-net.moesli.scan7.mptest.device.*.xml")):
    for tc in ET.parse(f).getroot().iter("testcase"):
        name = tc.get("classname").rsplit(".", 1)[-1] + "." + tc.get("name")
        sk, fa = tc.find("skipped"), tc.find("failure")
        if fa is not None: tot["fail"] += 1; print("FAIL ", name, "-", (fa.get("message") or "")[:160])
        elif sk is not None and name in known: tot["known"] += 1; print("KNOWN", name, "-", known[name][:160])
        elif sk is not None: tot["skip"] += 1
        else: tot["pass"] += 1
print("mp-tests:", tot)
EOF
