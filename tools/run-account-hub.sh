#!/bin/zsh
# Runs the Account Hub module suites on the two phones, unattended, in dependency order.
#
#   tools/run-account-hub.sh                     # all 14 modules
#   tools/run-account-hub.sh payroll timecard    # only these modules (names below), still in this order
#   EXTRA="-Dzillit.approveOwnDeals=true" tools/run-account-hub.sh timecard   # extra -D flags for every Gradle run
#
# Each module goes through tools/run-android-kit.sh (devices / web login from config/local.env); logs and JUnit XML in
# build/kit-runs/. A summary of every case is printed at the end. Re-run only what failed:
#   tools/run-android-kit.sh rerun $(python3 tools/failed-tests.py build/kit-runs/<label>-xml)
set -u
cd "$(dirname "$0")/.." || exit 2
P=com.zillit.automation.tests
EXTRA=${EXTRA:-}
want=("$@")
on() { [ ${#want[@]} -eq 0 ] || (( ${want[(Ie)$1]} )); }
run() { local label=$1; shift; tools/run-android-kit.sh "$label" "$@" ${=EXTRA}; }
passed() { grep -qE "$1 .* PASSED$" build/kit-runs/$2.log 2>/dev/null; }

on accounthub  && run accounthub  --tests $P.AccountHubTest
on asset       && run asset       --tests $P.AssetRegisterTest
on costreport  && run costreport  --tests $P.CostReportTest
on po          && run po          --tests $P.PurchaseOrderTest
on invoices    && run invoices    --tests $P.InvoicesTest
on talent      && run talent      --tests $P.TalentDealsTest
on crewdood    && run crewdood    --tests $P.CrewDoodTest
on ad          && run ad          --tests $P.AdDashboardTest
# Supporting Artistes reads a day the web AD kit has submitted today (see the runbook).
on sa          && run sa          --tests $P.SupportingArtistesTest
# Petty Cash is one chain: A1's SEED starts the run's float, B1–E1 build on it (class @Order 110–115).
on pettycash   && run pettycash   --tests "$P.PettyCash*Test"
# Expense Cards: AEC-10–23 / 29–33 use the card AEC-09 activates (same run).
on cards       && run cards       --tests $P.ExpenseCardsTest
# Time Card: Weekly posts the week Payroll reads (ATC-42/43 → android-timecard payrollWeek), so Payroll runs only after
# a Weekly whose ATC-43 passed. The Time Card SEED gives user1 an Active deal (approval on user2's phone needs
# -Dzillit.approveDealRefs=<ref> or -Dzillit.approveOwnDeals=true in EXTRA).
if on timecard; then
  run tc-weekly --tests $P.TimecardWeeklyTest --tests $P.TimecardDailyLoginTest
fi
if on payroll; then
  if [ -f build/kit-runs/tc-weekly.log ] && ! passed "TimecardWeeklyTest > ATC-43" tc-weekly; then
    echo ">>> payroll NOT RUN: Time Card Weekly's ATC-43 didn't post a week this run (APAY-06 needs it)"
  else
    run payroll --tests $P.PayrollTest
  fi
fi
if on timecard; then
  run tc-completer --tests $P.TimecardCompleterTest
  run tc-entries   --tests $P.TimecardEntriesTest
  run tc-review    --tests $P.TimecardReviewTest
fi
# Deal Memo without ADM-11 (approve; held back by the user). END is opt-in (-Dzillit.endDealRefs=<ref>).
if on dealmemo; then
  args=()
  for m in seed menus myDealPage completeDetailsLooked myNda approvalQueue sendGate rejectSheet fillDetails signAndSend \
           auditTrail allDealsList notices createGate editMenu endTimecardDeal sweep; do args+=(--tests "$P.DealMemoTest.$m"); done
  run dealmemo "${args[@]}"
fi

echo
echo "=== summary ($(date '+%F %T'))"
for f in build/kit-runs/*.log; do
  [ -f "$f" ] || continue
  printf '%-14s %s\n' "$(basename $f .log)" "$(grep -E 'tests completed' $f | tail -1 || true)$(grep -qE 'BUILD SUCCESSFUL' $f && echo 'all passed')"
done
