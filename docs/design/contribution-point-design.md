# Task 10-1 기여 포인트 백엔드 구현 기록

| 항목 | 내용 |
|---|---|
| 기준 | 승인된 `feedback-improvement-design.md`(2026-12-09) §3.1·§5·§6·§7·§8·§12, 결제 백엔드 `51f2361` |
| 범위 | 포인트 계정·원장, 최초 5P, 첫 참여 1P 예약, 확정·반환, 담당자 1P 적립, 7일 만료, 내 포인트 조회 API |
| 제외 | 10-2 픽업 실적, 10-3 신고, 10-4 픽업 편의, 프론트엔드, 이력·관리자 조정·충전·양도·현금화 API, 스케줄러 |

승인 설계서는 기본 checkout의 미추적 파일이다. 이 문서는 그 설계를 구현하면서 정한 세부 사항과 근거만 기록한다.

## 1. 스키마(V12)

기여 포인트는 `V12__create_contribution_point.sql`로 `main`에 반영됐다. V10·V11은 초기 계획에서 영수증에 배정했던 번호이며 `main`에는 적용되지 않았다. 영수증 후속 마이그레이션의 현재 계획은 7절에 기록한다.

| 테이블 | 핵심 제약 |
|---|---|
| `point_account` | PK·FK `member_id`, `available_points >= 0` CHECK. 이 행의 `FOR UPDATE`가 회원 포인트 쓰기의 잠금 |
| `point_ledger` | `operation_key` UNIQUE, 자기 FK `source_reserve_id`, RESERVE만 `recruitment_id` FK. 종류별 부호·원본 연결·만료·사유와 **작업 키 형식**을 `ck_point_ledger_shape` 하나로 검사 |

| 종류 | 작업 키 | delta | 비고 |
|---|---|---:|---|
| WELCOME | `WELCOME:<memberId>` | +5 | 계정 생성과 같은 트랜잭션 |
| RESERVE | `RESERVE:<participationId>` | −1 | `recruitment_id`, `participation_id`, `expires_at = created_at + 7일` |
| CAPTURE | `RESOLVE:<reserveId>` | 0 | A7 최초 수령 |
| RETURN | `RESOLVE:<reserveId>` | +1 | 사유 `WITHDRAWN`, `RECRUITMENT_CANCELLED`, `UNPAID_EXCLUDED`, `NOT_PURCHASED`, `ZERO_AMOUNT`, `EXPIRED` |
| EARN | `EARN:<reserveId>` | +1 | 담당자 계정 |

- CAPTURE와 RETURN이 같은 키를 쓰므로 한 예약에 둘 중 하나만 들어간다. 작업 키를 CHECK로 원본 PK와 묶어 키만 바꿔 중복을 우회하는 행도 막는다.
- 설계서의 "미구매·0원"을 사유 두 개로 나눴다. 전량 미구매는 `NOT_PURCHASED`, 구매는 있지만 요청 금액 0원은 `ZERO_AMOUNT`다.
- 원장은 애플리케이션에서 INSERT만 한다(`@Immutable`, 변경 메서드 없음). DB 트리거로 막지는 않았다. 테스트 정리(`RecruitmentFixture.deleteAll`)가 원장을 지워야 하기 때문이다.

## 2. 서비스 연결 지점

모든 예약·확정·반환은 `ContributionPointService`의 메서드 하나를 기존 서비스가 **모집글 행을 잠근 같은 트랜잭션**에서 호출한다. 결제 필수가 아닌 모집에서는 아무것도 하지 않는다.

| 기존 서비스 | 위치 | 포인트 동작 |
|---|---|---|
| `ParticipationService.replaceMyOrder` | 새 참여 저장·flush 직후 | `reserveForNewParticipation` 1P 예약. 기존 주문 수정은 호출하지 않음 |
| `ParticipationService.withdraw` | 참여 삭제 직전 | `returnOnWithdraw` |
| `RecruitmentService.cancel` | 환불 예약 직후, 커밋 전 | `returnOnCancel` (PG 환불 결과와 무관) |
| `PurchaseService.start` | 미결제 제외 기록 직후 | `returnUnpaid` |
| `PurchaseService.confirm` | 환불·정산 예약 직후 | `returnWithoutSettlement` (비담당 요청 금액 0원) |
| `PaymentService.confirmPickup`(A7) | `settlement.confirmReceipt(now)` 직후 | `captureOnReceipt` 확정 + 담당자 적립, 만료면 반환만 |

`replaceMyOrder`와 A7은 `ContributionPointService.executeWithAccounts`로 트랜잭션을 연다(`replaceMyOrder`는 `@Transactional`에서 바꿨다). 필요한 계정이 없을 때 롤백 후 다시 실행하기 위해서다(3.3). 주문 입력 변환과 요청 규칙 검증도 콜백 안(모집글 잠금 전)에서 한다. 바깥 트랜잭션에 합류해 호출했을 때 잘못된 입력이면 기존 `@Transactional`처럼 그 트랜잭션을 롤백 전용으로 만들기 위해서다(독립 검증 P2). 철회·모집 취소·구매 단계는 예약이 있을 때만 포인트를 쓰고, 예약이 있으면 계정이 반드시 있으므로 기존 `@Transactional`을 유지한다. A8, 담당자 모집 완료, 중복 A7은 포인트를 바꾸지 않는다.

## 3. 트랜잭션과 잠금

### 3.1 잠금 순서

1. 모집글 행 `FOR UPDATE` (기존. 트랜잭션의 첫 DB 동작)
2. 영향받는 포인트 계정 행 `FOR UPDATE`, 회원 PK 오름차순
3. 계정마다 원장 범위 `FOR UPDATE` 조회 → 만료된 미종결 예약 RETURN(EXPIRED) → 요청 작업

만료 판정 시각은 계정 잠금을 모두 얻은 뒤 읽는다. 만료 반환 행에는 원본 예약 FK만 있어 다른 모집글 행을 읽거나 잠그지 않는다.

### 3.2 현재 읽기와 간격 잠금

기존 업무 검증(결제·참여 조회)이 REPEATABLE READ 스냅샷을 먼저 만들 수 있다. 그래서 잔액과 예약의 종료 여부는 스냅샷이 아니라 잠금 조회로 읽는다.

```sql
SELECT * FROM point_ledger FORCE INDEX (idx_point_ledger_account_expiry)
WHERE account_member_id = ? AND kind IN ('CAPTURE', 'RESERVE', 'RETURN') FOR UPDATE
```

- InnoDB의 범위 잠금은 마지막 일치 행 다음 레코드까지 잠근다. 종류 이름순으로 `WELCOME`이 계정 범위의 마지막이고 이 조회 전에 계정은 항상 초기화돼 있으므로, 잠금이 다른 회원의 원장 간격으로 넘어가지 않는다.
- 작업 키나 `source_reserve_id`로 "없는 행"을 잠금 조회하면 전역 간격 잠금이 생겨, 서로 다른 회원의 요청이 같은 간격에 INSERT하며 교착할 수 있다. 그래서 그런 조회는 쓰지 않는다.
- 모집의 예약 목록(존재와 소유자)은 일반 조회로 찾는다. 예약은 그 모집글 잠금을 쥔 트랜잭션에서만 생기므로 잠금 뒤 스냅샷이 정확하다(설계 §8.1). 종료 여부만 위 잠금 조회로 확인한다.
- 옵티마이저가 작은 테이블에서 전체 스캔 잠금을 고르지 않도록 인덱스를 강제한다.

### 3.3 계정 준비(설계와 다른 점)

설계는 "upsert → `FOR UPDATE` → 초기 지급 키 부재 확인 → 함께 초기화"다. 이 순서는 그대로 지키되, **업무 트랜잭션과 분리된 짧은 트랜잭션**에서 한다.

1. 업무 트랜잭션(주문 또는 A7)을 실행한다. 모집글 행 잠금이 첫 DB 동작이라는 기존 순서는 그대로다.
2. 포인트를 쓸 차례에 필요한 계정이 일반 조회로 보이지 않으면 내부 예외로 그 시도를 롤백한다.
3. 짧은 트랜잭션에서 계정과 WELCOME을 만들고, 1부터 다시 실행한다. 계정은 지워지지 않으므로 회원당 한 번만 일어난다.

근거:

- 업무 트랜잭션 안에서 초기화하면 부재 확인을 스냅샷으로 읽을 수 없고(이미 만들어진 스냅샷이 다른 요청의 초기 지급을 못 볼 수 있다), 잠금 조회로 읽으면 없는 키의 간격 잠금 때문에 신규 회원끼리 교착한다.
- 짧은 트랜잭션에서는 upsert와 계정 잠금 뒤의 첫 일반 조회가 부재 확인이라 스냅샷이 잠금 이후에 만들어진다. 먼저 잠금을 쥐었던 요청의 초기 지급이 반드시 보인다.
- 업무 트랜잭션 전에 모집을 미리 읽어 계정을 준비하는 방식은 "모집글 행 잠금이 첫 SQL"이라는 기존 테스트(`ParticipationApiTests.locksRecruitmentRowFirst`, 잠금 대기 동시성 테스트)를 깨서 쓰지 않았다.
- 계정 존재 확인은 일반 조회다. 없는 계정 행을 잠금 조회하면 PK 간격 잠금이 생기기 때문이다. 늦은 스냅샷 때문에 안 보였으면 다시 실행할 때 보인다.
- upsert 반환 건수나 중복 예외에 의존하지 않는다.
- 바깥 트랜잭션 안에서 호출되면 기존 `@Transactional`처럼 합류해 한 번만 실행한다(기존 동시성 테스트가 이렇게 부른다). 이때 계정이 없으면 다시 실행할 수 없어 예외로 끝난다. 운영 호출 경로(컨트롤러)는 바깥 트랜잭션이 없다.

결과:

- 다시 실행한 업무 트랜잭션이 실패해도(예: 정원 초과) 계정과 WELCOME(5P)은 남는다. 계정이 없을 때 지갑이 계산하는 값(5P/0P)과 같아 회원이 보는 잔액은 바뀌지 않는다.
- 첫 포인트 쓰기에서 업무 검증이 두 번 실행된다. 첫 시도는 전부 롤백된다.
- A7은 참여자가 그 모집에서 예약한 적이 있으면(만료·반환된 예약 포함) 담당자 계정을 잠그므로, 담당자 계정이 없으면 이때 만든다. 원본 예약이 없는 참여는 계정을 만들지 않는다(설계 §7).

### 3.4 원자성

- 예약 실패(잔액 부족 포함) → 주문 롤백. 잔액 검증을 원장 INSERT보다 먼저 한다.
- 주문 삭제 실패 → 반환 롤백. 반환 실패 → 모집 취소·환불 예약 롤백, PG 미호출.
- 적립 실패 → 수령 시각·정산 전이·확정 롤백.
- PG 호출은 기존처럼 커밋 뒤 트랜잭션 밖이다. 포인트는 PG를 호출하지 않는다.

## 4. 만료

`expires_at`은 최초 예약 시각 + 7일로 고정하며, 마감 연장이나 결제 취소·재결제로 바뀌지 않는다. `expires_at <= now`면 만료다.

- 조회: 저장 잔액 + 만료된 미종결 예약 = `availablePoints`, 기한 안의 미종결 예약 = `reservedPoints`. 읽기 전용 트랜잭션 하나에서 읽고 쓰지 않는다.
- 쓰기: 잠근 계정의 만료된 미종결 예약을 먼저 RETURN(EXPIRED)으로 기록한다. 이후 철회·취소·A7은 이미 종료된 예약을 건너뛰므로 반환·적립이 중복되지 않는다.
- 마감을 매일 연장하면 모집 중에도 예약이 만료될 수 있다(설계 §7.1). 그 뒤 기존 주문 수정·결제는 다시 예약하지 않고, 철회는 만료 사유로 반환한다.

## 5. API

`GET /api/members/me/contribution-points` → 200 `{"availablePoints": 4, "reservedPoints": 1}`.

- 로그인 필요(401 `UNAUTHENTICATED`). `X-Miri-Expected-Actor` 헤더 계약을 적용했다(`ActorBinding`, 없음·형식 오류 400, 불일치 409 `ACCOUNT_CHANGED`, 응답 `Cache-Control: no-store`).
- 계정이 없으면 5/0. DB 쓰기 없음.
- 주문 `PUT /api/recruitments/{id}/participations/me`: 결제 필수 모집의 비담당 신규 참여에서 잔액이 없으면 409 `INSUFFICIENT_CONTRIBUTION_POINTS`. 요청·성공 응답은 그대로다.

프론트 연동: `paymentRequired`가 참이고 본인이 담당자가 아니며 아직 참여하지 않았을 때만 1P 예약을 안내한다. 지갑 API가 404이면(포인트 미배포 서버) 안내를 숨긴다. 409 `INSUFFICIENT_CONTRIBUTION_POINTS` 뒤에는 지갑과 내 주문을 다시 조회한다.

## 6. 검증

Testcontainers MySQL과 Fake 결제 공급자만 쓴다.

| 테스트 | 내용 |
|---|---|
| `ContributionPointFlowTests` | 최초 5P·중복 없음, 담당자·결제 비필수 제외, 수정·재결제·재참여, 잔액 부족, 철회·모집 취소(환불 실패 포함)·미결제 제외·전량 미구매·0원·일부 구매, A7 확정·적립·중복, 환불 실패 보류 A7, A8·모집 완료·배포 전 참여, 7일 직전·정각·이후, 무배치 만료와 다음 주문의 실제 반환, 마감 반복 연장 후 만료, 동시성(마지막 1P, 동시 최초 지급, A7·만료 경합, A7·주문 혼합) |
| `ContributionPointRollbackTests` | 예약·반환·적립 실패 시 주문·삭제·수령·모집 취소 롤백 |
| `ContributionPointSchemaTests` | V12 적용·인덱스, 음수 잔액, 작업 키 유일, 종류별 모양 CHECK, FK |
| `ContributionPointApiTests` | 조회 응답·본인 전용·헤더 계약·조회 중 DB 무변경, 주문 409 |

모든 포인트 테스트는 끝에 원장 불변식(계정 잔액 = 원장 합계, 초기 지급 1회, 예약당 종료 1회, 확정 = 담당자 적립, 저장 잔액 합계 + 미종결 예약 = 초기 지급 합계)을 확인한다.

## 7. 남은 위험과 결정 사항

- Flyway 통합 순서(2026.12.10): `main`에 V12(포인트)·V13(거래 신고)이 먼저 반영됐다. 미공개 영수증 분석은 V14로 배정하고, 구매 확정 요약은 V15로 계획한다. 기본 `outOfOrder=false`를 유지한다. [영수증 분석 DB 설계](receipt-analysis-persistence.md#2-db-마이그레이션v14)
- 계정 준비가 별도 트랜잭션이라 실패한 주문 뒤에도 계정·초기 지급이 남는다(지갑 값은 같음). 3.3의 근거로 설계와 다르게 구현했으므로 승인이 필요하다.
- A7에서 만료·반환된 예약만 있어도 담당자 계정을 준비한다(적립은 없음).
- 원장 범위 잠금 조회는 회원의 전체 예약·종료 이력을 읽는다. MVP 규모에서는 문제없지만 이력이 많아지면 미종결 예약만 찾는 구조가 필요하다.
- 계정을 여러 개 만들어 5P를 모으거나 합의한 허위 수령은 탐지하지 않는다(설계 §3.1).
