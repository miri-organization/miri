# MIRI 결제·모의 정산 정책

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (D1~D21 사용자 승인 2026.12.07, 9-0 PoC CONDITIONAL PASS 수용 2026.12.08). Task 9-1은 스키마·도메인 상태 모델·모집 연계 기반, 9-2 이후는 토스 연동·API·화면 |
| 목적 | 최종 발표에서 **테스트 결제와 자체 모의 정산**으로 거래 신뢰성 개선을 시연한다. 실제 금융 서비스가 아니다 |
| 적용 대상 | `payment_required = true`인 모집만. 그 밖의 모집은 기존 정책 그대로다 |
| 관련 문서 | [설계서](../design/payment-design.md)(근거·대안·시퀀스·PoC), [결제 DB 설계](../design/database/payment-schema.md), [구매 정책](purchase-policy.md), [참여·주문 정책](order-policy.md), [권한표](../spec/PERMISSION_MATRIX.md) 20장 |

**(Dn)** 은 설계서 14장의 최종 결정 번호다.

## 1. 범위

| 구분 | 내용 |
|---|---|
| 실제 테스트 API | 토스페이먼츠 결제창(카드 결제창, `method: "CARD"`), 승인, 조회, 전액·부분 취소. 테스트 키만 사용, 실제 출금 없음 |
| 자체 시뮬레이션 | 정산 대기·보류·완료(모의 정산, 실제 지급 없음), 참여자 수령 확인·미수령 신고 |
| 제외 | 지급대행·실제 계좌 지급, 실제 금전 거래, 라이브 키, 추가 결제, 웹훅, 스케줄러·자동 폴링, 메시지 큐, 관리자 분쟁 처리, 별도 결제 관리 페이지, 담당자 연락 두절 보호(D10) |

## 2. 결제 필수 모집 (D3)

- 모집 생성 시 서버 설정 `miri.payment.enabled`(환경변수 `MIRI_PAYMENT_ENABLED`, 기본 false) 값을 `recruitment.payment_required`에 저장하고 이후 바꾸지 않는다.
- 응답 `RecruitmentResponse.paymentRequired`로 화면에 알린다.
- `payment_required = false`인 모집에는 이 문서의 어떤 규칙도 적용하지 않는다(하위 호환).

## 3. 결제

| 규칙 | 내용 |
|---|---|
| 결제 시점 (D2) | 논리 상태 OPEN·CLOSED(시간 마감 포함)에서 구매 시작 전까지 |
| 결제 대상 | 비담당 참여자. 담당자 본인 주문은 결제·정산 대상이 아니다 |
| 결제 금액 (D15) | 결제 준비 시 서버가 주문 스냅샷으로 계산한 예상 금액(`Σ unit_price × quantity`). **100~1,000,000원**이 아니면 결제 준비에서 거부한다. 테스트 환경 PG는 100원 미만을 막지 않았으므로(PoC) 서버 검증이 유일한 방어선이다 |
| 금액 검증 | 저장 금액과 결제창 복귀 `amount`, 토스 승인 응답 `totalAmount`를 비교하고, 결제 준비 때 저장한 주문 지문과 현재 주문을 비교한다 |
| 결제 시도 | 결제창을 열 때마다 시도 하나(`orderId` 고유). 모집·회원당 승인 처리 중이거나 유효한 결제는 하나다 |
| 주문 잠금 (D5) | 승인 처리 중이거나, 결제 완료 후 환불 완료 금액이 결제 금액보다 작으면 주문 수정·철회 불가 |
| 참여자 결제 취소 (D5) | 구매 시작 전(OPEN·CLOSED)에만, 남은 결제 잔액 **전체**만 환불한다(부분 금액 불가). PG 응답 또는 조회로 취소 완료가 확인된 뒤에만 잠금 해제. 이후 기존 상태별 주문 정책을 따른다 |
| 참여자 취소 결과 | 진행 중·결과 미확정(PENDING): 주문 잠금 유지, 구매 시작 일시 제한(409 `PAYMENT_REFUND_IN_PROGRESS`). 확정 실패(FAILED): 기존 결제가 유효하므로 주문 잠금 유지, 구매 대상 포함. 전액 환불 완료(DONE): 잠금 해제, 구매 대상 제외 |
| 참여자 취소 재시도 | 결과 미확정이면 A5를 다시 호출하거나 A10으로 상태를 확인한다. 두 경우 모두 새 환불을 만들지 않고 같은 환불 행의 고정 멱등키로 재요청한다. 확정 실패 뒤에는 A5로 새 환불(새 멱등키)을 요청할 수 있다. 같은 사유의 진행 중·완료 환불은 결제당 하나라 이중 환불이 생기지 않는다 |
| 결제 실패 | 결제창 닫기·거절은 SDK Promise reject(PC, `USER_CANCEL` 등) 또는 failUrl(`code`, `message`)로 온다. 서버 호출 없이 다시 결제하게 한다. 결제창만 연 시도(READY)는 30분 뒤 계산상 만료되며 어떤 행위도 막지 않는다 |

## 4. 구매 연계

| 규칙 | 내용 |
|---|---|
| 구매 시작 (D19) | 승인 처리 중(CONFIRMING)인 시도가 있으면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`, 참여자 직접 취소가 진행 중·미확정이면 409 `PAYMENT_REFUND_IN_PROGRESS`. 승인 선점·취소 요청과 구매 시작은 같은 모집글 행 잠금으로 직렬화한다. 결제창만 연 시도와 확정 실패는 막지 않는다. 구매 대상 비담당 참여자가 없으면 409 `NO_PAID_PARTICIPANTS` |
| 모집 취소 (D21) | 승인 처리 중인 시도가 있으면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`. 취소되면 유효 결제의 남은 금액을 전액 환불한다 |
| 구매 대상 (D4) | 담당자, 또는 참여자 직접 취소가 진행 중이거나 완료되지 않은 PAID 결제를 가진 참여자(취소 확정 실패는 포함). 확정 차액 환불로 전액 환불돼도 빠지지 않는다. 구매 시작 이후 바뀌지 않는다 |
| 미결제 주문 (D4) | 이력(주문)은 남기고 구매 시작 시 품목을 `actual_quantity = 0`, `shortage_reason = '결제 미완료'`로 기록한다. 구매 목록·구매 수량·구매 대상 인원 집계와 확정 조건 평가에서 제외하고 수정할 수 없다 |
| 요청 금액 (D6) | 요청 금액 ≤ 결제 금액. 요청 금액은 실제 수량 × 주문 스냅샷 가격으로 자동 계산되므로 결제 금액을 넘지 않고, 담당자가 고친 금액만 상한 검사를 받는다(구매 정책 6장, 2026.12.10). 추가 결제 없음. MIRI는 초과 비용을 기록·청구하지 않고 담당자 부담으로 확정하지도 않는다(서비스 밖 협의) |
| 차액 환불 (D7) | 구매 확정 트랜잭션에서 `결제 − 요청` 차액 환불을 예약한다. 승인 응답의 `isPartialCancelable`이 false이고 `0 < 요청 < 결제`이면 PG를 호출하지 않고 환불 실패로 기록해 정산을 보류한다 |
| 구매 시트 (D17) | 결제 필수 모집은 `participants`에 구매 대상만, `excludedParticipants`에 제외 이력. 집계와 `targetParticipantCount`는 구매 대상 기준. 참여자에 `paidAmount`, `partialCancelable` |

## 5. 환불

- 사유: 모집 취소(`RECRUITMENT_CANCELLED`, 남은 잔액 전체), 확정 차액(`PURCHASE_ADJUSTMENT`, 부분 금액), 참여자 결제 취소(`PARTICIPANT_CANCELLED`, 남은 잔액 전체). 같은 사유의 진행 중·완료 환불은 결제당 하나이며, 확정 실패한 사유만 새 요청으로 다시 할 수 있다.
- 환불은 같은 트랜잭션에서 예약하고 커밋한 뒤 PG를 호출한다. 호출 중에는 DB 트랜잭션·행 잠금을 유지하지 않는다.
- 각 환불 결과는 그 행만 반영하는 독립 트랜잭션으로 기록한다. 일부가 실패해도 성공한 환불은 보존된다.
- **완료 판정 (D20, PoC):** PG `status`만으로 판단하지 않는다(부분 취소 뒤 전액 취소해도 `PARTIAL_CANCELED`). 응답 또는 조회의 `cancels[]`에 새 `transactionKey`의 취소가 요청 금액·`cancelStatus = DONE`으로 있고 `balanceAmount`가 기대값과 같아야 완료다.
- `ALREADY_CANCELED_PAYMENT`, `NOT_CANCELABLE_AMOUNT`, `IDEMPOTENT_REQUEST_PROCESSING`, 응답 유실은 결제 조회로 실제 처리 결과를 확정한다.

## 6. 모의 정산

| 상태 | 의미 | 진입 |
|---|---|---|
| `WAITING` 정산 대기 | 수령 확인 또는 환불 완료를 기다림 | 구매 확정 시 요청 금액 > 0인 결제 참여자마다 생성 |
| `ON_HOLD` 정산 보류 | `NON_RECEIPT`(미수령 신고) 또는 `REFUND_INCOMPLETE`(환불 실패) | 참여자 신고, 환불 실패 |
| `RELEASED` 모의 정산 완료 | 실제 지급 없음 | 수령 확인 AND 필요한 환불(결제 금액 − 정산 금액)이 실제로 완료(완료 누계 = 필요 금액, 진행 중 환불 없음) |

- 수령 확인이 없으면 정산 대기를 유지한다(D8). 시간 경과로 바꾸지 않는다.
- 미수령 신고는 그 몫만 보류한다. 참여자가 나중에 수령 확인하면 해제된다. 분쟁 해결 기능은 없다(D9).
- 환불 실패 보류는 해제 경로가 없다(운영자 기능 제외).
- 정산 몫 금액 = 요청 금액. `결제 금액 = 정산 몫 + 차액 환불`이 확정 시점에 성립하며, 이미 예약된 환불이 `결제 − 정산`을 넘으면 정산을 만들 수 없다.
- 정산의 모집은 결제에서 도출한다(정산에 모집 컬럼 없음). 결제와 다른 모집에 연결될 수 없다.
- 책임 구분: DB는 행 단위 불변식(금액 범위, 상태별 컬럼, 결제당 정산 하나, 사유별 진행 중·완료 환불 하나)을 보장한다. 정산 완료 조건(환불 완료)과 정산 금액 정합성처럼 행을 넘는 조건은 도메인(`Settlement`)이 결제의 실제 환불 누계로 판단하고, 환불 실패 시 보류 호출과 정산 이후 새 환불 금지는 서비스(9-3·9-4)가 보장한다.

## 7. 외부 호출과 정합성

- 토스 호출은 항상 DB 트랜잭션 밖(D16): Read Timeout 60초, Connection Timeout 5초, 자동 재시도 없음.
- 승인·환불은 DB에 저장한 고정 멱등키(`Idempotency-Key`)로만 호출한다. 키를 바꿔 재시도하지 않는다.
- 외부 승인 성공과 로컬 저장 사이의 불일치는 생길 수 있다. 승인 전에 시도·멱등키를 저장하고(CONFIRMING), 조회와 같은 멱등키 재요청으로 복구한다. 미확정 동안 주문 잠금과 구매 시작 제한이 유지된다.
- 미확정 정리는 화면 진입 시 확인과 명시적 재동기화로만 한다(D18). 웹훅·스케줄러·폴링 없음(D14).
- 결과 확정의 근거는 PG의 답뿐이다. 서버 시각으로 승인 기한(10분) 경과를 추정해 실패를 확정하지 않는다. PG에 승인된 결제가 없으면(조회 결과 인증만 됨 또는 404) 저장된 멱등키로 다시 승인을 요청하고, PG의 확정 거절(예: `NOT_FOUND_PAYMENT_SESSION`)이나 조회 상태 `ABORTED`·`EXPIRED`일 때만 실패로 확정한다. 같은 키 요청이 처리 중이거나 PG 결과를 확인할 수 없으면 승인 처리 중을 유지한다. 시도 하나에는 멱등키가 하나뿐이라 승인 재요청과 재동기화가 겹쳐도 모순된 결과를 확정하지 않는다.
- 승인 응답(A2)은 반영 후 저장된 상태를 따른다: 결제 완료 200, 승인 처리 중 202, 실패 409(이 요청이 PG 거절을 받았으면 `PAYMENT_REJECTED`, 다른 경로가 먼저 실패로 확정했으면 `PAYMENT_FAILED`).
- 결제 공급자 일치: 결제 시도는 만들 때 저장한 공급자(`provider`)로만 처리한다. 현재 설정된 공급자와 다르면 PG를 호출하지 않고 503 `PAYMENT_PROVIDER_UNAVAILABLE`로 제한하며 시도 상태(READY·CONFIRMING·PAID·FAILED)를 바꾸지 않는다. A2와 A10에 적용하고(A10은 처리 대상 중 하나라도 다르면 아무것도 호출하지 않음), 9-3의 환불(A5, 확정 차액 환불, 모집 취소 환불, A10 환불 재동기화)도 같은 규칙을 따른다. 다중 공급자 동시 운영은 하지 않는다.
- 반영은 현재 상태 조건부(승인 CONFIRMING → PAID, 환불 PENDING → DONE). DB UNIQUE가 중복 결제·같은 사유 이중 환불·중복 정산의 최종 방어선이다.

## 8. API 계약

모든 경로는 `/api/recruitments/{id}` 아래이며 세션 인증, CSRF, 계정 일치 헤더(`X-Miri-Expected-Actor`)를 그대로 적용한다. 토스 오류 코드는 응답에 노출하지 않고 DB에만 저장한다. 상세 검증 순서와 응답 예시는 설계서 7장이다.

| # | 메서드·경로 | 주체 | 설명 | Task |
|---|---|---|---|---|
| A1 | `POST /payments` | 비담당 참여자 | 결제 준비. 201 `{orderId, amount, orderName, customerKey: "ANONYMOUS", provider, testMode}` | 9-2 |
| A2 | `POST /payments/{orderId}/confirm` | 시도 소유자 | 승인. 200 PAID, 202 결과 미확정 | 9-2 |
| A4 | `GET /payments/me` | 참여자 | 내 결제·환불·정산 상태. 참여하지 않았거나 철회했으면 시도 이력이 있어도 404 `PARTICIPATION_NOT_FOUND`(A10의 참여자 경로도 같다) | 9-2 |
| A5 | `POST /payments/me/cancel` | 참여자 | 구매 시작 전 결제 취소(남은 금액 전체). 응답은 A4(200)이며 처리 중 `REFUND_PENDING`, 확정 실패 `refundFailed: true`, 완료 `REFUNDED` | 9-3 |
| A6 | `GET /payments` | 담당자 | 참여자별 결제·환불·정산 현황과 합계. 구매 대상(`participants`)과 결제 미완료(`excludedParticipants`)를 나눈다. 비담당자 403, 결제 필수 아님 409 | 9-3 |
| A7 | `POST /participations/me/pickup-confirmation` | 본인 정산 몫이 있는 참여자 | 수령 확인. 최초 한 번 수령 시각 기록, 중복 409 `PICKUP_ALREADY_CONFIRMED`(변경 없음). 환불 실패 보류에서도 수령 사실은 기록하고 보류 유지. 응답 A4 | 9-4 |
| A8 | `POST /participations/me/pickup-issue` | 본인 정산 몫이 있는 참여자 | 미수령 신고 `{"reason"}` 1~100자, 줄바꿈 불가. 수령 확인 전 정산 대기에서만, 그 몫만 보류. 자동 환불 없음. 응답 A4 | 9-4 |
| A10 | `POST /payments/sync` | 담당자·참여자 | 미확정 승인(선점 후 30초 경과)·진행 중·미확정 환불 재동기화. 취소된 모집은 다시 생긴 환불 가능 잔액도 모집 취소 환불로 요청. 응답 `{paid, failed, confirming, refunded, refundFailed, refundPending}` | 9-2(승인)·9-3(환불) |

기존 API 변경(결제 필수 모집만): 주문 PUT·DELETE 잠금(409 `ORDER_LOCKED_BY_PAYMENT`), 구매 시작·모집 취소 제한, 구매 시트 응답(D17), 제외 참여자 품목 수정 409 `PARTICIPATION_NOT_PAID`, 일괄 반영에서 제외, 요청 금액 상한 409 `REQUESTED_AMOUNT_EXCEEDS_PAID`, 확정 시 환불·정산 생성, 모집 취소 시 전액 환불. 모집 생성·상세 응답의 `paymentRequired`는 모든 모집에 있다(9-1).

## 9. 오류 코드

| 상태 | code | 상황 |
|---|---|---|
| 400 | `INVALID_PICKUP_ISSUE_REASON` | 미수령 사유 규칙 위반 |
| 404 | `PAYMENT_NOT_FOUND` | 이 모집에 내 결제 시도가 없음 |
| 404 | `SETTLEMENT_NOT_FOUND` | 본인 정산 몫 없음 |
| 409 | `PAYMENT_NOT_REQUIRED` | 결제 필수가 아닌 모집 |
| 409 | `PAYMENT_NOT_OPEN` | OPEN·CLOSED가 아닌 모집의 결제 준비·승인 |
| 409 | `HOST_PAYMENT_NOT_ALLOWED` | 담당자의 결제 |
| 409 | `PAYMENT_IN_PROGRESS` | 승인 처리 중인 시도가 있음 |
| 409 | `PAYMENT_ALREADY_COMPLETED` | 유효한 결제가 있음 |
| 409 | `PAYMENT_AMOUNT_OUT_OF_RANGE` | 결제 금액이 100~1,000,000원 밖 |
| 409 | `PAYMENT_AMOUNT_MISMATCH` | 복귀 금액이 저장 금액과 다름 |
| 409 | `PAYMENT_EXPIRED` | 결제 준비 후 30분 경과 |
| 409 | `PAYMENT_ORDER_CHANGED` | 결제 준비 후 주문이 바뀜 |
| 409 | `PAYMENT_FAILED` | 실패로 끝난 시도의 승인 |
| 409 | `PAYMENT_REJECTED` | PG가 승인을 거절 |
| 409 | `PAYMENT_NOT_CANCELLABLE` | 구매 시작 후이거나 취소할 결제가 없음 |
| 409 | `PAYMENT_CONFIRMATION_IN_PROGRESS` | 승인 처리 중 시도가 있어 구매 시작·모집 취소 불가. `message`에 확인 중 인원 수를 넣는다("…참여자가 N명 있습니다…") |
| 409 | `PAYMENT_REFUND_IN_PROGRESS` | 참여자 직접 취소가 진행 중·미확정이라 구매 시작 불가 |
| 409 | `ORDER_LOCKED_BY_PAYMENT` | 결제·승인·취소 처리 중이라 주문 변경 불가 |
| 409 | `NO_PAID_PARTICIPANTS` | 구매 대상 비담당 참여자 없음 |
| 409 | `PARTICIPATION_NOT_PAID` | 결제 미완료로 제외된 참여자의 품목 수정 |
| 409 | `REQUESTED_AMOUNT_EXCEEDS_PAID` | 요청 금액이 결제 금액 초과 |
| 409 | `SETTLEMENT_NOT_ACTIONABLE` | 현재 상태에서 수령 확인·신고 불가 |
| 409 | `PICKUP_ALREADY_CONFIRMED` | 이미 수령을 확인함(상태·데이터 변경 없음) |
| 503 | `PAYMENT_GATEWAY_UNAVAILABLE` | PG 호출 자체 불가 |
| 503 | `PAYMENT_PROVIDER_UNAVAILABLE` | 결제 시도에 저장된 공급자와 현재 설정된 공급자가 다름(상태 변경 없음) |

## 10. 화면 표시

- 모든 결제 화면에 "테스트 결제 · 실제 돈이 나가지 않아요", 정산 화면에 "모의 정산 · 실제 지급 없음"을 표시한다.
- 결제 확인 중, 결제 취소 처리 중, 환불 처리 중, 환불 실패, 정산 대기·보류·완료를 참여자와 담당자가 볼 수 있게 한다.

## 11. 보안

- 시크릿 키는 환경변수(`MIRI_TOSS_SECRET_KEY`)로만 주입하고 `test_sk_` 접두가 아니면 기동하지 않는다(9-2). 키와 `Authorization` 헤더를 로그·응답에 남기지 않는다.
- PG에 회원 ID·이메일을 보내지 않는다(`customerKey: ANONYMOUS`, 랜덤 `orderId`). 카드 정보와 토스 `secret`은 저장하지 않는다.

## 12. 결정 결과

설계서 14.1절의 D1~D21을 따른다. 기존 정책 변경 목록은 설계서 14.2절이며, 이 문서와 함께 MVP·요구사항·권한표·구매·참여 정책에 반영했다.

## 13. 변경 이력

| 일자 | 변경 |
|---|---|
| 2026.12.08 | D1~D21과 PoC 결과를 정책으로 정리(Task 9-1) |
| 2026.12.08 | Task 9-2: A1·A2·A4·A10(승인) 구현, 결제 공급자 기본값 Fake, A10 응답을 건수로 확정, 주문 잠금과 승인 처리 중 구매 시작·모집 취소 제한 연결 |
| 2026.12.09 | Task 9-4: A7·A8, 중복 수령 확인 409 `PICKUP_ALREADY_CONFIRMED`, 환불 실패 보류에서의 수령 확인 허용 명시, A4 `receivedAt`·`issueReason`, A6 `receivedAt`·`receiptPendingCount`. 선행 수정: 결제 필수 모집은 담당자만 있어도 `NO_PAID_PARTICIPANTS` |
| 2026.12.08 | Task 9-3: 게이트웨이 취소, A5·A6·A10(환불), 구매 시작 미결제 제외·`NO_PAID_PARTICIPANTS`, 구매 시트 D17, 요청 금액 상한, 확정 차액 환불·정산 생성(부분 취소 불가 시 보류), 모집 취소 환불과 참여자 취소 실패 후 잔액 재환불, 구매 확정·모집 취소의 공급자 불일치 사전 503, A4에 `refundFailed`·`settlement` |
| 2026.12.08 | Task 9-2 독립 검증 반영: 승인 기한 경과만으로 실패를 확정하지 않고 같은 멱등키 재승인에 대한 PG의 답으로만 확정, A2 응답을 저장 상태 기준으로 통일, 결제 공급자 일치 규칙(503 `PAYMENT_PROVIDER_UNAVAILABLE`), 철회한 참여자의 A4·A10 404, 승인 처리 중 409 문구에 확인 중 인원 수 |
| 2026.12.08 | Task 9-1 독립 검증 반영: 참여자 직접 취소 잔액 전체·결과별 처리·재시도, 구매 시작의 취소 미확정 제한, 정산 완료 조건을 실제 환불 누계로 판단, 정산의 모집을 결제에서 도출, 책임 구분 |
