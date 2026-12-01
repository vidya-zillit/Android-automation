#!/bin/zsh
# Runs Android suite cases (one module, a few classes or single cases) on the connected phones, unattended.
#
#   tools/run-android-kit.sh <label> --tests <pattern> [--tests <pattern> …] [-Dzillit.<key>=<value> …]
#
#   tools/run-android-kit.sh payroll --tests com.zillit.automation.tests.PayrollTest
#   tools/run-android-kit.sh aec06   --tests 'com.zillit.automation.tests.ExpenseCardsTest.seed' \
#                                    --tests 'com.zillit.automation.tests.ExpenseCardsTest.rejectCard'
#
# Devices, Appium and the web login come from config/local.env (copy config/local.env.example once and fill it in);
# anything already exported in your shell wins. The log goes to build/kit-runs/<label>.log and the JUnit XML to
# build/test-results/test/ (copied to build/kit-runs/<label>-xml/). At the end it prints the pass / fail lines.
#
# Every case runs under the 3-minute stall watchdog (zillit.stallSeconds, default 180): a case with no phone command and
# no web step for that long FAILS with a screenshot and the run moves on to the next case.
set -u
cd "$(dirname "$0")/.." || exit 2
label=${1:?usage: tools/run-android-kit.sh <label> --tests <pattern> …}
shift
[ -f config/local.env ] && source config/local.env

: ${JAVA_HOME:=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home}
: ${ANDROID_HOME:=$HOME/Library/Android/sdk}
: ${ZILLIT_SERVER_URL:=http://127.0.0.1:4724}
: ${ZILLIT_APP_PACKAGE:=com.zillit.zillitapp.dev}
: ${ZILLIT_ALLOW_DATA_CHANGES:=true}
export JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT=$ANDROID_HOME ZILLIT_SERVER_URL ZILLIT_APP_PACKAGE ZILLIT_ALLOW_DATA_CHANGES
# The base session runs on user1's phone.
if [ -n "${ZILLIT_USER1_UDID:-}" ]; then export ZILLIT_UDID=${ZILLIT_UDID:-$ZILLIT_USER1_UDID}; fi
for v in ZILLIT_UDID ZILLIT_USER1_UDID ZILLIT_USER2_UDID ZILLIT_USER3_UDID ZILLIT_DEVICE_NAME ZILLIT_WEB_PROFILE ZILLIT_WEB_AGENT ZILLIT_EXTRA_WEB_PROFILES \
         ZILLIT_PROJECT E2E_AD_PROJECT IOS_PROJECT QA_OUT_DIR; do
  [ -n "${(P)v:-}" ] && export $v
done
if [ -z "${ZILLIT_UDID:-}" ]; then echo "Set ZILLIT_USER1_UDID (adb devices) in config/local.env"; exit 2; fi
if ! curl -s -m 5 "$ZILLIT_SERVER_URL/status" | grep -q '"ready":true'; then
  echo "Appium isn't answering at $ZILLIT_SERVER_URL — start it first (see RUNBOOK-android.md, 'Appium')."; exit 2
fi

out=build/kit-runs
mkdir -p $out
log=$out/$label.log
echo ">>> $label: $(date '+%F %T') → $log"
./gradlew --no-daemon --console=plain test "$@" > $log 2>&1
rc=$?
echo "exit=$rc" >> $log
rm -rf $out/$label-xml && mkdir -p $out/$label-xml && cp -p build/test-results/test/TEST-*.xml $out/$label-xml/ 2>/dev/null
grep -E "^[A-Za-z0-9]+Test > .* (PASSED|FAILED|SKIPPED)$" $log | sed -E 's/^([A-Za-z0-9]+Test) > ([A-Z]+-?[0-9]*[a-z]?) · .* (PASSED|FAILED|SKIPPED)$/\1 \2 \3/'
grep -E "tests completed" $log | tail -1
exit $rc
