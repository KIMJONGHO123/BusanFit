#!/usr/bin/env bash
# TASK-025 측정 매트릭스 실행. 서버(BASE_URL)와 스텁(STUB_URL)이 이미 떠 있어야 한다.
# 사용: PLACE_IDS=... OUT=결과폴더 STAGE=baseline bash loadtest/run-matrix.sh
set -euo pipefail
K6="${K6:-k6}"
BASE_URL="${BASE_URL:-http://127.0.0.1:18080}"
STUB_URL="${STUB_URL:-http://127.0.0.1:18090}"
OUT="${OUT:?OUT 폴더 필요}"
STAGE="${STAGE:?STAGE 이름 필요}"
PROFILES="${PROFILES:-real slow timeout}"
STOPS_LIST="${STOPS_LIST:-3 6 10}"
USERS_LIST="${USERS_LIST:-1 20 50}"
mkdir -p "$OUT"
here="$(cd "$(dirname "$0")" && pwd)"

for profile in $PROFILES; do
  curl -s "$STUB_URL/__profile?name=$profile" > /dev/null
  duration=60s; [ "$profile" != real ] && duration=90s
  for stops in $STOPS_LIST; do
    for users in $USERS_LIST; do
      label="$STAGE-$profile-s$stops-u$users"
      curl -s "$STUB_URL/__reset" > /dev/null
      "$K6" run --quiet --no-color -e BASE_URL="$BASE_URL" -e STOPS="$stops" -e USERS="$users" \
        -e DURATION="$duration" -e PLACE_IDS="$PLACE_IDS" \
        --summary-export "$OUT/$label.json" "$here/diagnosis-load.js" > "$OUT/$label.log" 2>&1 || true
      curl -s "$STUB_URL/__stats" > "$OUT/$label.stub.json"
      echo "done $label"
    done
  done
done
