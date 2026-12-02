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
LOG_DIR="${LOG_DIR:-$OUT}"   # k6 콘솔 로그는 JSON과 중복이므로 Evidence 밖에 둘 수 있다.
mkdir -p "$OUT" "$LOG_DIR"
here="$(cd "$(dirname "$0")" && pwd)"
scratch="$(mktemp -d)"
trap 'rm -rf -- "$scratch"' EXIT
failed=0

for profile in $PROFILES; do
  duration=60s; [ "$profile" != real ] && duration=90s
  for stops in $STOPS_LIST; do
    for users in $USERS_LIST; do
      label="$STAGE-$profile-s$stops-u$users"
      # 이전 실행 결과가 남아 있어도 이번 조합을 검증할 때까지 요약에서 제외한다.
      echo "incomplete $label" > "$OUT/$label.failed"
      if curl -fsS "$STUB_URL/__profile?name=$profile" > /dev/null &&
        curl -fsS "$STUB_URL/__reset" > /dev/null &&
        "$K6" run --quiet --no-color -e BASE_URL="$BASE_URL" -e STOPS="$stops" -e USERS="$users" \
        -e DURATION="$duration" -e PLACE_IDS="$PLACE_IDS" \
        --summary-export "$scratch/$label.json" "$here/diagnosis-load.js" > "$LOG_DIR/$label.log" 2>&1 &&
        curl -fsS "$STUB_URL/__stats" > "$scratch/$label.stub.json" &&
        PROFILES="$profile" STOPS_LIST="$stops" USERS_LIST="$users" STAGE="$STAGE" \
          node "$here/summarize.mjs" "$scratch" > /dev/null; then
        node "$here/strip-setup-data.mjs" "$scratch"
        mv "$scratch/$label.json" "$scratch/$label.stub.json" "$OUT/"
        rm "$OUT/$label.failed"
        echo "done $label"
      else
        echo "failed $label" >&2
        rm -f "$scratch/$label.json" "$scratch/$label.stub.json"
        failed=1
      fi
    done
  done
done
exit "$failed"
