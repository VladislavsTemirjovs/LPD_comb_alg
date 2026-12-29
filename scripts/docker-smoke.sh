#!/usr/bin/env sh
# E1 smoke test of a running container: health, UI, scenario catalog, one solve job with score analysis.
# Usage: scripts/docker-smoke.sh [base-url]        (default http://localhost:8081, e.g. after `docker compose up -d`)
# Needs curl and python3 (only to read JSON). Exits non-zero on the first failed check.
set -eu
B="${1:-http://localhost:8081}"

i=0
until curl -fsS "$B/actuator/health" 2>/dev/null | grep -q '"UP"'; do
  i=$((i + 1)); [ "$i" -ge 60 ] && { echo "FAIL health"; exit 1; }; sleep 2
done
echo "ok   health UP"

code=$(curl -s -o /dev/null -w '%{http_code}' "$B/")
[ "$code" = 200 ] || { echo "FAIL UI / -> $code"; exit 1; }
echo "ok   UI index.html"

curl -fsS "$B/api/scenarios" | grep -q '"xs-8x8"' || { echo "FAIL scenario catalog"; exit 1; }
echo "ok   scenario catalog"

id=$(curl -fsS -X POST "$B/api/jobs" -H 'Content-Type: application/json' \
  -d '{"scenarioId":"xs-8x8","weights":"PROFILE_S1_S8","spentLimitSeconds":5,"algorithm":"TABU_SEARCH"}' |
  python3 -c 'import sys, json; print(json.load(sys.stdin)["jobId"])')
i=0
while :; do
  phase=$(curl -fsS "$B/api/jobs/$id" | python3 -c 'import sys, json; print(json.load(sys.stdin)["phase"])')
  [ "$phase" = DONE ] && break
  case "$phase" in FAILED|STOPPED) echo "FAIL job phase $phase"; exit 1;; esac
  i=$((i + 1)); [ "$i" -ge 90 ] && { echo "FAIL job timeout ($phase)"; exit 1; }; sleep 2
done
curl -fsS "$B/api/jobs/$id/solution" | python3 -c '
import sys, json
d = json.load(sys.stdin)
assert d["feasible"], d["score"]
print("ok   job DONE, score", d["score"], "(xs-8x8 exact optimum of PROFILE_S1_S8: 0hard/650143soft)")'
# score analysis and /api/evaluate use Timefold "Score analysis", an Enterprise feature: they need the license
curl -fsS -o /dev/null "$B/api/jobs/$id/analysis" || { echo "FAIL score analysis (is the Timefold license supplied?)"; exit 1; }
echo "ok   score analysis"
curl -fsS -X POST "$B/api/evaluate" -H 'Content-Type: application/json' \
  -d '{"scenarioId":"xs-8x8","weights":"PROFILE_S1_S8","towers":["c2-3/cannon","c4-3/cannon","c3-5/archer","c5-5/archer"]}' |
  python3 -c 'import sys, json; s = json.load(sys.stdin)["report"]["score"]; assert s == "0hard/650143soft", s' \
  || { echo "FAIL evaluate"; exit 1; }
echo "ok   evaluate (manual layout = exact optimum 0hard/650143soft)"
curl -fsS -X POST "$B/api/simulate" -H 'Content-Type: application/json' \
  -d '{"scenarioId":"xs-8x8","towers":["c2-3/cannon","c4-3/cannon","c3-5/archer","c5-5/archer"]}' |
  python3 -c 'import sys, json; w = json.load(sys.stdin)["result"]["wavesCompleted"]; assert w == 40, w' \
  || { echo "FAIL simulate"; exit 1; }
echo "ok   simulate (40 waves)"
echo "smoke test passed"
