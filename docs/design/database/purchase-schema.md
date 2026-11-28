# 구매 DB 상세 설계

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (G1~G11, 보완 사항, `ck_participation_amount_recheck` 승인 2026.11.28). Task 6-2a에서 V6과 엔티티 확장, Task 6-2b에서 금액·확정·완료를 구현 |
| 대상 | `recruitment`, `participation`, `order_item`에 추가하는 구매 컬럼과 CHECK |
| 관련 문서 | [구매 정책](../../policies/purchase-policy.md), [DB 논리 설계](logical-model.md), [ERD](erd.md), [모집 DB 설계](recruitment-schema.md), [참여·주문 DB 설계](order-schema.md) |

V6은 [V6__add_purchase_columns.sql](../../../backend/src/main/resources/db/migration/V6__add_purchase_columns.sql)이다. 새 테이블은 없고 기존 테이블에 `ALTER TABLE`로 컬럼을 추가한다(모집 정책 R10, 참여·주문 정책 P6). **[실측]** 은 Testcontainers 테스트(MySQL 8.4)로 확인한 내용이다.

## 1. 추가 컬럼

| 테이블 | 컬럼 | 타입 | 의미 |
|---|---|---|---|
| `recruitment` | `purchase_started_at` | DATETIME(6) NULL | 구매 시작 시각 |
| `recruitment` | `confirmed_at` | DATETIME(6) NULL | 구매 확정 시각 |
| `recruitment` | `completed_at` | DATETIME(6) NULL | 픽업 완료 시각 |
| `participation` | `requested_amount` | INT NULL | 요청 금액(원). NULL은 미입력. 담당자는 항상 NULL |
| `participation` | `amount_recheck_required` | BOOLEAN NOT NULL DEFAULT FALSE | 수량 변경으로 금액 재확인이 필요한지 |
| `order_item` | `actual_quantity` | INT NULL | 실제 구매 수량. NULL은 미확인 |
| `order_item` | `shortage_reason` | VARCHAR(100) NULL | 미구매 사유 |

- 모두 NULL 허용이거나 기본값이 있어 기존 행에 그대로 적용된다.
- 자동 0원 여부, 구매 결과(정상·일부·미구매), "전달할 음료 없음"은 저장하지 않고 계산한다(G3, 논리 설계 3장).
- `confirm_path`, `analysis_usage`는 2차 마일스톤이다. 추가할 때 기존 확정 행은 `MANUAL`, `NO_RECEIPT`로 채운다.

## 2. CHECK

| 이름 | 조건 | 근거 |
|---|---|---|
| `ck_recruitment_purchase_times` | OPEN·CLOSED는 세 시각 모두 NULL. PURCHASING은 시작만, PURCHASE_CONFIRMED는 시작·확정, COMPLETED는 세 시각 모두 있음. CANCELLED는 확정·완료 없음(시작은 PURCHASING 취소면 남음) | 상태와 시각의 일관성 |
| `ck_recruitment_purchase_time_order` | `confirmed_at`이 있으면 `purchase_started_at`이 있고 그 이후(같아도 됨). `completed_at`이 있으면 `confirmed_at`이 있고 그 이후 | 보완 5 |
| `ck_participation_requested_amount` | NULL 또는 0~1,000,000 | PAY-08, G9 |
| `ck_participation_amount_recheck` | 재확인 표시가 있으면 금액이 있음 | 보완 1: 금액이 비면 재확인 플래그도 초기화 |
| `ck_order_item_actual_quantity` | NULL 또는 0 이상 `quantity` 이하 | I5, PUR-03 |
| `ck_order_item_shortage_reason` | 사유가 있으면 실제 수량이 기록되어 있고 주문 수량보다 적음 | G7: 정상 구매·미확인 품목에 사유가 남지 않음 |

- CHECK에서 NULL 비교는 거짓이 아니라 UNKNOWN이라 통과한다. 그래서 시각 순서 CHECK는 앞선 시각이 NULL이 아님을 함께 쓴다.
- 기존 `ck_recruitment_closed_at`이 구매 이후 상태의 `closed_at`을 이미 보장한다. 마감 시각과 구매 시작 시각의 순서는 CHECK에 넣지 않았다(보완 5의 대상은 구매 시작·확정·완료).
- **CHECK로 막지 않는 규칙:** 다른 테이블을 봐야 하는 규칙(담당자 금액은 항상 NULL, 전량 미구매 참여자의 금액 NULL)은 서비스와 테스트가 보장한다. 사유 누락은 확정 시점에 검사하므로 CHECK에 넣지 않는다(논리 설계 4장).
- 새 인덱스는 없다. 구매 쿼리는 기존 `uk_participation_recruitment_member`(모집 기준)와 `idx_order_item_participation`을 쓴다.

## 3. JPA 매핑

| 엔티티 | 추가 | 메서드 |
|---|---|---|
| `Recruitment` | `purchaseStartedAt`, `confirmedAt`, `completedAt` | `startPurchase`, `requirePurchasing`, `cancelPurchasing`, `confirmPurchase`, `complete`(앞선 시각 이후인지 검사, J5), `isPurchaseConfirmed` |
| `Participation` | `requestedAmount`(Integer), `amountRecheckRequired` | `recordPurchase`, `applyNormalPurchase`, `hasPurchaseExceptions`, `isFullyUnpurchased`, `enterRequestedAmount`(자동 0원 대상 거부, 재확인 해제), `settleAutoZeroAmount`(확정 시 0 저장) |
| `OrderItem` | `actualQuantity`(Integer), `shortageReason` | `recordPurchase`(패키지 범위, 참여를 통해서만), `purchaseResult`, `purchasedAmount`(`long`) |

- 품목의 구매 결과도 주문처럼 `Participation`을 통해서만 바꾼다. 수량 변경과 금액 상태 갱신(초기화, 재확인)이 한곳에서 함께 일어난다.

## 4. 주요 쿼리

| 용도 | 쿼리 |
|---|---|
| 잠금 | `RecruitmentRepository.findByIdForUpdate` (트랜잭션 첫 SQL, 조인 없음) |
| 구매 시작의 다른 참여자 | `existsByRecruitmentIdAndMemberIdNot` |
| 수량·금액 저장, 일괄 반영, 확정, 완료, 구매 시트 | `findAllWithMemberAndItems`(참여·회원·품목 `join fetch`) + 옵션 배치 |
| PURCHASING 취소의 기록된 구매 | `ParticipationRepository.existsPurchasedItem` (`actual_quantity >= 1`인 품목 존재) |

## 5. Task 6-2a 확인 결과 [실측]

| 항목 | 결과 | 테스트 |
|---|---|---|
| V6 적용과 스키마 검증 | Flyway 이력 1~6, `ddl-auto: validate` 통과, 기존 행은 NULL·기본값 | `PurchaseSchemaTests` |
| 상태별 구매 시각, 시각 순서 | 상태와 맞지 않는 시각 조합과 역순 시각 거부, 같은 시각 허용, PURCHASING 취소 행의 시작 시각 허용 | `PurchaseSchemaTests` |
| 금액·수량·사유 CHECK | 금액 0~1,000,000 경계, 금액 없는 재확인 거부, 실제 수량 0~주문 수량, 정상 구매·미확인 품목의 사유 거부, 사유 100자 초과 거부, 실제 수량보다 작은 주문 수량으로의 변경 거부 | `PurchaseSchemaTests` |
| 기존 V4 경계 행 | 구매 시작 시각 없는 PURCHASING 행은 V6에서 거부되므로 V4 테스트의 해당 행을 CLOSED로 바꿨다 | `RecruitmentSchemaTests` |
| 잠금 순서 | 구매 시작, 수량 저장, 일괄 반영의 첫 SQL이 조인 없는 `for update` | `PurchaseApiTests` |
| 구매 시트 쿼리 수 | 3개(모집, 참여·회원·품목, 옵션 배치) | `PurchaseApiTests` |
| 동시 요청 | 시작 ↔ 취소, 시작 중복, 수량 저장 ↔ 취소, 일괄 반영 ↔ 예외 저장, 서로 다른 품목 저장, 잠금 대기 중 마감 경과가 어느 순서든 정책과 일치 | `PurchaseConcurrencyTests` |

## 6. Task 6-2b 확인 결과 [실측]

| 항목 | 결과 | 테스트 |
|---|---|---|
| NULL과 0원 | 미입력 NULL, 직접 입력 0, 자동 0원(응답 0, 확정 시 0 저장)을 구분. 담당자는 확정 후에도 NULL | `PurchaseConfirmationApiTests` |
| 금액 저장 제한 | 담당자 본인과 자동 0원 대상은 409, 범위 밖 400, 다른 모집의 참여 400, 한 줄이라도 거부되면 전체 미반영 | `PurchaseConfirmationApiTests` |
| 확정 조건 | 5단계마다 확정 실패 코드가 구매 시트의 첫 `blockers`와 같고, 실패해도 참여·금액이 바뀌지 않음 | `PurchaseConfirmationApiTests` |
| 확정 이후 불변 | 확정·완료 후 수량·일괄 반영·금액·취소·주문·철회 모두 409, 품목과 참여 행 전체가 그대로 | `PurchaseConfirmationApiTests` |
| 참고 금액 | 한 잔 가격 INT 최댓값 × 2잔을 `long`으로 응답 | `PurchaseConfirmationApiTests`, `PurchaseRecordingTests` |
| 참여자 공개 | 확정 전·취소 모집은 `purchase: null`, 확정 후 본인 결과와 금액만, 다른 참여자 정보·회원 ID·이메일 없음 | `PurchaseConfirmationApiTests`, `PurchaseFlowIntegrationTests` |
| 시각 순서 | 시작 ≤ 확정 ≤ 완료, 같은 시각 허용, 앞선 시각보다 이르면 `IllegalStateException`으로 상태 유지 | `RecruitmentTests`, `PurchaseConcurrencyTests` |
| 세션·CSRF를 거친 전체 흐름 | 주문 → 마감 → 시작 → 일괄 반영 → 예외 수정 → 금액 → 확정 → 참여자 확인 → 완료, 담당자 음료만 구매한 종료, 전량 미구매의 취소 | `PurchaseFlowIntegrationTests` |
| 동시 요청 기본 검증 | 확정 ↔ 수량 저장, 확정 ↔ 금액 저장(조건 재검사), 확정 ↔ 취소, 확정·완료 중복 | `PurchaseConcurrencyTests` |

## 7. Task 6-3 결함 수정 확인 결과 [실측]

| 항목 | 결과 | 테스트 |
|---|---|---|
| 한 요청의 품목 순서와 금액 상태 | 아메리카노 2→0, 크로플 0→1(금액 6,000원)을 두 순서로 보내도 금액 6,000원과 재확인 TRUE로 같다. 최종 전량 미구매면 두 순서 모두 초기화. 수정 전에는 아메리카노를 먼저 보내면 금액이 지워졌다 | `PurchaseApiTests`, `PurchaseRecordingTests` |
| 사유의 유니코드 줄 구분자 | U+2028·U+2029가 중간·앞·뒤에 있으면 400. 수정 전에는 저장됐다 | `PurchaseApiTests` |
| 잠금 순서별 경쟁 | 11개 경쟁 상황을 양쪽 잠금 순서로, 중복 전이 3개를 한 순서로 재현해 요청 결과와 최종 상태·수량·금액·재확인·시각을 대조. 3회 연속 실행에서 같은 결과 | `PurchaseConcurrencyTests` |
