# TASK-026 Evidence — 리뷰 자동화 2단계 PR CI

## 1. Task ID

`TASK-026` · `task/026-pr-ci` · [PR #3](https://github.com/KIMJONGHO123/BusanFit/pull/3)

## 2. Goal

`v2` 대상 PR마다 서버·웹 검증을 실행하고 두 검사의 성공을 병합 조건으로 적용한다.

## 3. 관련 요구사항

서버는 MySQL 서비스 컨테이너로 Gradle check를 실행한다. 웹은 build, lint, 순수 계약 테스트를 실행한다. PR HEAD와 실제 테스트한 병합 SHA, 통과·실패·생략 건수 및 실패 테스트명을 검사 요약에 남긴다.

## 4. 관련 문서 / Rule

[AGENTS.md 9·11절](../../../../AGENTS.md), [개발 절차 9절](../05-development-workflow.md), [1단계 Evidence](TASK-024.md), 개발자 로컬 계획서 `PLAN-review-automation.md` 2단계.

## 5. 변경 파일

- `.github/workflows/pr-ci.yml`, `.github/scripts/report_tests.py`
- `apps/web/package.json`, `apps/web/playwright.contract.config.ts`
- `apps/web/tests/` 아래 diagnosis, places, planner, route-map spec의 순수 계약 사례에 선택 태그 추가
- 이 Evidence 및 GitHub 저장소의 기존 `v2-protection` ruleset 설정

## 6. Codex A 주요 판단

최신 `origin/v2`에서 브랜치를 생성했다. 열린 PR과 두 작업 폴더에서 번호 중복이 없었고 C 폴더의 기존 미커밋 변경은 보존했다. CI와 테스트 선택만 변경하므로 진단 Rule, 지역 Scope, 도메인 경계 및 UNKNOWN 처리 정책에 영향이 없다.

서버와 웹을 읽기 전용 권한의 별도 작업으로 실행한다. MySQL 8.4 컨테이너에만 쓰는 일회용 DB 접속 설정으로 기존 테스트가 임시 스키마를 생성·정리한다.

서버 테스트가 하나라도 실패하거나 JUnit 보고서에 테스트 결과가 없으면 서버 검사가 실패한다. 생략을 실패로 처리하는 범위는 `PlaceImportMySqlTest`뿐이다. 이 클래스의 결과가 없거나 소속 테스트가 한 건이라도 생략되면 서버 검사가 실패한다. 8절의 실시간 API 테스트 2건은 생략을 허용하며 검사 요약에 기록한다.

웹은 브라우저·Vite 서버 없이 순수 계약 사례를 한 번씩 실행한다. 브라우저 E2E와 실제 외부 API 호출은 2단계 범위에서 제외한다.

## 7. 구현 전 개발자 판단 요청

추가 판단 요청 없음. 작업 범위와 PR 보호 정책은 개발자 요청 및 개발 절차 9절을 따랐다.

## 8. 자동 검증 결과

구현 커밋 `fb19e4a7b27dd5106081a372fde3d90602a6966d`의 [PR CI 실행](https://github.com/KIMJONGHO123/BusanFit/actions/runs/46913808626)에서 두 작업이 통과했다. GitHub가 테스트한 PR 병합 SHA는 `3bfc17bb0100a91245c77bbe391bfff8ccf595fb`다.

| 항목 | 검증 결과 |
| --- | --- |
| 서버 단위·통합 | CI의 `bash gradlew --no-daemon check` 통과. 로컬에서도 MySQL 활성화 후 `gradlew.bat check --rerun-tasks` 통과. 로컬 JUnit 전체 208건 중 206건 통과, 실패 0건, 실시간 API 2건 생략(DiagnosisLiveTest, TmapClientLiveTest) |
| MySQL 필수 실행 | CI 서비스 초기화, Gradle check, MySQL 결과 검사가 모두 통과. 로컬 JUnit에서도 PlaceImportMySqlTest 9/9 통과 |
| 아키텍처 | DiagnosisArchitectureTest 2/2 통과 |
| 정적 분석 | Gradle checkstyleMain·checkstyleTest, 웹 ESLint 경고 허용 0건 기준 통과 |
| 웹 빌드·계약 | CI의 npm ci, TypeScript·Vite build 및 계약 테스트 7/7 통과. 로컬 build·lint·계약 7/7 재현 |
| 결과 검사 실패 경로 | 임시 JUnit 입력 4종(보고서 없음, MySQL 클래스 없음, MySQL 생략, MySQL 실패)이 각각 종료 코드 1. 정상 로컬 서버 보고서는 0 |

## 9. Evaluation 결과

DiagnosisEvaluationTest 22/22 통과. 기존 Evaluation은 서버 Gradle check에 포함된다.

## 10. Codex B Review

`922184480fc2642cca4221cd1fd18992a50f7e53`의 독립 리뷰 결과는 **CHANGES_REQUIRED**였다. 낮은 중요도 지적 1건으로, 6절에서 테스트 생략으로 서버 검사가 실패하는 범위를 명시하도록 요청했다.

Codex B는 `10e800b7bdc2f245548a32ee4c6c2331f9d90bf1`을 읽기 전용으로 재검토했다. 6절의 생략 처리 범위가 검사 스크립트 및 8절의 실시간 API 테스트 2건 생략 기록과 일치해 이전 지적이 해소됐다. 재리뷰 결과는 **APPROVE**다.

## 11. Review 이후 수정사항

`.github/scripts/report_tests.py`의 서버 실패 조건과 8절의 실행 결과를 대조해 지적을 수용했다. 6절에 전체 서버 테스트의 실패 조건, `PlaceImportMySqlTest`의 필수 실행 조건, 실시간 API 테스트의 생략 처리를 명시했다.

## 12. 최종 검증 결과

### v2 보호 설정과 직접 푸시 시험 (KST)

- 기존 [v2-protection 규칙](https://github.com/KIMJONGHO123/BusanFit/rules/28577748)은 `refs/heads/v2`에 활성 상태였다. PR 필수, 필수 승인 0명, Merge commit만 허용, 삭제·강제 푸시 차단, 우회 대상 0개이며 관리자 계정의 우회 권한 조회값은 `never`였다.
- 2026-12-03 00:20:32, 원격 v2를 부모로 하고 동일 트리를 가진 빈 시험 커밋 `f595850526395db5c287ae93d388ed5969115657`을 일반 fast-forward push로 v2에 전송했다. GitHub가 `GH013` 및 `Changes must be made through a pull request.`로 거부했다(종료 코드 1).
- 00:23:28, PR #3에서 관측한 `Server check`와 `Web build lint contracts`를 같은 ruleset의 필수 상태 검사로 추가했다. 두 검사 모두 GitHub Actions 앱 ID `15368`로 제한했다. 최신 base 반영 강제 옵션은 꺼져 있다. 유효 브랜치 규칙과 `gh pr checks 3 --required`에서 두 이름을 확인했다.
- 00:23:44, 같은 시험 커밋을 다시 직접 푸시했다. GitHub가 PR 필수 및 `2 of 2 required status checks are expected.`를 함께 반환했다(`GH013`, 종료 코드 1). 두 시험 모두 전후 `git ls-remote origin refs/heads/v2` 결과는 `51adedcc81a74ca88380db3e6e31c83ead9020e8`이었다.

최초 독립 리뷰 대상 `9221844`에서 서버·웹 필수 검사와 웹 계약 테스트 7건이 통과했다. [최초 리뷰 대상 CI 실행](https://github.com/KIMJONGHO123/BusanFit/actions/runs/46914495921)

재리뷰 승인 SHA `10e800b`에서도 두 필수 검사가 통과했다. 승인 SHA 이후 이 승인 기록 커밋의 변경 파일은 `docs/V2/docs/evidence/TASK-026.md` 하나다. 개발자 최종 확인 및 Merge commit 병합 대기. [재리뷰 대상 CI 실행](https://github.com/KIMJONGHO123/BusanFit/actions/runs/46918087635)

## 13. Commit / PR

[PR #3](https://github.com/KIMJONGHO123/BusanFit/pull/3)의 구현·검증 커밋은 `fb19e4a7b27dd5106081a372fde3d90602a6966d`이다. 리뷰 지적을 반영한 `14dba721a6e8465572d45fea5cf320bcf67f905a`에서 두 필수 검사가 다시 통과했다. 리뷰 대상 `9221844` 이후 수정 커밋과 이 검증 기록 커밋의 변경 파일은 각각 `TASK-026.md` 하나다. [수정 커밋 CI 실행](https://github.com/KIMJONGHO123/BusanFit/actions/runs/46917591004)
