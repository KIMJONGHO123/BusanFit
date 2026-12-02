# AI Agent Development Workflow

## 1. 기본 원칙

AI에게 바로 "코드를 작성해라"라고 요청하지 않는다.

작업 전에 다음 문맥을 제공한다.

```text
Goal
+ Context
+ Rule
+ Architecture
+ Constraint
+ 완료 기준
```

## 2. 전체 Workflow

```text
Goal
 ↓
명세 / 문맥 / Rule / Architecture 확인
 ↓
Codex A
 ↓
코드 탐색
 ↓
구현 전 검증
 ↓
개발자 판단 필요 여부 확인
 ↓
구현
 ↓
자동 검증
 ├─ Unit Test
 ├─ Integration Test
 ├─ Architecture Test
 ├─ Static Analysis
 └─ Evaluation Set
 ↓
작업 브랜치 커밋·푸시 및 v2 대상 PR 생성
 ↓
PR 커밋 SHA 기준 검증·리뷰 (자동화 도입 후 CI 및 보조 리뷰 Agent 실행)
 ↓
같은 SHA의 Codex B 수동 독립 리뷰
 ↓
개발자 판단
 ↓
필요 시 수정 커밋·푸시 및 재검증
 ↓
Task Evidence 작성
 ↓
개발자 최종 확인
 ↓
개발자가 GitHub에서 Merge commit으로 직접 병합
 ↓
배포
```

## 3. 구현 전 검증

Codex A는 코드 작성 전에 최소 다음을 확인한다.

- 기존 Rule과 충돌하는가?
- Architecture 규칙을 위반하는가?
- Scope를 위반하는가?
- UNKNOWN을 SAFE로 처리하는가?
- 개발자 판단이 필요한 사항이 있는가?

## 4. 개발자 판단이 필요한 경우

```text
Codex A 문제 발견
 ↓
개발자에게 보고
 ↓
개발자 결정
 ↓
Codex A 작업 계속
```

Agent가 정책을 임의로 확정해서는 안 된다.

## 5. Codex B 리뷰 체크리스트

- 요구사항이 실제 구현되었는가
- Rule 의미가 바뀌지 않았는가
- Scope가 올바른가
- Architecture 경계를 위반하지 않았는가
- 핵심 불변조건을 위반하지 않았는가
- 테스트 누락이 없는가
- Evaluation이 충분한가

## 6. 리뷰 이후

문제가 있으면:

```text
Codex B Review
 ↓
개발자 판단
 ↓
Codex A에 리뷰 전달
 ↓
Codex A가 실제 문제인지 확인
 ↓
필요한 경우 수정
 ↓
자동 검증 재실행
 ↓
필요 시 Codex B 재리뷰
```

## 7. PR 병합 전 체크

리뷰 대상 SHA를 개발자에게 전달한 뒤에는 개발자가 리뷰 결과를 전달할 때까지 해당 작업 브랜치에 추가로 푸시하지 않는다.

병합 시점의 PR HEAD는 마지막으로 검증과 독립 리뷰를 마친 SHA와 같아야 한다. 예외는 리뷰 후 해당 Task Evidence 파일만 수정한 기록 커밋이다. 이 경우 마지막 리뷰 SHA부터 PR HEAD까지 각 기록 커밋의 변경 파일이 해당 Evidence 하나뿐인지 확인하고 그 결과를 기록한다. 다른 파일이 바뀌면 새 HEAD를 검증하고 다시 독립 리뷰를 받는다.

개발자가 최종 변경·리뷰 결과·Evidence를 확인한 뒤 GitHub에서 `Merge commit` 방식으로 직접 병합한다. Evidence의 중간 커밋 SHA를 `v2` 이력에 보존하기 위해 `Squash and merge`와 `Rebase and merge`는 사용하지 않는다.

- [ ] 요구사항 구현 완료
- [ ] Unit Test 통과
- [ ] Integration Test 통과
- [ ] Architecture Test 통과
- [ ] Static Analysis 통과
- [ ] Evaluation 통과
- [ ] Codex B 리뷰 완료
- [ ] Review 이후 수정 검증 완료
- [ ] Task Evidence 작성 완료
- [ ] 개발자 최종 확인 완료

## 8. 작업 폴더와 통합 책임

- Codex A는 `C:\BusanFit`, Codex C는 병렬 작업 시 `C:\BusanFit-C`를 사용한다. 두 폴더 모두 최신 `origin/v2`에서 Task마다 새 `task/<번호>-<설명>` 브랜치를 만들고 PR 하나를 연다.
- 병합 후 해당 Task 브랜치를 정리하고 작업 폴더는 유지한다. Codex A는 PR 충돌 해결과 병합 전 최종 검증을 담당한다.
- 상세 기준과 기존 독립 리뷰·개발자 승인 절차는 [AGENTS.md](../../../AGENTS.md)의 8·9·11절을 따른다.
- 2026-10-28의 TASK-010 병합 미실행 이력과 이번 역할 정리는 [TASK-013](evidence/TASK-013.md)에 기록한다.

## 9. 리뷰 자동화 전환

작업 브랜치의 커밋·푸시와 PR 생성은 개발자가 위임한다. 개발자는 실제 결함·중복·기각 여부를 판정하고 최종 병합을 승인한다. 작업 중 Evidence에 PR 번호와 대상 SHA를 남기며 병합된 기록은 보존한다.

자동화는 단계적으로 도입한다. 먼저 서버 테스트·Evaluation과 웹 검증을 CI로 옮기고, 과거 결함 백테스트를 거쳐 실제 PR에서 자동 리뷰와 수동 리뷰를 병행한다. 비교할 때 Codex B는 자동 댓글을 보지 않고 같은 커밋을 읽는다. PR별로 두 리뷰의 지적, 개발자 판정 및 수정 후 검증 결과를 기록한다.

병행 평가 기준은 백테스트와 실전 PR 3건(고위험 2건 이상)이다. 고위험 표본 부족 시 이후 고위험 PR을 추적하고 최대 10건에서 표본 수를 명시한다. 수동 리뷰 적용 범위 조정은 개발자의 별도 판단과 AGENTS.md 개정으로 반영한다.

**브랜치 보호 적용 순서.** 개발자가 이 절차 변경 PR 병합 직후 GitHub에서 `v2`의 PR 경유를 필수로 설정하고 관리자 우회를 차단한다. 1인 저장소이므로 GitHub의 필수 승인 인원은 설정하지 않는다. CI 상태 검사는 실제 검사 이름이 준비된 뒤 필수화한다. 보호 적용·직접 푸시 거부를 확인한 결과는 시점과 함께 Evidence에 남긴다. 긴급 해제 시 개발자가 사유·기간·복구 여부를 기록한다.
