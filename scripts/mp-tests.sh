#!/usr/bin/env bash
# Multiplayer release test suite on two devices (docs/dev/MULTI_DEVICE.md §11): two emulators (or an
# emulator + a phone) with the debug build's TCP test radio play real shared games, driven from the
# JVM (app/app/src/mptestTest/.../device/*DeviceTest). JVM-only suites run with the normal unit tests.
#
#   scripts/mp-tests.sh --install                       # build + install the .tcp debug app on both, then run all
#   scripts/mp-tests.sh                                 # run all device scenarios (~30–45 min)
#   scripts/mp-tests.sh JoinDeviceTest ScoringDeviceTest # only these classes
#   scripts/mp-tests.sh 'ClaimDeviceTest.twoGuests*'     # a filter (Gradle --tests pattern below the device package)
#   HOST=emulator-5554 GUEST=emulator-5556 scripts/mp-tests.sh --install   # other devices (default: emu-1 + emu-2 on mini)
#   scripts/mp-tests.sh --uninstall                     # remove the .tcp app + adb forward/reverse again
#
# Networking: the host phone listens on PORT (47070); `adb -s HOST forward tcp:FWD tcp:PORT` makes it
# reachable on this machine (FWD 47071, also for the JVM "fake phones"), `adb -s GUEST reverse
# tcp:PORT tcp:FWD` gives the guest phone 127.0.0.1:PORT. Works through the mini SSH tunnels too.
# Never use the user's phone: HOST / GUEST default to emu-1 / emu-2 (scripts/mini-emulators.sh); a device
# that isn't an emulator is refused (exit 2) unless ALLOW_PHONE=1.
# Evidence of failed scenarios (connection logs, state, screen, logcat): app/app/build/mptest/.
# Results: app/app/build/test-results/testDebugUnitTest/TEST-*DeviceTest.xml; known bugs are
# reported as skipped ("KNOWN BUG MP-…", docs/dev/TEST_FINDINGS.md). Exit code: not 0 when Gradle failed,
# a scenario failed or none ran.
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

# Never the user's phone, however it is reached (mDNS, IP, SSH tunnel on localhost).
may_use() {
  [[ "${ALLOW_PHONE:-}" == 1 || "$(adb -s "$1" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] && return
  echo "Refusing to use $1: not an emulator, or not reachable (ALLOW_PHONE=1 allows a phone)." >&2
  return 2
}

install=false
filters=()
for a in "$@"; do
  case $a in
    --install) install=true ;;
    --uninstall)
      for s in $HOST $GUEST; do may_use "$s" && adb -s "$s" uninstall "$PKG" || true; done
      adb -s "$HOST" forward --remove "tcp:$FWD" || true
      adb -s "$GUEST" reverse --remove "tcp:$PORT" || true
      exit 0 ;;
    *) filters+=("$a") ;;
  esac
done

for s in $HOST $GUEST; do
  adb -s "$s" get-state >/dev/null || { echo "device $s not connected (scripts/mini-emulators.sh start)"; exit 1; }
done
if [[ "$HOST" == "$GUEST" ]]; then echo "HOST and GUEST are the same device ($HOST)." >&2; exit 2; fi
for s in $HOST $GUEST; do may_use "$s" || exit 2; done

cd app
if $install; then
  "${GRADLE[@]}" assembleDebug
  apk=app/build/outputs/apk/debug/app-debug.apk
  adb -s "$HOST" install -r -t "$apk" &
  pid=$!
  adb -s "$GUEST" install -r -t "$apk" || { wait "$pid" || true; exit 1; }
  wait "$pid" # a bare `wait` would hide a failed install: mixed builds
fi

adb -s "$HOST" forward "tcp:$FWD" "tcp:$PORT"
adb -s "$GUEST" reverse "tcp:$PORT" "tcp:$FWD"

tests=()
if ((${#filters[@]} == 0)); then
  tests=(--tests 'net.moesli.scan7.mptest.device.*')
else
  for f in "${filters[@]}"; do tests+=(--tests "net.moesli.scan7.mptest.device.$f"); done
fi

# No results of an earlier run: a run that doesn't get to the tests must not show them.
rm -f app/build/known-bugs.txt app/build/test-results/testDebugUnitTest/TEST-net.moesli.scan7.mptest.device.*.xml
set +e
SCAN7_MP_HOST=$HOST SCAN7_MP_GUEST=$GUEST SCAN7_MP_PKG=$PKG SCAN7_MP_PORT=$PORT SCAN7_MP_FWD=$FWD \
  "${GRADLE[@]}" testDebugUnitTest "${tests[@]}" --rerun -i | grep -E '^mptest:|KNOWN BUG|FAILED|PASSED|SKIPPED|tests completed|BUILD'
gradle=${PIPESTATUS[0]}

# Summary from the JUnit XML.
python3 - <<'EOF'
import glob, os, sys, xml.etree.ElementTree as ET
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
        if fa is None: fa = tc.find("error")
        if fa is not None: tot["fail"] += 1; print("FAIL ", name, "-", (fa.get("message") or "")[:160])
        elif sk is not None and name in known: tot["known"] += 1; print("KNOWN", name, "-", known[name][:160])
        elif sk is not None: tot["skip"] += 1
        else: tot["pass"] += 1
print("mp-tests:", tot)
if tot["pass"] + tot["known"] + tot["fail"] == 0: sys.exit("mp-tests: no scenario ran")
sys.exit(tot["fail"] > 0)
EOF
summary=$?
if ((gradle != 0)); then echo "mp-tests: Gradle failed (exit $gradle)" >&2; fi
exit $((gradle != 0 || summary != 0))
