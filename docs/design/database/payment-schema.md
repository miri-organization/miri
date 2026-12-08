# 결제 DB 설계 (Task 9-1)

| 항목 | 내용 |
|---|---|
| 상태 | Task 9-1 구현(V9). 결제 필수 모집의 테스트 결제·환불·모의 정산 |
| 마이그레이션 | [V9](../../../backend/src/main/resources/db/migration/V9__create_payment.sql). 번호는 main 병합 직전에 최신 main의 최대 번호 + 1로 확정한다([설계서](../payment-design.md) 6.4) |
| 관련 문서 | [결제 정책](../../policies/payment-policy.md), [설계서](../payment-design.md) 5·6·9장, [ERD](erd.md) |

## 테이블

| 테이블 | 역할 | 핵심 제약 |
|---|---|---|
| `recruitment.payment_required` | 결제 필수 모집 여부. 생성 시점 설정으로 고정, 기존 행 FALSE | `BOOLEAN NOT NULL DEFAULT FALSE` |
| `payment` | 결제 시도(결제창을 열 때마다 한 행) | `order_id`·`payment_key`·`confirm_idempotency_key` UNIQUE, 금액 100~1,000,000(`ck_payment_amount`), 상태별 필수 컬럼(`ck_payment_state`), 환불 금액 순서(`ck_payment_refund`), 생성 컬럼 `active_member_id` + UNIQUE `(recruitment_id, active_member_id)` |
| `payment_cancel` | 환불 거래(PG 취소 요청 하나) | 사유 3종, 생성 컬럼 `active_reason_type` + UNIQUE `(payment_id, active_reason_type)`(같은 사유의 진행 중·완료 환불 하나), 고정 멱등키 UNIQUE, 상태별 컬럼(`ck_payment_cancel_state`) |
| `settlement` | 모의 정산 몫(결제 참여자당 하나). 모집은 결제에서 도출 | `payment_id` UNIQUE, 상태 3종, 보류 사유 2종(`ck_settlement_hold_reason`), 상태별 컬럼(`ck_settlement_state`) |

## 설계 결정

| 결정 | 이유 |
|---|---|
| `payment`는 `(recruitment_id, member_id)`로 연결하고 participation FK를 두지 않는다 | 철회하면 참여 행을 지우는데(P3) FK `RESTRICT`가 실패한 시도 때문에 철회를 막으면 안 된다 |
| `active_member_id = CONFIRMING 또는 (PAID AND refunded_amount < amount)` | 모집·회원당 유효 결제 하나를 DB가 보장한다. 환불 "완료" 기준이라 취소 완료 확인 뒤에만 주문 잠금이 풀린다(D5). 엔티티는 이 컬럼을 매핑하지 않고 `Payment.isActive()`로 같은 식을 계산한다 |
| 정산에 모집 컬럼을 두지 않고 결제에서 도출한다 | 결제와 다른 모집에 연결될 수 없다. 복합 FK는 중복 컬럼과 `payment(id, recruitment_id)` UNIQUE가 추가로 필요하다(Task 9-1 독립 검증 결함 1) |
| 같은 사유 환불의 UNIQUE를 PENDING·DONE 행에만 적용한다 | 확정 실패한 참여자 취소를 새 행으로 다시 요청할 수 있게 하면서 이중 환불을 막는다(결함 3) |
| 환불 진행은 상태값 대신 `refund_reserved_amount`(PENDING+DONE)와 `refunded_amount`(DONE) | 상태 수를 줄이고 초과 환불을 CHECK로 막는다 |
| `payment_cancel.amount`·`settlement.amount`는 1원부터 | 차액과 요청 금액은 100원 미만일 수 있다(PoC: 50원 부분 취소 성공) |
| 재시도 시각 컬럼 없음 | 스케줄러·자동 폴링을 쓰지 않는다(D18). 재동기화 요청 때만 처리한다 |
| 카드 정보·토스 `secret`·영수증 URL 미저장 | 개인정보 최소화 |
| ENUM 대신 `VARCHAR` + CHECK, 바이너리 비교 문자셋 | 기존 V4·V8 관례 |

## 확인 결과 (Task 9-1)

`PaymentSchemaTests`(58건)가 Testcontainers MySQL 8.4에서 금액 경계(99·100·1,000,000·1,000,001), 상태별 필수 컬럼, 유효 결제 UNIQUE와 전액 환불 완료 후 해제, 환불 금액 순서, 사유별 UNIQUE, 정산 상태를 확인한다. 이 테스트로 `ck_settlement_state`가 `hold_reason = NULL`을 UNKNOWN으로 통과시키는 결함을 찾아 `hold_reason IS NOT NULL`을 명시했다. `PaymentPersistenceTests`는 엔티티 매핑(`ddl-auto: validate`)과 `isActive()`가 생성 컬럼과 같은지 확인한다.

독립 검증 반영 후 `PaymentSchemaTests`는 60건이며, 정산에 모집 컬럼이 없음과 확정 실패 후 참여자 취소 재요청·완료 후 재요청 거부를 추가로 확인한다.

책임 구분: 행 단위 불변식은 DB가, 정산 완료 조건(필요한 환불의 실제 완료)과 정산 금액 정합성(예약 환불 ≤ 결제 − 정산)은 도메인 `Settlement`가 결제의 환불 누계로, 환불 실패 시 보류 호출과 정산 이후 새 환불 금지·테이블 간 합계 불변식(설계서 9.3 I1~I7)은 9-3·9-4 서비스가 보장한다.
