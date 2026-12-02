# 진단 부하 측정 (TASK-025)

진단 API(`POST /api/v2/planner/diagnose`)의 응답시간을 외부 API 지연 조건별로 측정한다.
실제 TMAP·TourAPI는 무료 한도(각 1,000건/일) 때문에 부하 측정에 쓰지 않고, 실측 응답시간 분포를 넣은 스텁으로 대체한다.
결과와 해석은 [TASK-025 Evidence](../../../docs/V2/docs/evidence/TASK-025.md)에 있다.

## 구성

| 파일 | 역할 |
|---|---|
| `external-stub.mjs` | 가짜 TourAPI·TMAP 서버(Node 내장 http, 의존성 없음). 응답은 서버 Adapter가 읽는 필드만 합성한다. |
| `real-latency-samples.json` | 실제 API 응답시간 표본(ms 값만). 스텁의 `real` 프로필이 여기서 무작위로 고른다. |
| `diagnosis-load.js` | k6 시나리오. 실행마다 로컬 측정 전용 계정을 만들고 진단을 반복 요청한다. |
| `run-matrix.sh` | 장소 수 × 지연 프로필 × 동시 사용자 매트릭스 실행. 끝나면 결과에서 토큰을 지운다. |
| `strip-setup-data.mjs` | k6 결과의 `setup_data`(측정 계정 토큰) 제거. 결과를 커밋하기 전에 반드시 실행한다. |
| `summarize.mjs` | 결과 폴더를 Markdown 표로 요약(p50·p95·200 비율·외부 호출 도달률·최대 동시 외부 호출). |

지연 프로필: `real`(실측 표본), `slow`(호출당 약 2초), `timeout`(호출 10%가 6초 → 서버 타임아웃 5초 초과).

## 실행

`apps/server`에서 실행한다. k6와 Node가 필요하다.

```bash
# 1. 스텁
node loadtest/external-stub.mjs 18090 real

# 2. 서버(외부 API 주소만 스텁으로 교체)
./gradlew.bat bootJar
SERVER_PORT=18080 PUBLIC_DATA_BASE_URL=http://127.0.0.1:18090/tour \
TMAP_BASE_URL=http://127.0.0.1:18090/tmap java -jar build/libs/busanfit-server-0.0.1-SNAPSHOT.jar

# 3. 매트릭스(약 40분). PLACE_IDS는 로컬 MySQL tourapi_place의 content_id 목록
PLACE_IDS=... OUT=결과폴더 LOG_DIR=로그폴더 STAGE=이름 bash loadtest/run-matrix.sh

# 4. 요약
node loadtest/summarize.mjs 결과폴더
```

부분 측정은 실행과 요약에 같은 `PROFILES`, `STOPS_LIST`, `USERS_LIST`를 지정한다. 실행 오류나 진단 표본 누락은 해당 조합의 `.failed` 파일에 표시되며 매트릭스가 비정상 종료된다. 같은 조합을 다시 실행해 성공하면 표시가 지워진다.

외부 호출 도달률 = 스텁이 받은 호출 수 ÷ (200 응답 수 × 장소 수 × 2). 응답시간만으로는 연결 실패가 빠른 미확인 응답으로 가려질 수 있어서 함께 본다.
`timeout` 프로필은 장소 조회가 실패하면 인접 경로를 호출하지 않으므로 약 90%가 정상이다.
측정 사이에 Windows TIME_WAIT 소켓이 비워질 때까지(약 2분) 기다리면 단계 간 조건이 같아진다.
