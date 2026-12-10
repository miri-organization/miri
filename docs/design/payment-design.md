# Task 9 — 토스페이먼츠 기반 사전 결제와 모의 정산 설계서

| 항목 | 내용 |
|---|---|
| 상태 | **정책 확정, 9-0 PoC CONDITIONAL PASS(2026.12.08), 구현 착수 승인** (2026.12.08). D1~D21 최종 결정은 14장, PoC 결과는 19장 |
| 목적 | 실제 금융 서비스 운영이 아니라 **최종 발표에서 테스트 결제와 모의 정산을 시연**하는 것. 실제 금융 서비스 수준의 예외 처리·운영 기능으로 범위를 넓히지 않는다 |
| 기준 코드 | `origin/main` `5a45abb`, `origin/feat/backend-receipt-analysis` `1f1b541`(Task 8-4a·8-4b, 미병합) |
| 범위 밖 | 실제 결제·송금, 라이브 키, 개발 DB 변경, push·PR·병합(별도 승인) |
| 관련 문서 | [MVP](../spec/MVP.md) §7·§10, [요구사항](../spec/REQUIREMENTS.md) PAY·BP-05·BP-07·BP-08·BP-17·BP-20, [구매 정책](../policies/purchase-policy.md), [참여·주문 정책](../policies/order-policy.md), [영수증 이미지 DB 설계](database/receipt-image-schema.md) |

표기: **[공식]** 토스페이먼츠 공식 문서·공식 샘플. **[확인]** 공개 엔드포인트·레지스트리로 직접 확인. **[PoC]** 팀 테스트 키로 9-0에서 확인. **[승인]** 2026.12.07 사용자 승인(최종 결정은 14.1절).

---

## 0. 요약

- **결제:** 참여자는 OPEN·CLOSED에서 구매 시작 전까지 서버가 계산한 예상 금액을 토스 테스트 결제창(카드)으로 결제한다. 결제하면 주문이 잠기고, 직접 취소해 환불 완료가 확인되면 잠금이 풀린다.
- **구매 시작:** 결제 승인이 처리 중이거나 결과가 미확정인 참여자가 있으면 구매 시작을 막는다. 결제창만 열었거나 포기한 참여자는 막지 않는다. 승인 선점과 구매 시작은 같은 모집글 행 잠금으로 직렬화된다.
- **미결제 주문:** 이력(주문, 0·`결제 미완료` 기록)은 남기고 구매 목록·구매 수량·구매 대상 인원 집계에서 뺀다.
- **금액:** 요청 금액은 결제 금액을 넘을 수 없고 추가 결제는 없다. 초과 비용을 담당자에게 강제로 지우지 않는다(서비스 밖 협의, 4.3).
- **정산:** 참여자 수령 확인 + 필요한 환불이 PG 응답·조회로 완료 확인됨 → 모의 정산 완료. 수령 확인이 없으면 정산 대기, 미수령 신고 시 보류.
- **정합성:** 외부 승인 성공과 로컬 저장 사이에 불일치가 생길 수 있다. 승인 전에 시도·멱등키를 먼저 저장하고, 토스 조회와 같은 멱등키 재요청으로 복구한다. 결과가 미확정인 동안 구매 시작이 막히므로 불일치가 구매 단계로 넘어가지 않는다.
- **확정:** D1~D21 모두 결정됐다(D19 반려). 결제 허용 금액은 100~1,000,000원(D15, 카드 최소 결제 금액 100원 [공식]).
- **추가 준수 사항:** 외부 호출 중 DB 트랜잭션·행 잠금 미유지, 일부 환불 실패 시 성공분 보존, 재동기화·재시도의 중복 방지, 실패·미확정 상태 표시, 테스트·모의 표기, 큐·스케줄러·신규 인프라 없음(9.6).
- **다음 단계:** Task 9 전용 worktree 준비(17장) → 9-0 PoC(18장) → 9-1 정책 문서 반영.
- **일정:** 백엔드 약 4일(PoC 포함), 프론트 약 2일. 12/8 PoC → 12/12 기능 종료.

---

## 1. 기존 서비스 구조 조사 결과

### 1.0 승인된 기본 정책

| # | 정책 | 반영 위치 |
|---|---|---|
| B1 | 모집별 `payment_required` 설정 유지 | 6.3 |
| B2 | 기존 모집·주문 흐름과 하위 호환 | `payment_required = false`면 기존 동작 그대로, 기본값 false |
| B3 | 구매 시작 전 사전 결제(OPEN·CLOSED, D2) | 4.1 |
| B4 | 결제 완료 후 주문 잠금, 취소 완료 확인 후 해제(D5) | 4.2, 6.2 E3 |
| B5 | 미결제 주문 구매 제외, 이력 유지(D4) | 9.5.5 |
| B6 | 담당자 본인 주문은 외부 결제·정산 대상 제외 | 9.5.4 |
| B7 | 서버 금액 계산·검증 | 4.3 |
| B8 | 요청 금액 ≤ 결제 금액, 추가 결제 없음, 초과 비용 강제 부담 없음(D6) | 4.3 |
| B9 | 참여자별 수령 확인 | 7.1 A7 |
| B10 | 수령 확인 + 환불 완료 확인 후 모의 정산(D20) | 5.3, 9.5.6 |
| B11 | 수령 확인 없으면 정산 대기(D8), 미수령 시 보류(D9) | 5.3, 9.5.8 |
| B12 | 실제 계좌 지급 제외 | 2.1 |

제외: 실제 지급대행, 실제 금전 거래, 자동 정산 스케줄러, 관리자 분쟁 처리, 별도의 복잡한 결제 관리 페이지, 불필요한 신규 인프라, 지속적인 자동 폴링(D18).

### 1.1 브랜치 상태

| 브랜치 | 상태 |
|---|---|
| `main` (`5a45abb`) | Task 1~7, Task 8-3(영수증 이미지, V8), 프론트 1차 MVP 연동(#12) |
| `feat/backend-receipt-analysis` | Task 8-4a·8-4b. 마이그레이션 없음 |
| Task 8-5·8-6 (예정) | V9 이후 마이그레이션, `PurchaseService.confirm`·`RecruitmentService.cancel` 연계 예정 |
| 현재 작업 트리 | `feat/backend-purchase`(main보다 뒤처짐). 조사는 main 스냅샷 기준 |

### 1.2 기능별 현재 구현

| 기능 | 구현 위치 | 핵심 규칙 |
|---|---|---|
| 모집 상태 | `Recruitment.java`, `RecruitmentService` | `OPEN → CLOSED → PURCHASING → PURCHASE_CONFIRMED → COMPLETED`, 취소 `OPEN/CLOSED/PURCHASING → CANCELLED`, 시간 마감은 `statusAt(now)` |
| 주문 | `ParticipationService.replaceMyOrder`(PUT), `withdraw`(DELETE) | 전체 교체(P1), 마감 후 변경 불가(BP-05), 철회 시 행 삭제(P3) |
| 정원 | `Recruitment.changeOrderedQuantity` | 메뉴 수량 합 ≤ `max_quantity`(1~30) |
| 주문 금액 | `order_item.unit_price` 스냅샷, `expectedAmount` | 서버 계산(ORD-18) |
| 구매 시작 | `PurchaseService.start` | CLOSED, 담당자 외 참여자 ≥ 1(BP-08) |
| 실제 수량·요청 금액 | `recordItems`, `applyAll`, `saveAmounts` | G2~G9, 자동 0원(G3), 재확인(G4), 담당자 NULL(PAY-10) |
| 확정·픽업 | `confirm`, `complete` | 조건 5개(G11), 픽업은 모집 단위 |
| 담당자 구매 화면 | `PurchasePage.tsx` | 카운터 주문 목록을 시트의 **전체 참여자**로 계산(264행), 안내 문구는 `totalQuantity` |
| 인증·계정 일치 | `SecurityConfig`, `ActorBinding` | 세션 + CSRF, `/api/recruitments/**`에 `X-Miri-Expected-Actor` |
| 동시성 | `findByIdForUpdate` | 모든 쓰기의 첫 작업이 모집글 행 비관적 잠금 |
| 외부 작업 선례 | `ReceiptImageService`, `ReceiptImageTransactions` | 외부 작업은 DB 트랜잭션 밖, 결과는 별도 트랜잭션 |
| 마이그레이션 | V1~V8, `ddl-auto: validate` | CHECK·생성 컬럼·UNIQUE로 불변식 방어 |

### 1.3 결제 도입으로 바뀌는 기존 정책 (요약, 상세는 14.2)

| 문서 | 현재 | 변경 |
|---|---|---|
| MVP §7·§10, PAY-06, BP-17 | 결제·환불·입금 관리 외부 | 결제 필수 모집에 한해 테스트 결제·환불 상태 관리, 모의 정산. 실제 송금·지급·분쟁 조정은 계속 제외 |
| BP-20 | 참여자별 수령 미관리 | 정산 몫별 수령 확인. 모집 단위 픽업 완료 유지 |
| BP-08 | 담당자 외 참여자 ≥ 1 | 결제 필수 모집은 "구매 대상 비담당 참여자 ≥ 1" + "승인 처리 중·미확정 결제 없음" |
| BP-05, P1 | 마감 전 수정·철회 자유 | 유효 결제·취소 처리 중이면 잠금. 그 밖은 기존 상태별 정책 그대로 |
| G2·G9 | 직접 입력, 0~1,000,000 | 결제 금액 이하 추가 |
| 구매 정책 7장 | 구매 시트 | 결제 필수 모집의 집계 대상 변경(D17 확정 후) |
| README | 결제·정산 미구현 | 문구 갱신 |

변경하지 않는 것: 모집 상태와 전이, 확정 조건(G11), 실제 수량·사유, 자동 0원, 재확인, 담당자 금액 NULL, 모집 단위 픽업 완료 API.

---

## 2. 토스페이먼츠 기술적 연동 가능성

### 2.1 결론

결제창·승인·조회·전액/부분 취소는 테스트 키로 연동 가능하다. 지급대행은 승인 범위에서 제외됐고(계약·암호화·법인 셀러 조건) 정산은 자체 시뮬레이션이다.

### 2.2 확인한 계약

| 항목 | 내용 | 근거 |
|---|---|---|
| 흐름 | SDK 요청 → 인증 → `successUrl?paymentKey&orderId&amount` → 서버 승인 | [공식] 결제 흐름 |
| 승인 기한 | 인증 후 10분, 지나면 `NOT_FOUND_PAYMENT_SESSION`(Payment 객체 설명은 30분 후 `EXPIRED`, 10분 기준 설계) | [공식] |
| 금액 검증 | 요청 전 금액 저장, 리다이렉트 `amount`와 비교 | [공식] 위젯 가이드. 공식 샘플은 TODO로 남김 |
| 승인 | `POST https://api.tosspayments.com/v1/payments/confirm`, `paymentKey`·`orderId`(6~64자 `A-Za-z0-9-_=`)·`amount` | [공식] 레퍼런스·샘플 |
| 조회 | `GET /v1/payments/{paymentKey}`, `GET /v1/payments/orders/{orderId}`(API 개별 키 `sk`) | [공식] |
| 취소 | `POST /v1/payments/{paymentKey}/cancel`, `cancelReason` 필수, `cancelAmount` 생략 시 전액. 성공 시 Payment 객체의 `cancels[]`에 취소 객체(`transactionKey`, `cancelAmount`, `cancelStatus`; `DONE`이면 성공) | [공식] |
| 부분 취소 가능 여부 | Payment 객체 `isPartialCancelable`: false면 전액 취소만 가능. 과세 제외 금액이 있는 카드 결제, 입금 전 가상계좌는 부분 취소 불가 | [공식] 레퍼런스. 카드 종류(체크카드 등)로 일괄 판단하지 않고 이 값을 기준으로 한다 |
| 잔액 | `balanceAmount`: 취소 후 남은 취소 가능 금액 | [공식] |
| 인증 | `Basic base64("{secretKey}:")` | [공식] |
| 멱등키 | `Idempotency-Key`, 모든 POST, ≤300자, 15일. 같은 키 재요청은 실제 처리 없이 첫 응답과 같은 응답. 네트워크 이슈·타임아웃으로 응답을 못 받았을 때 같은 요청을 안전하게 재전송. 처리 중이면 409 `IDEMPOTENT_REQUEST_PROCESSING`. 오류 후 키를 바꿔 재시도하지 말 것 | [공식] 인증 문서 |
| 타임아웃 | 결제 처리 관련 API Read Timeout 60초. Connection Timeout 값은 제시하지 않음. 민감한 API는 멱등키로 같은 요청 재전송 | [공식] 타임아웃 용어집 |
| 테스트 환경 | 실제 출금 없음, API별 분당 100건, `TossPayments-Test-Code`로 오류 재현 | [공식] |
| 키 | 결제창(API 개별) `test_ck`/`test_sk`, 위젯 `test_gck`/`test_gsk`(결제 UI 등록 필요) | [공식] |

### 2.3 미확인 항목 확인 결과

| # | 항목 | 결과 |
|---|---|---|
| U1 | API 호스트 | **확인** `https://api.tosspayments.com` (공식 샘플, 키 없는 조회 호출 시 HTTP 403) |
| U2 | SDK | **확인** `https://js.tosspayments.com/v2/standard`(200), npm `@tosspayments/tosspayments-sdk` 2.10.0 |
| U3 | localhost 복귀 URL | **PoC 확인** `http://localhost:5173/success.html` 복귀. successUrl에 넣은 쿼리 파라미터가 유지되고 `orderId`·`paymentKey`·`amount`가 추가됨. 결제창에서는 `paymentType` 없음 |
| U4 | 실패 전달 | 문서·샘플: failUrl에 `code`, `message`(`orderId` 보장 안 됨). **PoC: PC에서 결제창을 닫으면 failUrl로 이동하지 않고 SDK `requestPayment`가 `USER_CANCEL`로 reject**(3회 동일). 프론트는 두 경로를 모두 처리 |
| U5 | 팀 계정 위젯 키 | 확인 안 함. D11에서 결제창을 택해 불필요 |
| U6 | 테스트 부분 취소 동작 | **PoC 확인** 1,000원 → 50원 → 잔액 전액 취소 모두 `cancelStatus = DONE`, `balanceAmount` 10,000 → 9,000 → 8,950 → 0. **잔액 0이 돼도 `status`는 `PARTIAL_CANCELED` 유지**. 잔액 0 재취소는 403 `NOT_CANCELABLE_AMOUNT` |
| U7 | 타임아웃 | **확인** Read 60초 [공식 타임아웃 용어집] |
| U8 | `isPartialCancelable` | **PoC 확인** 결제창의 간편결제 결제 3건 모두 true. 카드번호 직접 입력 결제는 미확인 |
| U9 | 카드 최소 결제 금액과 부분 취소 최소 금액 | 문서: 카드 최소 100원, 미달 시 승인 API `BELOW_MINIMUM_AMOUNT`. **PoC: 테스트 환경 간편결제에서 99원이 결제창·승인 모두 통과(`DONE`)**. 따라서 서버 검증(100~1,000,000원)이 유일한 방어선. 50원 부분 취소는 성공 |

멱등성(PoC): 같은 키 승인·취소 재요청은 같은 응답을 0.1초 안에 돌려주고 이중 처리하지 않았다. 다른 키로 승인 재요청은 400 `ALREADY_PROCESSED_PAYMENT`. 오류 재현 헤더는 승인(`REJECT_CARD_PAYMENT`)·취소(`NOT_ALLOWED_PARTIAL_REFUND`) 모두 동작했다.

### 2.4 9-0 최소 PoC

| 항목 | 내용 |
|---|---|
| 목적 | U3·U5·U6·U8 확인, 시연 경로 확정 |
| 산출물 | 결과 기록(문서)만. PoC 코드는 저장소에 남기지 않는다 |
| 방법 | 로컬 정적 HTML 1개(결제창 `payment({customerKey: ANONYMOUS})`, `method: "CARD"`) + `curl`로 승인·조회·전액 취소·부분 취소·`TossPayments-Test-Code` |
| 키 | 팀원이 발급한 **테스트 키**를 본인 셸 환경 변수로. 라이브 키 금지, 키 값을 저장소·문서에 기록 금지 |
| 소요 | 반나절 |
| 실패 시 | localhost 불가 → Vite HTTPS 또는 터널 주소. 테스트 환경 자체 불가 → Fake(D12) |

---

## 3. 실제 연동과 시뮬레이션의 구분

| 기능 | 구분 | UI 표기 |
|---|---|---|
| 결제창, 카드 인증, 승인, 조회 | **실제 테스트 API** | "테스트 결제 · 실제 돈이 나가지 않아요" |
| 전액·부분 취소 | **실제 테스트 API** | "테스트 환불" |
| 정산 대기·보류·완료 | **시뮬레이션**(DB 상태) | "모의 정산 · 실제 지급 없음" |
| 수령 확인·미수령 신고 | 자체 기능(실제 이행 미검증) | — |
| Fake 공급자 | 시뮬레이션(D12) | "모의 결제(오프라인)" |
| 지급대행, 웹훅, 스케줄러, 자동 폴링 | 미구현 | — |

---

## 4. 결제 및 정산 정책

### 4.1 결제 시점 [승인 D2]

OPEN·CLOSED(시간 마감 포함)에서 구매 시작 전까지 결제한다. 주문 등록 시 강제 결제(BP-03·P1 충돌)와 마감 후에만 결제하는 안은 채택하지 않았다.

### 4.2 결제 대상과 주문 잠금 [승인 B1·B2·B4·B6, D3·D5]

- 결제 필수 여부는 모집 생성 시 서버 설정 `miri.payment.enabled`로 `payment_required`에 고정한다. 기본 false.
- 담당자 본인 주문은 결제·정산 대상이 아니다(9.5.4).
- **잠금:** 승인 처리 중(CONFIRMING)이거나, 결제 완료(PAID) 후 환불 완료 금액이 결제 금액보다 작으면 PUT·DELETE는 409 `ORDER_LOCKED_BY_PAYMENT`.
- **참여자 직접 취소:** 구매 시작 전(OPEN·CLOSED)에만. 전액 환불을 요청하고, **PG 응답 또는 조회로 취소 완료가 확인된 뒤에만** 잠금이 풀린다. 처리 중이면 "결제 취소 처리 중"으로 잠금 유지.
- 잠금이 풀린 뒤에는 기존 상태별 주문 정책을 그대로 따른다. CLOSED에서 취소했다면 주문은 여전히 바꿀 수 없고, 구매 시작 시 미결제로 제외된다.

### 4.3 결제 금액 [승인 B7·B8, D6]

| 상황 | 처리 |
|---|---|
| 기준 금액 | 결제 준비 시 서버가 `Σ unit_price × quantity`(기존 `expectedAmount`와 같은 식)로 계산·저장 |
| 실제 금액이 낮음 | 담당자가 요청 금액 입력(G2 유지). 확정 시 차액 자동 부분 환불(D7, 4.4) |
| 전량 미구매 | 자동 0원(G3) → 확정 시 전액 환불 |
| 실제 금액이 높음 | 요청 금액 ≤ 결제 금액(409 `REQUESTED_AMOUNT_EXCEEDS_PAID`), 추가 결제 없음. **MIRI는 초과분을 기록·청구하지 않으며 담당자 부담으로 확정하지도 않는다.** 담당자는 구매 전 가격을 확인해 해당 품목을 미구매로 기록하거나 참여자와 서비스 밖에서 협의한다(기존 BP-17의 외부 거래 원칙). 구매 시트에 이 안내를 표시한다 |
| 모집 취소 | 전액 환불(9.5.7) |
| 참여자 취소 | 구매 시작 전 전액 환불(4.2) |
| 범위 | 100~1,000,000원(D15). 하한은 토스 카드 최소 결제 금액, 상한은 G9와 같다. 벗어나면 결제 준비(A1)에서 409 `PAYMENT_AMOUNT_OUT_OF_RANGE` |

서버는 저장 금액과 (1) 리다이렉트 `amount`, (2) 토스 응답 `totalAmount`를 비교하고, (3) 저장한 주문 지문과 현재 주문을 비교한다.

### 4.4 차액 부분 환불 [승인 D7]

- 요청 금액은 확정 때 고정되므로(PAY-05) 차액은 확정 시점에 한 번 계산한다. 기존 상태 전이·확정 조건은 바뀌지 않는다.
- 부분 취소 가능 여부는 승인 응답의 `isPartialCancelable`을 저장해 판단한다. 카드 종류로 판단하지 않는다.
- `isPartialCancelable = false`이고 `0 < 요청 금액 < 결제 금액`인 참여자는 PG를 호출하지 않고 환불 행을 FAILED(`last_error_code = NOT_PARTIAL_CANCELABLE`)로 기록하며, 그 몫을 정산 보류(`REFUND_INCOMPLETE`)로 둔다. 담당자 금액 입력 화면에 해당 참여자를 미리 "부분 환불 불가"로 표시한다.
- 토스가 차액 취소를 거부하면(예: 100원 미만 부분 취소가 거부되는 경우, U9) 같은 FAILED·보류 경로를 탄다. 환불 없이 정산을 완료하지 않는다(D20).

### 4.5 보호 요약

| 대상 | 위험 | 대책 |
|---|---|---|
| 담당자 | 미결제·노쇼 | 결제자만 구매 대상(B5) |
| 담당자 | 결제 후 변심 | 구매 시작 후 참여자 취소 불가 |
| 담당자 | 수령 확인 미응답 | 정산 대기 유지(D8). 한계(15장) |
| 참여자 | 담당자 미구매 | 미구매 기록 → 자동 0원 → 전액 환불, 또는 PURCHASING 취소 → 전액 환불 |
| 참여자 | 담당자 연락 두절 | MVP 제외(D10). 담당자가 구매하지 않으면 기존 PURCHASING 취소·자동 0원 경로로만 환불 |
| 참여자 | 주문과 실제 구매 차이 | 실제 수량·사유 공개, 요청 금액 상한, 차액 환불(D7) |
| 참여자 | 허위 픽업 완료 | 정산은 참여자 수령 확인으로만 완료, 미수령 신고 시 보류 |

---

## 5. 상태 전이도

모집 상태는 바꾸지 않는다.

### 5.1 결제 시도 (`payment.status`)

```mermaid
stateDiagram-v2
    [*] --> READY: 결제 준비(orderId·금액·주문 지문·멱등키 저장)
    READY --> CONFIRMING: 승인 선점(모집 잠금 안, OPEN·CLOSED일 때만)
    CONFIRMING --> PAID: 토스 DONE, 금액 일치
    CONFIRMING --> FAILED: 확정 오류 / 조회 결과 미승인·만료
    CONFIRMING --> CONFIRMING: 타임아웃·5xx(결과 미확정, 재동기화 대상)
    PAID --> PAID: 환불 예약·완료(금액 컬럼 증가)
```

- READY는 구매 시작을 막지 않는다. 30분이 지나면 조회 시 만료로 계산한다(저장하지 않음).
- 구매 시작 뒤 READY의 승인 요청은 상태 검사(OPEN·CLOSED)에서 거부되고 토스를 호출하지 않는다. 인증만 된 결제는 출금 없이 만료된다.

### 5.2 환불 (`payment_cancel.status`)

```mermaid
stateDiagram-v2
    [*] --> PENDING: 모집 취소·확정 차액·참여자 취소(같은 트랜잭션에서 예약)
    PENDING --> DONE: 취소 응답 또는 조회에서 완료 확인
    PENDING --> PENDING: 타임아웃·5xx·PROVIDER_ERROR(재동기화 때 같은 멱등키로 재요청)
    PENDING --> FAILED: 확정 오류
    [*] --> FAILED: 부분 취소 불가(isPartialCancelable=false, PG 미호출, D7)
```

**완료 확인 기준(D20, PoC 반영):** PG `status`(`CANCELED`/`PARTIAL_CANCELED`)만으로 판단하지 않는다. 부분 취소 뒤 전액 취소해도 `status`는 `PARTIAL_CANCELED`로 남기 때문이다(PoC). (1) 취소 응답의 `cancels[]`에 DB에 아직 없는 `transactionKey`를 가진 취소 객체가 있고 그 `cancelAmount`가 이 요청 금액과 같으며 `cancelStatus = DONE`이고, `balanceAmount = 결제 금액 − (DONE 환불 합계 + 이 금액)`이면 DONE이다. (2) 응답을 받지 못했거나 `ALREADY_CANCELED_PAYMENT`·`NOT_CANCELABLE_AMOUNT`·`IDEMPOTENT_REQUEST_PROCESSING`을 받으면 결제 조회(`GET /v1/payments/{paymentKey}`)로 같은 조건을 확인한다. 조회의 `cancels[]` 합계와 `balanceAmount`가 DB 기록과 이 요청을 합친 값과 맞으면 DONE, 이 요청 전 상태 그대로면 PENDING 유지한다. 그 밖의 불일치는 결과 미확정으로 보고 PENDING을 유지하며 `last_error_code = BALANCE_MISMATCH`만 기록한다. **결과 미확정 상태에서는 PG 잔액 불일치만을 근거로 FAILED로 바꾸거나 새 멱등키를 발급하지 않는다**(같은 행의 고정 멱등키로만 재요청). 정산은 필요한 환불이 완료되지 않으므로 계속 대기하며, 확정 오류 응답을 받은 경우에만 FAILED로 둔다(Task 9-1 재검증).

### 5.3 정산 몫 (`settlement.status`)

```mermaid
stateDiagram-v2
    [*] --> WAITING: 구매 확정(요청 금액 > 0)
    WAITING --> RELEASED: 수령 확인 AND 필요한 환불(결제 − 정산) 완료 누계 일치, 진행 중 환불 없음
    WAITING --> ON_HOLD: 미수령 신고(NON_RECEIPT) / 환불 FAILED(REFUND_INCOMPLETE)
    ON_HOLD --> RELEASED: (NON_RECEIPT) 수령 확인, 환불 모두 DONE
    ON_HOLD --> WAITING: (NON_RECEIPT) 수령 확인, 환불 아직 PENDING
```

- 수령 확인이 없으면 WAITING을 유지한다(D8). 시간 경과로 바뀌지 않는다.
- `REFUND_INCOMPLETE` 보류는 해제 경로가 없다(관리자 처리 제외, 15장).

### 5.4 참여자 화면 표시(계산값)

| 표시 | 조건 |
|---|---|
| 결제 필요 | 결제 필수, 비담당 참여, 유효 결제 없음, OPEN·CLOSED |
| 결제 확인 중 | CONFIRMING |
| 결제 완료 | PAID, 환불 예약 없음 |
| 결제 취소 처리 중 / 환불 처리 중 | PENDING 환불 존재 |
| 부분 환불 완료 / 환불 완료 | 금액 비교 |
| 결제 미완료로 구매 제외 | 구매 시작 후 구매 대상 아님 |
| 정산 대기 / 정산 보류 / 모의 정산 완료 | settlement |

---

## 6. ERD 및 DB 변경안

### 6.1 ERD

```mermaid
erDiagram
    recruitment ||--o{ participation : has
    recruitment ||--o{ payment : "결제 대상"
    member ||--o{ payment : "결제자"
    payment ||--o{ payment_cancel : "환불 거래"
    payment ||--o| settlement : "정산 몫(모집은 결제에서 도출)"

    recruitment {
        BIGINT id PK
        BOOLEAN payment_required "신규"
    }
    payment {
        BIGINT id PK
        BIGINT recruitment_id FK
        BIGINT member_id FK
        VARCHAR order_id UK
        INT amount
        BINARY order_fingerprint
        VARCHAR status
        VARCHAR payment_key UK
        BINARY confirm_idempotency_key UK
        BOOLEAN partial_cancelable
        INT refund_reserved_amount
        INT refunded_amount
        BIGINT active_member_id "생성 컬럼"
    }
    payment_cancel {
        BIGINT id PK
        BIGINT payment_id FK
        VARCHAR reason_type
        INT amount
        BINARY idempotency_key UK
        VARCHAR status
        VARCHAR transaction_key UK
    }
    settlement {
        BIGINT id PK
        BIGINT payment_id "FK, UK"
        INT amount
        VARCHAR status
        VARCHAR hold_reason
    }
```

### 6.2 설계 결정

| # | 결정 | 이유 |
|---|---|---|
| E1 | `payment`는 `(recruitment_id, member_id)`로 연결, participation FK 없음 | 철회 시 참여 행 삭제(P3)와 FK `RESTRICT` 충돌 방지 |
| E2 | 시도마다 행, `order_id` UNIQUE | 토스 `orderId` 중복 불가 |
| E3 | 생성 컬럼 `active_member_id` = CONFIRMING 또는 (PAID이고 `refunded_amount < amount`), UNIQUE `(recruitment_id, active_member_id)` | 모집·회원당 유효 결제 하나를 DB가 보장. **환불 완료 금액** 기준이라 취소가 완료 확인된 뒤에만 슬롯·주문 잠금이 풀린다(D5) |
| E4 | 환불 상태는 `refund_reserved_amount`(PENDING+DONE)·`refunded_amount`(DONE) | 상태 수 최소화, 초과 환불 CHECK |
| E5 | `payment_cancel` 생성 컬럼 `active_reason_type`(PENDING·DONE일 때만 사유) + UNIQUE `(payment_id, active_reason_type)` | 같은 사유의 진행 중·완료 환불은 하나라 이중 환불이 없고, 확정 실패한 참여자 취소는 새 행으로 다시 요청할 수 있다. 미확정은 같은 행의 고정 멱등키로 재요청 |
| E6 | `partial_cancelable`은 승인 응답의 `isPartialCancelable` | 부분 취소 가능 여부를 카드 종류가 아니라 PG 값으로 판단 |
| E7 | `settlement` 상태 3개(대기·보류·완료), 모집 컬럼 없이 결제에서 모집 도출 | 승인 범위와 일치. 복합 FK(`(payment_id, recruitment_id)` → `payment(id, recruitment_id)`)는 중복 컬럼과 `payment`의 추가 UNIQUE가 필요해, 중복을 없애는 도출 방식을 택했다(Task 9-1 독립 검증 결함 1). 담당자 합계는 계산값, 계좌·지급 테이블 없음 |
| E8 | `participation`, `order_item` 구조 변경 없음 | 기존 정책·Task 8 영향 최소화. 구매 대상 판정은 9.5.5 |
| E9 | 카드 정보·토스 `secret`·영수증 URL 미저장, `provider`로 Fake 구분 | 개인정보 최소화, 시연 자료 구분 |
| E10 | 재시도 예약 컬럼 없음 | 스케줄러·자동 폴링 없음(D18). 재동기화 요청 때만 처리 |

### 6.3 마이그레이션 (`V9__create_payment.sql`, 번호는 병합 직전 6.4에 따라 확정)

```sql
-- Task 9-1. 결제 필수 모집의 테스트 결제·환불·모의 정산(결제 정책, 설계서 6장).
-- 버전 번호는 main 병합 직전에 최신 main의 최대 번호 + 1로 확정한다(설계서 6.4). 병합된 마이그레이션은 수정하지 않는다.

-- 결제 필수 여부는 생성 시점 설정으로 고정한다. 기존 행은 FALSE이며 기존 동작을 그대로 따른다(D3).
ALTER TABLE recruitment
  ADD COLUMN payment_required BOOLEAN NOT NULL DEFAULT FALSE AFTER max_quantity;

-- 결제 시도. 결제창을 열 때마다 한 행이다. 참여 행은 철회 시 지워지므로(P3) participation이 아니라
-- (recruitment_id, member_id)로 연결한다. active_member_id는 승인 처리 중이거나 환불 완료 전의 결제에만 값이 있어
-- 모집·회원당 유효 결제 하나를 보장한다. 환불 "완료" 금액 기준이라 취소 완료가 확인된 뒤에만 풀린다(D5).
CREATE TABLE payment (
  id                       BIGINT       NOT NULL AUTO_INCREMENT,
  recruitment_id           BIGINT       NOT NULL,
  member_id                BIGINT       NOT NULL,
  order_id                 VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  provider                 VARCHAR(8)   CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  amount                   INT          NOT NULL,
  order_fingerprint        BINARY(32)   NOT NULL,
  status                   VARCHAR(12)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  payment_key              VARCHAR(200) CHARACTER SET ascii COLLATE ascii_bin NULL,
  confirm_idempotency_key  BINARY(16)   NOT NULL,
  method                   VARCHAR(20)  NULL,
  partial_cancelable       BOOLEAN      NULL,
  failure_code             VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  refund_reserved_amount   INT          NOT NULL DEFAULT 0,
  refunded_amount          INT          NOT NULL DEFAULT 0,
  active_member_id         BIGINT GENERATED ALWAYS AS (
    CASE WHEN status = 'CONFIRMING'
           OR (status = 'PAID' AND refunded_amount < amount)
         THEN member_id ELSE NULL END) STORED,
  confirm_started_at       DATETIME(6)  NULL,
  approved_at              DATETIME(6)  NULL,
  failed_at                DATETIME(6)  NULL,
  created_at               DATETIME(6)  NOT NULL,
  updated_at               DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_payment_order_id (order_id),
  UNIQUE KEY uk_payment_payment_key (payment_key),
  UNIQUE KEY uk_payment_confirm_idempotency (confirm_idempotency_key),
  UNIQUE KEY uk_payment_active (recruitment_id, active_member_id),
  KEY idx_payment_recruitment_status (recruitment_id, status),
  KEY idx_payment_member (member_id),
  CONSTRAINT fk_payment_recruitment FOREIGN KEY (recruitment_id)
    REFERENCES recruitment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_payment_member FOREIGN KEY (member_id)
    REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_payment_provider CHECK (provider IN ('TOSS', 'FAKE')),
  CONSTRAINT ck_payment_status CHECK (status IN ('READY', 'CONFIRMING', 'PAID', 'FAILED')),
  -- 카드 최소 결제 금액 100원(토스페이먼츠), 상한은 요청 금액과 같다(D15, G9).
  CONSTRAINT ck_payment_amount CHECK (amount BETWEEN 100 AND 1000000),
  CONSTRAINT ck_payment_refund CHECK (refunded_amount >= 0
    AND refunded_amount <= refund_reserved_amount AND refund_reserved_amount <= amount),
  CONSTRAINT ck_payment_refund_paid CHECK (refund_reserved_amount = 0 OR status = 'PAID'),
  CONSTRAINT ck_payment_state CHECK (
       (status = 'READY'      AND payment_key IS NULL AND confirm_started_at IS NULL
                              AND approved_at IS NULL AND failed_at IS NULL)
    OR (status = 'CONFIRMING' AND payment_key IS NOT NULL AND confirm_started_at IS NOT NULL
                              AND approved_at IS NULL AND failed_at IS NULL)
    OR (status = 'PAID'       AND payment_key IS NOT NULL AND approved_at IS NOT NULL
                              AND partial_cancelable IS NOT NULL AND failed_at IS NULL)
    OR (status = 'FAILED'     AND approved_at IS NULL AND failed_at IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 환불 거래. 토스 취소 요청 하나와 대응하며 행마다 고정 멱등키를 쓴다.
-- PENDING과 DONE 금액은 payment.refund_reserved_amount에, DONE 금액은 payment.refunded_amount에 합산한다.
-- 같은 사유의 진행 중·완료 환불은 결제당 하나다(active_reason_type). 확정 실패(FAILED)한 사유는 새 행으로 다시 요청할 수 있다.
-- 결과 미확정(PENDING)은 새 행을 만들지 않고 같은 행의 멱등키로 재요청하므로 이중 환불이 생기지 않는다.
CREATE TABLE payment_cancel (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  payment_id        BIGINT       NOT NULL,
  reason_type       VARCHAR(24)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  amount            INT          NOT NULL,
  idempotency_key   BINARY(16)   NOT NULL,
  status            VARCHAR(8)   CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  attempts          INT UNSIGNED NOT NULL DEFAULT 0,
  last_error_code   VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  transaction_key   VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  canceled_at       DATETIME(6)  NULL,
  active_reason_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS (
    CASE WHEN status IN ('PENDING', 'DONE') THEN reason_type ELSE NULL END) STORED,
  created_at        DATETIME(6)  NOT NULL,
  updated_at        DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_payment_cancel_reason (payment_id, active_reason_type),
  UNIQUE KEY uk_payment_cancel_idempotency (idempotency_key),
  UNIQUE KEY uk_payment_cancel_transaction (transaction_key),
  KEY idx_payment_cancel_status (status),
  CONSTRAINT fk_payment_cancel_payment FOREIGN KEY (payment_id)
    REFERENCES payment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_payment_cancel_reason CHECK (reason_type IN
    ('RECRUITMENT_CANCELLED', 'PURCHASE_ADJUSTMENT', 'PARTICIPANT_CANCELLED')),
  -- 차액 환불은 100원 미만일 수 있다(PoC: 50원 부분 취소 성공).
  CONSTRAINT ck_payment_cancel_amount CHECK (amount BETWEEN 1 AND 1000000),
  CONSTRAINT ck_payment_cancel_status CHECK (status IN ('PENDING', 'DONE', 'FAILED')),
  CONSTRAINT ck_payment_cancel_state CHECK (
       (status = 'PENDING' AND transaction_key IS NULL AND canceled_at IS NULL)
    OR (status = 'DONE'    AND transaction_key IS NOT NULL AND canceled_at IS NOT NULL)
    OR (status = 'FAILED'  AND canceled_at IS NULL AND last_error_code IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 모의 정산 몫. 구매 확정 시 요청 금액이 있는 결제 참여자마다 하나다. 실제 지급은 하지 않는다.
-- 모집은 결제에서 도출한다(payment.recruitment_id). 모집 컬럼을 따로 두지 않아 결제와 다른 모집에 연결될 수 없다.
-- 수령 확인과 필요한 환불(결제 금액 − 정산 금액)의 완료가 모두 있어야 RELEASED가 된다(D20).
-- 환불 완료 여부처럼 행을 넘는 조건은 CHECK로 표현할 수 없어 도메인(Settlement)과 서비스가 보장한다.
CREATE TABLE settlement (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  payment_id       BIGINT       NOT NULL,
  amount           INT          NOT NULL,
  status           VARCHAR(10)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  hold_reason      VARCHAR(20)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  issue_reason     VARCHAR(100) NULL,
  received_at      DATETIME(6)  NULL,
  held_at          DATETIME(6)  NULL,
  released_at      DATETIME(6)  NULL,
  created_at       DATETIME(6)  NOT NULL,
  updated_at       DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_settlement_payment (payment_id),
  CONSTRAINT fk_settlement_payment FOREIGN KEY (payment_id)
    REFERENCES payment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_settlement_status CHECK (status IN ('WAITING', 'ON_HOLD', 'RELEASED')),
  CONSTRAINT ck_settlement_hold_reason CHECK (hold_reason IS NULL
    OR hold_reason IN ('NON_RECEIPT', 'REFUND_INCOMPLETE')),
  -- 정산 몫은 요청 금액과 같으므로 100원 미만일 수 있다.
  CONSTRAINT ck_settlement_amount CHECK (amount BETWEEN 1 AND 1000000),
  -- CHECK는 UNKNOWN(NULL 비교)이면 통과하므로 hold_reason의 NULL 여부를 먼저 명시한다.
  CONSTRAINT ck_settlement_state CHECK (
       (status = 'WAITING'  AND hold_reason IS NULL AND released_at IS NULL)
    OR (status = 'ON_HOLD'  AND hold_reason IS NOT NULL AND held_at IS NOT NULL AND released_at IS NULL
        AND (hold_reason = 'REFUND_INCOMPLETE' OR issue_reason IS NOT NULL))
    OR (status = 'RELEASED' AND hold_reason IS NULL AND received_at IS NOT NULL
                            AND released_at IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

- 생성 컬럼은 같은 행만 참조하므로 MySQL 8.4에서 STORED + UNIQUE 가능(V8과 같은 기법). 9-2 제약 테스트로 확인.
- MySQL CHECK는 결과가 UNKNOWN(NULL 비교)이면 통과한다. 9-1 제약 테스트에서 `ON_HOLD`·`hold_reason = NULL`이 통과하는 결함을 발견해 `hold_reason IS NOT NULL`을 명시하고 `ck_settlement_hold_reason`을 추가했다.
- `order_fingerprint` = 참여 품목 `menuId:정렬된 옵션ID:수량:한잔가격`을 정렬·연결한 SHA-256.
- 테이블 간 금액 불변식은 CHECK로 표현할 수 없어 애플리케이션 검사, 9.3 점검 쿼리, 테스트로 보장한다.

### 6.4 Flyway 버전 충돌 방지 [승인 D13]

| 규칙 | 내용 |
|---|---|
| R1 | main에 병합된 마이그레이션 파일은 내용·이름·번호를 절대 수정하지 않는다. 변경은 새 버전으로만 |
| R2 | 결제 마이그레이션 번호는 **main 병합 직전, 최신 main으로 리베이스한 시점의 최대 번호 + 1**로 정한다. Task 8이 먼저 병합되면 그 뒤 번호를 쓴다 |
| R3 | 병합 전 브랜치에서는 임시 번호를 쓰며, 그 파일은 Testcontainers에만 적용된다(AGENTS.md: DB 테스트는 Testcontainers만). 개발 DB에 브랜치 마이그레이션을 적용하지 않는다 |
| R4 | 부득이 개발 DB에 적용했다면 번호 확정 후 그 개발 DB를 재생성한다. main·공용 환경에 적용된 파일은 R1에 따라 그대로 둔다 |
| R5 | Flyway `outOfOrder`는 켜지 않는다. 병합 순서와 버전 순서가 같아야 한다 |
| R6 | 병합 PR 체크리스트에 "main 최신 마이그레이션 번호 확인, 결제 마이그레이션 번호 갱신, 전체 테스트 통과"를 넣는다 |

---

## 7. API 계약 초안

모든 신규 API는 `/api/recruitments/{id}/...` 아래에 두어 기존 세션 인증, CSRF, 계정 일치 헤더가 적용된다. 오류 형식은 `{code, message}`이며 토스 오류 코드는 DB에만 저장한다. 별도 결제 관리 페이지는 없다.

### 7.1 신규 API

| # | 메서드·경로 | 주체 | 설명 |
|---|---|---|---|
| A1 | `POST .../payments` | 비담당 참여자 | 결제 준비 |
| A2 | `POST .../payments/{orderId}/confirm` | 시도 소유자 | 결제 승인 |
| A4 | `GET .../payments/me` | 참여자 | 내 결제·환불·정산 상태(외부 호출 없음) |
| A5 | `POST .../payments/me/cancel` | 참여자 | 구매 시작 전 결제 취소 |
| A6 | `GET .../payments` | 담당자 | 참여자별 결제·정산 현황(기존 화면에 표시) |
| A7 | `POST .../participations/me/pickup-confirmation` | 참여자 | 수령 확인 |
| A8 | `POST .../participations/me/pickup-issue` | 참여자 | 미수령 신고 `{"reason"}` 1~100자 |
| A10 | `POST .../payments/sync` | 담당자·참여자 | 미확정 승인·미완료 환불 재동기화(담당자는 모집 전체, 참여자는 본인) |

경로에 `receipt`를 쓰지 않는다(Task 8 영수증과 구분).

#### A1 결제 준비

응답 201 `{orderId, amount, orderName, customerKey: "ANONYMOUS", provider, testMode: true}`.

| 순서 | 검사 | 오류 |
|---|---|---|
| 1 | 인증, CSRF, 계정 일치 | 401, 403, 409 `ACCOUNT_CHANGED` |
| 2 | 모집 행 잠금, 존재 | 404 `RECRUITMENT_NOT_FOUND` |
| 3 | 결제 필수 모집 | 409 `PAYMENT_NOT_REQUIRED` |
| 4 | 잠금 뒤 논리 상태 OPEN·CLOSED | 409 `PAYMENT_NOT_OPEN` |
| 5 | 내 참여 존재 | 404 `PARTICIPATION_NOT_FOUND` |
| 6 | 담당자 아님 | 409 `HOST_PAYMENT_NOT_ALLOWED` |
| 7 | 유효 결제·처리 중 승인 없음 | 409 `PAYMENT_ALREADY_COMPLETED` / `PAYMENT_IN_PROGRESS` |
| 8 | 금액 100~1,000,000원(D15) | 409 `PAYMENT_AMOUNT_OUT_OF_RANGE` |

`orderId` = `miri-` + 랜덤 128비트 base64url. 회원 정보 미포함. 결제수단은 `method: "CARD"`(즉시 승인).

#### A2 결제 승인

요청 `{"paymentKey", "amount"}`. 성공 200(`PAID`), 결과 미확정 202(`CONFIRMING`).

| 순서 | 검사 | 오류·처리 |
|---|---|---|
| 1 | 인증, CSRF, 계정 일치, 형식 | 401, 403, 409, 400 `INVALID_INPUT` |
| 2 | 모집 행 잠금, 존재 | 404 |
| 3 | 이 모집의 내 시도 | 404 `PAYMENT_NOT_FOUND` |
| 4 | 요청 `amount` = 저장 금액 | 409 `PAYMENT_AMOUNT_MISMATCH`(토스 미호출) |
| 5 | 상태 분기 | PAID → 200(멱등), FAILED → 409 `PAYMENT_FAILED`, CONFIRMING → 9.5.3, READY → 다음 |
| 6 | READY 30분 이내 | 409 `PAYMENT_EXPIRED` |
| 7 | 잠금 뒤 논리 상태 OPEN·CLOSED | 409 `PAYMENT_NOT_OPEN`(구매 시작·취소 뒤의 승인 차단) |
| 8 | 주문 지문 일치 | 409 `PAYMENT_ORDER_CHANGED` |
| 9 | 다른 유효 결제 없음(DB UNIQUE 최종) | 409 `PAYMENT_ALREADY_COMPLETED` |
| 10 | READY → CONFIRMING, `paymentKey`·`confirm_started_at` 저장, **커밋**(Tx1) | — |
| 11 | 토스 승인(트랜잭션 밖, 저장된 멱등키, Read 60초) | 확정 오류 → FAILED, 409 `PAYMENT_REJECTED` / 미확정 → 202 |
| 12 | Tx2: 잠금, CONFIRMING일 때만 PAID(`totalAmount` 검증, `isPartialCancelable` 저장) | 금액 불일치는 즉시 전액 취소 요청 후 FAILED(불변식 위반 기록) |

#### A4 내 결제 상태

```json
{ "paymentRequired": true, "testMode": true, "state": "PARTIALLY_REFUNDED",
  "orderId": "miri-...", "amount": 9000, "refundedAmount": 4500, "refundPendingAmount": 0,
  "orderLocked": true, "approvedAt": "2026-12-16T05:10:00Z",
  "settlement": { "status": "WAITING", "amount": 4500, "receivedAt": null, "holdReason": null } }
```

`orderLocked`는 유효 결제(`Payment.isActive()`: 승인 처리 중이거나 환불 완료 금액 < 결제 금액)가 있는지다. 위 예시처럼 부분 환불된 결제는 유효하므로 true다. 참여하지 않았으면 404 `PARTICIPATION_NOT_FOUND`이며, 철회한 참여자는 시도 이력이 남아 있어도 같다(주문 정책 P8, 9-2 독립 검증 반영). 담당자는 `paymentRequired: false`.

#### A5 참여자 결제 취소

- 논리 상태 OPEN·CLOSED, PAID이고 남은 잔액이 있어야 한다(409 `PAYMENT_NOT_CANCELLABLE`). 금액은 받지 않고 남은 잔액 전체를 환불한다(부분 금액 불가).
- 같은 트랜잭션에서 `PARTICIPANT_CANCELLED` 잔액 전체 환불 예약 → 커밋 후 토스 취소 → 완료 확인 시 `refunded_amount = amount`가 되어 잠금 해제.
- 응답은 A4. 결과별 처리: 진행 중·미확정이면 "결제 취소 처리 중", 잠금 유지, 구매 시작 일시 제한. 확정 실패면 "결제 취소 실패", 기존 결제 유효, 잠금 유지, 구매 대상 포함. 완료면 잠금 해제, 구매 대상 제외.
- 재시도: 진행 중·미확정 환불이 있으면 A5를 다시 호출해도 새 환불을 만들지 않고 같은 행의 멱등키로 재요청한다(A10과 같음). 확정 실패 뒤의 A5는 새 환불 행(새 멱등키)을 만든다. 같은 사유의 진행 중·완료 환불은 결제당 하나라 이중 환불이 생기지 않는다.

#### A6 담당자 결제 현황

구매 대상·제외 참여자를 나눠 `participationId`, `nickname`, `host`, `paymentState`, `amount`, `refundedAmount`, `refundPendingAmount`, `settlementStatus`, `holdReason`; 합계 `paidTotal`, `refundTotal`, `waitingTotal`, `onHoldTotal`, `releasedTotal`, `confirmingCount`, `testMode`. 회원 ID·이메일·`paymentKey` 제외.

#### A7·A8 수령 확인·미수령 신고

| 검사 | 오류 |
|---|---|
| A8 사유 없음 / 1~100자·줄바꿈 불가 위반(잠금 전 검사) | 400 `INVALID_INPUT` / 400 `INVALID_PICKUP_ISSUE_REASON` |
| 논리 상태 PURCHASE_CONFIRMED·COMPLETED | 409 `SETTLEMENT_NOT_ACTIONABLE` |
| 본인 정산 몫 존재(담당자·미결제 제외자·요청 금액 0원은 없음) | 404 `SETTLEMENT_NOT_FOUND` |
| A7: 수령 확인 전(최초 확인) | 409 `PICKUP_ALREADY_CONFIRMED`(9-4 확정, 상태·데이터 불변) |
| A7: WAITING, ON_HOLD(NON_RECEIPT), ON_HOLD(REFUND_INCOMPLETE) | 409 `SETTLEMENT_NOT_ACTIONABLE`(RELEASED는 수령 확인 후에만 생기므로 실제로는 위 행에서 걸린다) |
| A8: WAITING이고 수령 확인 전 | 409 `SETTLEMENT_NOT_ACTIONABLE`(중복 신고, 수령 확인 후, 환불 실패 보류 포함) |

A7은 `received_at`을 기록하고 `NON_RECEIPT` 보류를 지운다. 환불이 모두 DONE이면 RELEASED, 아니면 WAITING. `REFUND_INCOMPLETE` 보류에서는 `received_at`만 기록하고 보류를 유지한다(수령 사실은 환불 상태와 독립, 9-4에서 표의 허용 상태에 명시). 응답은 A4(200)이며 `settlement`에 `receivedAt`·`issueReason`이 있다.

#### A10 재동기화

| 대상 | 처리 |
|---|---|
| CONFIRMING | 선점 후 30초가 지난 시도만. 처리 대상 중 저장된 공급자가 현재와 다른 시도가 있으면 아무것도 호출하지 않고 503 `PAYMENT_PROVIDER_UNAVAILABLE`. `GET /v1/payments/orders/{orderId}`: DONE → Tx2와 같은 반영. `IN_PROGRESS`이거나 404 → 경과 시간과 관계없이 저장된 멱등키로 승인 재요청, PG의 답대로 반영(확정 거절 → FAILED, 같은 키 처리 중 `IDEMPOTENT_REQUEST_PROCESSING`·미확정 → 유지). `ABORTED`·`EXPIRED` → FAILED. 취소 등 그 밖의 상태와 조회 실패 → 미확정 유지. (9-2 독립 검증 반영: 초안의 "10분 경과면 FAILED(`CONFIRM_WINDOW_EXPIRED`)"는 진행 중인 A2 재요청과 경쟁해 PG 승인 결제를 FAILED로 남길 수 있어 폐기) |
| PENDING 환불 | 저장된 멱등키로 취소 재요청 → 5.2의 완료 확인 기준. 미확정이면 조회로 확인 |

- 호출 시점(D18): 화면 진입 시 A4·A6 결과에 CONFIRMING·PENDING이 있으면 **한 번** 호출, 사용자가 "상태 다시 확인"을 누를 때, 담당자가 구매 시작에서 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`를 받았을 때. 주기적 자동 폴링은 하지 않는다.
- 한 번에 최대 30건(정원 상한).
- 응답(9-3 구현): 건수만 돌려준다. 화면은 이어서 A4(참여자) 또는 A6(담당자)를 다시 조회한다(설계 초안의 "응답은 A4 또는 A6"을 역할별로 응답 형태가 달라지지 않도록 건수로 통일).

```json
{ "paid": 1, "failed": 0, "confirming": 0, "refunded": 2, "refundFailed": 0, "refundPending": 1 }
```

`paid`·`failed`·`confirming`은 이번에 처리한 승인 시도의 결과, `refunded`·`refundFailed`·`refundPending`은 이번에 처리한 환불(모집 취소 뒤 다시 생긴 잔액의 새 환불 포함)의 결과다. 대상 선정 뒤 다른 요청이 먼저 확정한 시도는 확정된 상태로 센다.

### 7.2 기존 API 변경 (결제 필수 모집만, 그 밖은 기존 동작)

| API | 변경 |
|---|---|
| `POST /api/recruitments`, `GET .../{id}` | 응답에 `paymentRequired` |
| `PUT·DELETE .../participations/me` | 유효 결제·처리 중 승인·취소 처리 중이면 409 `ORDER_LOCKED_BY_PAYMENT` |
| `POST .../purchase/start` | 잠금 뒤 (1) CONFIRMING 시도가 있으면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`, (2) 참여자 직접 취소가 PENDING이면 409 `PAYMENT_REFUND_IN_PROGRESS`, (3) 구매 대상 비담당 참여자가 없으면 409 `NO_PAID_PARTICIPANTS`. 성공 시 미결제자 품목 0·`결제 미완료` 기록 |
| `GET .../purchase` | D17: `participants`는 구매 대상만, `excludedParticipants`(닉네임·품목·사유 `UNPAID`)는 이력용. `totalQuantity`·`totalActualQuantity`·`blockers`·`nothingToDeliver`·신규 `targetParticipantCount`는 구매 대상 기준. 참여자에 `paidAmount`, `partialCancelable` |
| `PATCH .../purchase/items` | 제외 참여자 품목이면 409 `PARTICIPATION_NOT_PAID` |
| `POST .../purchase/apply-all` | 제외 참여자 건너뜀 |
| `PATCH .../purchase/amounts` | 요청 금액 > 결제 금액이면 409 `REQUESTED_AMOUNT_EXCEEDS_PAID` |
| `POST .../purchase/confirm` | 같은 트랜잭션에서 환불 예약·정산 WAITING 생성, 커밋 후 환불 실행(D7에 따라) |
| `POST .../cancel` | CONFIRMING이 있으면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`(D21). 유효 결제 전액 환불 예약, 커밋 후 실행 |
| `POST .../complete` | 변경 없음 |

### 7.3 신규 오류 코드

| 상태 | code |
|---|---|
| 400 | `INVALID_PICKUP_ISSUE_REASON` |
| 404 | `PAYMENT_NOT_FOUND`, `SETTLEMENT_NOT_FOUND` |
| 409 | `PAYMENT_NOT_REQUIRED`, `PAYMENT_NOT_OPEN`, `HOST_PAYMENT_NOT_ALLOWED`, `PAYMENT_IN_PROGRESS`, `PAYMENT_ALREADY_COMPLETED`, `PAYMENT_AMOUNT_OUT_OF_RANGE`, `PAYMENT_AMOUNT_MISMATCH`, `PAYMENT_EXPIRED`, `PAYMENT_ORDER_CHANGED`, `PAYMENT_FAILED`, `PAYMENT_REJECTED`, `PAYMENT_NOT_CANCELLABLE`, `PAYMENT_CONFIRMATION_IN_PROGRESS`, `PAYMENT_REFUND_IN_PROGRESS`, `ORDER_LOCKED_BY_PAYMENT`, `NO_PAID_PARTICIPANTS`, `PARTICIPATION_NOT_PAID`, `REQUESTED_AMOUNT_EXCEEDS_PAID`, `SETTLEMENT_NOT_ACTIONABLE`, `PICKUP_ALREADY_CONFIRMED`(9-4) |
| 503 | `PAYMENT_GATEWAY_UNAVAILABLE`, `PAYMENT_PROVIDER_UNAVAILABLE`(20.1) |

---

## 8. 정상·예외 시퀀스 다이어그램

### 8.1 정상 결제

```mermaid
sequenceDiagram
    actor P as 참여자
    participant F as 프론트
    participant B as 백엔드
    participant DB as MySQL
    participant T as 토스(테스트)
    P->>F: 결제하기
    F->>B: POST /payments (A1)
    B->>DB: Tx: 모집 잠금, 검증, READY(orderId·금액·지문·멱등키)
    B-->>F: orderId, amount
    F->>T: requestPayment(method CARD, ...)
    T-->>P: 테스트 결제창, 카드 인증
    T-->>F: successUrl?paymentKey&orderId&amount
    F->>B: POST /payments/{orderId}/confirm (A2)
    B->>DB: Tx1: 모집 잠금, 검증, CONFIRMING, 커밋
    B->>T: POST /v1/payments/confirm (Idempotency-Key, Read 60초)
    T-->>B: DONE, totalAmount, isPartialCancelable
    B->>DB: Tx2: 모집 잠금, CONFIRMING일 때만 PAID
    B-->>F: 200 PAID
```

### 8.2 승인 처리 중 구매 시작 (D19 반려 반영)

```mermaid
sequenceDiagram
    actor H as 담당자
    participant B as 백엔드
    participant DB as MySQL
    Note over B,DB: 승인 선점(Tx1)과 구매 시작은 같은 모집글 행 잠금으로 직렬화
    alt 승인 Tx1이 먼저 잠금
        B->>DB: Tx1 커밋(CONFIRMING)
        H->>B: POST /purchase/start
        B-->>H: 409 PAYMENT_CONFIRMATION_IN_PROGRESS + 확인 중 인원
        H->>B: (결과 확인 후) 상태 다시 확인 → POST /payments/sync
        B-->>H: PAID 또는 FAILED로 정리
        H->>B: POST /purchase/start → 성공
    else 구매 시작이 먼저 잠금
        H->>B: POST /purchase/start → PURCHASING
        B->>DB: 승인 Tx1: 상태가 OPEN·CLOSED 아님 → 409 PAYMENT_NOT_OPEN, 토스 미호출
    end
```

READY(결제창만 열었거나 포기)는 구매 시작을 막지 않는다. CONFIRMING은 결제 인증을 마치고 승인을 요청한 경우에만 생기며, 승인 응답(최대 60초) 또는 재동기화(토스 조회·만료 판정)로 끝난다. 토스 자체에 연결할 수 없을 때만 미확정이 계속된다(15장).

### 8.3 외부 승인 성공 후 로컬 저장 실패와 복구

```mermaid
sequenceDiagram
    participant F as 프론트
    participant B as 백엔드
    participant DB as MySQL
    participant T as 토스
    B->>T: confirm (키 K)
    T-->>B: DONE
    B-xDB: Tx2 실패(DB 오류 등)
    B-->>F: 202 CONFIRMING 또는 500
    Note over DB,T: 불일치 구간: 토스는 DONE, DB는 CONFIRMING. 이 동안 주문 잠금 유지, 구매 시작 차단
    F->>B: 화면 진입 시 또는 "다시 확인" → POST /payments/sync
    B->>T: GET /v1/payments/orders/{orderId}
    T-->>B: DONE, totalAmount
    B->>DB: Tx: CONFIRMING이면 PAID
    Note over B,T: 또는 같은 키 K로 승인을 다시 보내면 토스가 첫 응답(DONE)을 그대로 반환
```

### 8.4 구매 확정과 환불, 정산 대기

```mermaid
sequenceDiagram
    actor H as 담당자
    participant B as 백엔드
    participant DB as MySQL
    participant T as 토스
    H->>B: POST /purchase/confirm
    B->>DB: Tx: 잠금, 확정 조건(G11), 자동 0원, 차액 payment_cancel(PENDING 또는 부분 취소 불가 시 FAILED), settlement WAITING/ON_HOLD, PURCHASE_CONFIRMED
    B->>T: (커밋 후) 각 PENDING 취소(cancelAmount, 고정 멱등키, Read 60초)
    alt 응답에서 완료 확인(cancelStatus DONE, balanceAmount 일치)
        B->>DB: Tx: PENDING이면 DONE, refunded 증가, 수령 확인돼 있으면 RELEASED
    else 미확정
        B->>DB: Tx: attempts+1, PENDING 유지(재동기화 대상)
    else 확정 오류
        B->>DB: Tx: FAILED, 정산 ON_HOLD(REFUND_INCOMPLETE)
    end
    B-->>H: 구매 시트
```

모집 취소, 참여자 결제 취소도 같은 "예약 → 커밋 후 호출 → 완료 확인 → 반영" 경로다. 환불 호출은 요청 안에서 순차로 하므로 정상적으로는 수 초, 최악은 건당 60초까지 응답이 늦어질 수 있다(15장).

### 8.5 결제 실패

```mermaid
sequenceDiagram
    actor P as 참여자
    participant F as 프론트
    participant T as 토스
    P->>T: 결제창 닫기 / 카드 거절
    alt PC 결제창(PoC 실측)
        T-->>F: requestPayment Promise reject (code USER_CANCEL 등)
    else 리다이렉트 흐름(모바일 등)
        T-->>F: failUrl?code&message
    end
    F-->>P: "결제가 완료되지 않았어요" + 다시 결제
    Note over F: 두 경로 모두 서버 호출 없음. READY는 구매 시작을 막지 않고 30분 뒤 계산상 만료
```

### 8.6 수령 확인과 모의 정산, 미수령 보류

```mermaid
sequenceDiagram
    actor H as 담당자
    actor A as 참여자 A
    actor C as 참여자 C
    participant B as 백엔드
    H->>B: POST /complete (모집 단위, 기존)
    A->>B: pickup-confirmation
    B-->>A: 환불 모두 DONE → RELEASED "모의 정산 완료"
    C->>B: pickup-issue {reason}
    B-->>C: ON_HOLD(NON_RECEIPT) "정산 보류"
    Note over H,B: 수령 확인을 하지 않은 참여자 몫은 WAITING 유지
```

---

## 9. 동시성 및 데이터 정합성 전략

### 9.1 원칙

1. 결제 쓰기도 첫 DB 작업으로 모집글 행 비관적 잠금. 잠금 순서 모집 → 참여 → 결제 → 환불 → 정산.
2. 외부 호출은 트랜잭션 밖: 승인은 Tx1 → 호출 → Tx2, 취소는 예약 Tx → 커밋 후 호출 → 반영 Tx. `TransactionTemplate`로 경계를 명시한다.
3. 시도·환불 행에 저장한 고정 멱등키만 쓴다. 키를 바꿔 재시도하지 않는다[공식].
4. DB 제약이 최종 방어선: `uk_payment_active`, `uk_payment_cancel_reason`, `ck_payment_refund`, `uk_settlement_payment`.
5. **외부 결과와 DB 사이의 불일치는 생길 수 있다고 인정한다.** 미확정 결과는 실패로 단정하지 않고 CONFIRMING·PENDING으로 두며, 토스 조회와 같은 멱등키 재요청으로 확정한다.
6. 반영은 현재 상태 조건부(승인은 CONFIRMING일 때만, 환불은 PENDING일 때만).
7. 스케줄러·자동 폴링 없음. 재동기화는 화면 진입과 명시적 요청으로만(D18).

### 9.2 경쟁 상황

| 동시 요청 | 결과 |
|---|---|
| 승인 Tx1 ↔ 구매 시작 | 잠금 순서. Tx1이 먼저면 시작 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`, 시작이 먼저면 Tx1 409 `PAYMENT_NOT_OPEN`(토스 미호출) |
| 승인 Tx1 ↔ 모집 취소 | 같은 방식(D21). Tx1이 먼저면 취소 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`, 취소가 먼저면 Tx1 409 |
| 승인 Tx1 ↔ 주문 수정·철회 | Tx1이 먼저면 수정 409 `ORDER_LOCKED_BY_PAYMENT`, 수정이 먼저면 지문 불일치로 Tx1 409 |
| 승인 Tx1 ↔ 마감 | 영향 없음(CLOSED도 결제 가능) |
| 승인 재요청 중복 | 9.5.3 |
| 참여자 결제 취소 ↔ 구매 시작 | 잠금 순서. 취소 요청이 먼저면 그 취소가 처리 중이거나 결과 미확정인 동안 구매 시작은 409 `PAYMENT_REFUND_IN_PROGRESS`로 일시 제한되고, 전액 환불 완료가 확인되면 그 참여자를 제외하고 시작할 수 있다. 확정 실패하면 기존 결제가 유효하므로 구매 대상에 포함한 채 시작할 수 있다. 시작이 먼저면 취소 409 `PAYMENT_NOT_CANCELLABLE` |
| 구매 확정 ↔ 모집 취소 | 기존 표와 같음. 차액 환불과 전액 환불 중 하나만 예약 |
| 같은 PENDING을 확정 요청과 재동기화가 동시에 실행 | 같은 멱등키라 PG 1회 처리, 반영은 PENDING 조건부라 1회 |
| 수령 확인 ↔ 미수령 신고 | 모집 잠금으로 직렬화 |
| 수령 확인 ↔ 환불 완료 반영 | "수령 확인 AND 환불 DONE"을 만든 쪽 트랜잭션이 RELEASED |

### 9.3 정합성 불변식

| # | 불변식 |
|---|---|
| I1 | `refund_reserved_amount = Σ cancel.amount (PENDING+DONE)` |
| I2 | `refunded_amount = Σ cancel.amount (DONE)` |
| I3 | 확정 후 구매 대상 결제 참여자: `amount − refund_reserved = requested_amount`. 단, 환불 FAILED인 참여자는 정산 ON_HOLD(REFUND_INCOMPLETE) |
| I4 | 정산 몫 `amount = requested_amount`, 요청 금액 0이면 정산 몫 없음 |
| I5 | RELEASED이면 현재 필요한 환불(결제 − 정산)이 완료됐고(완료 누계 = 필요 금액) 처리 중(PENDING) 환불이 없다. 과거 FAILED 환불 이력 자체는 정산 차단 사유가 아니다(확정 실패 후 재요청이 완료된 경우 등) |
| I6 | 담당자 회원의 결제·정산 행 없음 |
| I7 | PURCHASING 이후 CONFIRMING 시도 없음 |

### 9.4 테스트 전략

| 종류 | 내용 |
|---|---|
| 제약 | Testcontainers MySQL로 CHECK·UNIQUE·생성 컬럼 |
| 토스 클라이언트 | `MockRestServiceServer`(기존 spring-test)로 헤더·본문·오류 매핑·60초 타임아웃 설정 |
| 서비스 통합 | Fake 게이트웨이로 성공·거절·미확정·Tx2 실패·부분 취소 불가 |
| 동시성 | 기존 `PurchaseConcurrencyTests` 방식으로 9.2를 잠금 순서별 재현 |
| 회귀 | `payment_required = false`에서 기존 전체 테스트 통과 |
| 장애 주입 | Fake 게이트웨이와 MockRestServiceServer로 타임아웃, 응답 유실(승인·취소 성공 후 응답 미수신), 승인 기한 만료(`NOT_FOUND_PAYMENT_SESSION`), `IDEMPOTENT_REQUEST_PROCESSING`, `ALREADY_CANCELED_PAYMENT`·`NOT_CANCELABLE_AMOUNT`, 잔액 불일치를 재현한다. PoC에서 실호출로 확인하지 않은 항목은 이 테스트로만 검증한다 |
| 수동 | 9-0 PoC 완료(19장), 9-5 실토스 시연 흐름 1회 기록 |

### 9.5 설계 보완 검토

#### 9.5.1 결제 승인 처리 중 주문 수정·철회·구매 시작

| 시점 | 처리 |
|---|---|
| READY 중 주문 수정 | 허용. 승인 때 지문 불일치 409, 토스 미호출 |
| CONFIRMING 중 수정·철회 | 409 `ORDER_LOCKED_BY_PAYMENT` |
| CONFIRMING 중 구매 시작 | **409 `PAYMENT_CONFIRMATION_IN_PROGRESS`** [승인: D19 반려]. 응답에 확인 중 인원 수를 넣어 담당자가 재동기화하도록 안내 |
| READY만 있는 참여자 | 구매 시작을 막지 않음. 시작 뒤 그 시도의 승인은 409 `PAYMENT_NOT_OPEN` |
| 원자성 | 승인 선점(READY → CONFIRMING)과 구매 시작은 둘 다 모집글 행 잠금 안에서 상태를 검사하고 바꾼다. 어느 쪽이 먼저든 둘 다 성공하는 경우가 없다 |
| 무기한 차단 방지 | CONFIRMING은 인증 후 승인 요청을 보낸 경우에만 생긴다. 승인 응답(최대 60초)으로 끝나고, 끝나지 않으면 재동기화가 토스 조회와 같은 멱등키 재승인으로 PAID·FAILED를 정한다(10분 승인 기한이 지난 결제는 토스가 확정 거절하므로 FAILED). 토스 장애나 공급자 설정 불일치 시에만 계속 남는다 |

#### 9.5.2 외부 결제 승인 성공 후 로컬 DB 저장 실패

- **불일치는 생길 수 있다.** Tx2가 실패하면 토스는 DONE, DB는 CONFIRMING이다.
- 다만 Tx1이 먼저 커밋되어 `orderId`, `paymentKey`, 멱등키가 DB에 있으므로 "DB가 모르는 결제"는 생기지 않는다. 불일치는 "결과가 미확정인 시도"로 보인다.
- 불일치 동안 주문 잠금이 유지되고 구매 시작이 막힌다(9.5.1). 그래서 불일치가 구매·정산 단계로 넘어가지 않는다.
- 복구: (1) 재동기화가 `orderId` 조회로 DONE을 확인하고 Tx2를 다시 실행, 또는 (2) 같은 멱등키로 승인을 다시 보내 토스가 첫 응답을 그대로 반환[공식]. 15일 안에 같은 키로 재전송하면 이중 승인은 없다.
- Tx2에서 금액이 맞지 않는 등 PAID로 둘 수 없으면 전액 취소를 요청하고 FAILED로 기록한다.
- DB가 계속 쓸 수 없으면 복구도 불가하다. 테스트 결제라 출금은 없지만 토스 테스트 결제내역에는 남는다(15장).

#### 9.5.3 승인 응답을 받지 못한 상태의 중복 요청

| 경우 | 처리 |
|---|---|
| 첫 요청이 토스 호출 중일 때 두 번째 A2 | 잠금 뒤 CONFIRMING을 보고 같은 멱등키로 토스 재호출. 처리 중이면 토스 409 `IDEMPOTENT_REQUEST_PROCESSING` → 202. 끝났으면 같은 응답 → 상태 조건부 반영이라 PAID 1회 |
| 타임아웃 뒤 재요청 | 같은 키라 이중 승인 없음[공식] |
| 두 탭의 다른 시도 | 먼저 Tx1을 통과한 시도만 CONFIRMING, 나머지는 9단계·`uk_payment_active`로 409, 토스 미호출 |
| 키가 다른 승인(설계상 발생 안 함) | `ALREADY_PROCESSED_PAYMENT` → 조회로 확정 |

#### 9.5.4 구매 담당자 본인 주문

| 항목 | 처리 |
|---|---|
| 결제·잠금 | 결제 불가(409 `HOST_PAYMENT_NOT_ALLOWED`), 잠금 없음(기존 정책대로 마감 전 수정) |
| 구매 대상 | 항상 포함 |
| 구매 시작 조건 | 구매 대상 비담당 참여자 ≥ 1. 담당자 주문은 세지 않음 |
| 요청 금액·환불·정산 | 금액 NULL(PAY-10), 결제·정산 행 없음(I6) |
| 담당자 음료만 구매 | 다른 참여자 미구매 → 자동 0원 → 전액 환불, 정산 몫 없음, 기존처럼 별도 종료 |

#### 9.5.5 미결제 주문의 완전한 제외 [승인 D4]

**구매 대상 판정:** 담당자이거나, `PARTICIPANT_CANCELLED` 환불이 PENDING·DONE이 아닌 PAID 결제를 하나 이상 가진 참여자(취소 후 다시 결제한 경우 새 결제로 판정). 참여자 취소가 확정 실패(FAILED)하면 기존 결제가 유효하므로 구매 대상에 남고, 진행 중(PENDING)이면 구매 시작이 일시 제한된다. 확정 차액 환불로 전액 환불돼도 참여자 취소가 아니므로 빠지지 않는다. 구매 시작 뒤에는 새 승인(9.5.1)이나 참여자 취소(4.2)가 생기지 않으므로 이 판정은 구매 시작 이후 바뀌지 않는다. 새 컬럼이 필요 없다(`PurchaseTargets`).

| 층 | 처리 |
|---|---|
| 이력 | 주문(참여·품목)은 지우지 않는다. 구매 시작 시 제외 참여자 품목을 `actual_quantity = 0`, `shortage_reason = '결제 미완료'`로 기록해 구매 결과 이력에도 남긴다 |
| 구매 목록 | 담당자 구매 시트의 구매 목록(카운터 목록, 수량·금액 입력)에서 제외. 별도 이력 영역에만 표시 |
| 구매 수량 집계 | 주문 수량 합, 실제 수량 합, 확정 조건(`blockers`), 전달할 음료 없음(`nothingToDeliver`)을 구매 대상만으로 계산 |
| 구매 대상 인원 집계 | 구매 대상 인원 수에서 제외. 구매 시작 조건도 구매 대상 기준 |
| 쓰기 차단 | 제외 참여자 품목 수정 409 `PARTICIPATION_NOT_PAID`, 일괄 반영에서 제외, 금액은 자동 0원이라 기존 `AMOUNT_NOT_EDITABLE` |
| 프론트 | `PurchasePage`의 `menuTotals`와 안내 수량을 구매 대상 기준으로 바꾼다(현재 264행은 전체 참여자 기준) |
| 그대로 두는 것 | 마감 전 주문 원본 조회(`GET .../orders`), 공개 모집의 주문 수량(`orderedQuantity`). 둘 다 구매가 아니라 주문 기록이다 |

응답 형태는 D17(7.2): 구매 대상은 `participants`, 제외자는 `excludedParticipants`로 나눈다.

#### 9.5.6 환불 완료 금액과 모의 정산 금액의 정합성 [승인 D20]

- 확정 트랜잭션에서 `결제 금액 = 정산 몫 + 차액 환불`을 함께 예약한다(I3·I4).
- 환불 DONE은 PG 취소 응답 또는 결제 조회로 완료가 확인된 경우에만 기록한다(5.2 완료 확인 기준).
- 정산 완료 조건 = 수령 확인 AND 그 결제의 모든 환불 DONE(I5). PENDING이면 대기, FAILED면 보류.
- 담당자 화면: `releasedTotal`, `waitingTotal`, `onHoldTotal`, `refundTotal(DONE)`과 "결제 합계 = 정산 몫 합계 + 환불 합계" 검산 줄을 표시한다.

#### 9.5.7 모집 취소 시 결제 완료 참여자의 환불

| 시점 | 처리 |
|---|---|
| OPEN·CLOSED·PURCHASING 취소 | 유효 결제마다 남은 금액(`amount − refund_reserved`) `RECRUITMENT_CANCELLED` 예약. 진행 중인 참여자 취소 환불은 그대로 진행 |
| CONFIRMING이 있을 때 | 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`(D21). 재동기화로 정리한 뒤 취소 |
| 확정 이후 | 기존 정책상 취소 불가 |
| 실행 | 커밋 후 순차 호출. 미확정·실패는 참여자 화면에 "환불 처리 중"으로 보이고 재동기화로 정리. 취소 자체는 성공 |

#### 9.5.8 참여자가 수령 확인을 하지 않는 경우 [승인 D8]

정산 대기(WAITING)를 유지한다. 시간 경과로 바꾸지 않고 담당자 대리 확인도 없다. 담당자 화면에 "수령 확인 대기 N명"을 표시한다. 담당자 보호 한계는 15장에 명시한다.

### 9.6 추가 준수 사항 (2026.12.07 3차 검토)

| 준수 사항 | 설계 반영 |
|---|---|
| 외부 결제·환불 API 호출 중 DB 트랜잭션·행 잠금 미유지 | 승인은 Tx1 커밋 → 토스 호출 → Tx2, 환불은 예약 Tx 커밋 → 토스 호출 → 반영 Tx. 토스 호출은 항상 트랜잭션 밖이며 모집글 행 잠금은 Tx1·Tx2·반영 Tx 안에서만 짧게 잡는다. 구현에서는 `@Transactional` 메서드 안에서 게이트웨이를 호출하지 않도록 게이트웨이 호출 클래스를 트랜잭션 경계 밖에 두고, 테스트에서 호출 시점에 `TransactionSynchronizationManager.isActualTransactionActive() == false`를 단언한다 |
| 복수 참여자 환불 중 일부가 실패해도 성공분 보존 | 환불은 행마다 "호출 → 그 행만 반영하는 독립 트랜잭션"으로 처리한다. 한 행의 실패나 예외가 다른 행의 DONE 반영을 롤백하지 않는다. 확정·취소 자체는 환불 결과와 무관하게 이미 커밋돼 있다 |
| 재동기화·재시도의 중복 방지 | 승인·환불 모두 DB에 저장된 고정 멱등키로만 호출(PG 중복 방지). 반영은 상태 조건부(CONFIRMING → PAID, PENDING → DONE)로 1회만. 같은 사유의 환불은 `uk_payment_cancel_reason`, 유효 결제는 `uk_payment_active`, 정산 몫은 `uk_settlement_payment`가 최종 방어선. 정산 RELEASED 전이도 WAITING·ON_HOLD일 때만 |
| 환불 실패·승인 미확정 상태를 사용자가 확인 | A4·A6에 `state`, `refundPendingAmount`, 환불 실패 여부, `holdReason`, `confirmingCount`를 포함하고 화면 문구로 표시(10장). 구매 시작·모집 취소 409 응답에도 확인 중 인원을 넣는다 |
| 테스트 결제·자체 모의 정산 명시 | 모든 결제·정산 화면에 "테스트 결제 · 실제 돈이 나가지 않아요", "모의 정산 · 실제 지급 없음" 표기. 응답에 `testMode: true` |
| 메시지 큐·스케줄러·신규 인프라 미도입 | 재처리는 화면 진입 시 확인과 명시적 재동기화(A10)뿐. 웹훅·터널·큐·`@Scheduled` 추가 없음. 백엔드 신규 의존성 없음 |

---

## 10. 프론트엔드 변경 범위

별도 결제 관리 페이지 없이 기존 화면에 표시한다. 자동 폴링은 하지 않는다(D18).

| 화면 | 변경 |
|---|---|
| 공통 | `src/api/payments.ts`, 결제·정산 라벨, 테스트 배지, 기존 `client.ts` 사용 |
| `RecruitmentDetailPage` 내 주문 카드 | 결제 상태, "결제하기"(A1 → SDK `payment().requestPayment({method: "CARD"})`), 주문 잠금 안내, "결제 취소"(A5, 구매 시작 전) |
| 결제 복귀 경로 `/r/:id/pay/success`, `/r/:id/pay/fail` | 토스 리다이렉트 처리용 경로(관리 화면 아님). A2 호출, 202면 "결제 확인 중" + "상태 다시 확인"(A10) 버튼. successUrl에 모집 ID 등 자체 쿼리를 넣어도 유지됨(PoC) |
| 결제 실패 처리 | `requestPayment`의 Promise reject(PC, `USER_CANCEL` 등)와 failUrl 리다이렉트(`code`, `message`)를 같은 "결제가 완료되지 않았어요" 처리로 연결. 서버 호출 없음 |
| 화면 진입 시 확인 | 상세·구매 화면을 열 때 A4·A6에 CONFIRMING·PENDING이 있으면 A10을 한 번 호출 |
| 참여자 구매 결과 | 결제 → 환불 → 최종 금액, 환불 처리 중 |
| 참여자 수령 | "받았어요"(A7), "받지 못했어요"(A8) |
| 담당자 주문 취합 | 참여자별 결제 상태 배지(A6) |
| `PurchasePage` | 구매 대상 기준 목록·수량(9.5.5), 제외 이력 영역, 결제 금액 상한·초과 비용 안내(4.3), 구매 시작 409 시 확인 중 인원과 "상태 다시 확인", 정산 합계 카드("모의 정산 · 실제 지급 없음") |
| 환경 변수 | `VITE_TOSS_CLIENT_KEY`(테스트 키, 저장소 미포함), `VITE_PAYMENT_PROVIDER` |
| SDK | 스크립트 태그 `https://js.tosspayments.com/v2/standard`, 결제창 `TossPayments(clientKey).payment({customerKey: TossPayments.ANONYMOUS})`(D11). npm 의존성 추가 없음 |
| 실패·미확정 표시 | 결제 확인 중, 결제 취소 처리 중, 환불 처리 중, 환불 실패(정산 보류 사유 포함)를 참여자·담당자 화면에 각각 문구로 표시하고 "상태 다시 확인" 버튼 제공 |

세션 쿠키는 `SameSite=Lax`라 결제창 복귀(최상위 GET)에도 붙는다. 세션이 만료됐으면 A2가 401이고 승인되지 않아 출금이 없다.

---

## 11. 단계별 구현 계획

### 11.1 Task 분할

| Task | 내용 | 예상 | 선행 | 주요 변경 파일 | 테스트 |
|---|---|---|---|---|---|
| **9-0 PoC** | U3·U5·U6·U8, 시연 경로 확정 | 0.5일 | 팀 테스트 키 | 없음(결과 기록) | 수동 |
| **9-1 정책·스키마·상태 모델** (완료) | 정책 문서 반영, V9 스키마, 결제·환불·정산 엔티티와 상태 모델, 금액·주문 지문·구매 대상 규칙, 오류 코드, 모집 생성 시 `payment_required` 저장과 응답 노출. 독립 검증 결함 수정 포함. PG 호출·결제 API·서비스 연결은 제외 | 1일 | 14장 결정 | `docs/**`, `V9`, `payment/domain/**`, `payment/repository/**`, `PaymentProperties`, `ErrorCode`, `Recruitment`, `RecruitmentService`, `RecruitmentResponse` | 제약(Testcontainers), 도메인 단위, 매핑, 모집 API |
| **9-2 결제 코어** | Toss·Fake 게이트웨이(RestClient, Read 60초), A1·A2·A4·A10(승인), 라이브 키 차단, 결제 서비스와 트랜잭션 경계, 결제 상태에 따른 주문 수정·철회 잠금, 승인 처리 중 구매 시작·모집 취소 제한(D19·D21) | 1.25일 | 9-0, 9-1 | `payment/**`, `application.yaml`, `.env.example` | 클라이언트 계약, 승인·미확정·Tx2 실패, 장애 주입 |
| **9-3 주문·구매·환불 연계** | A5, 구매 시작 시 미결제 제외·`NO_PAID_PARTICIPANTS`, 구매 대상 집계(D17), 금액 상한, 확정 환불, 모집 취소 환불, A10(환불), A6. **필수 검증:** 모집 취소 이후 기존 참여자 취소가 확정 실패해 환불 가능 잔액이 다시 생기는 경우의 처리(재검증 지적) | 1.25일 | 9-2 | `PurchaseService`·`RecruitmentService`(훅), `PurchaseSheetResponse`, `payment/**` | 회귀, 환불 통합, 동시성 |
| **9-4 수령·모의 정산** | settlement, A7·A8, 환불 완료 연동 | 0.5일 | 9-3 | `payment/settlement/**` | 상태 전이, I1~I7 |
| **9-5 통합 검증** | Fake E2E, 실토스 시연 흐름 1회, 문서 결과 반영 | 0.5일 | 9-4 | 테스트, `docs/**` | 전체 테스트 |
| **9-F1 프론트 결제** | 결제하기·복귀·내 결제 상태·취소·주문 잠금 | 1일 | 9-2 계약 | `api/payments.ts`, `RecruitmentDetailPage`, `App.tsx` | 타입 체크, 수동 |
| **9-F2 프론트 구매·정산** | 구매 대상 집계, 금액 상한, 구매 시작 확인 중 처리, 수령·정산 | 1일 | 9-3·9-4 계약 | `PurchasePage`, `RecruitmentDetailPage` | 타입 체크, 수동 |

합계: 백엔드 4.25일(PoC·문서 포함), 프론트 2일.

### 11.2 범위

| 우선순위 | 기능 |
|---|---|
| **Must** | 테스트 결제창(카드), 승인·조회·전액 취소, 차액 부분 환불과 부분 취소 불가 보류(D7), 결제 상태 저장, 주문 잠금·참여자 취소, 구매 시작·모집 취소 차단(D19·D21), 미결제 제외(이력 유지), 금액 범위·상한, 모집 취소 환불, 수령 확인, 정산 대기·보류·완료, 재동기화, 기존 화면 표시, 자동 테스트용 Fake 게이트웨이 |
| **Could** | 오프라인 시연용 Fake 결제 화면(토스 테스트 환경을 쓸 수 없을 때만, D12) |
| **제외** | 지급대행, 실제 금전 거래, 스케줄러, 자동 폴링, 웹훅, 관리자 분쟁 처리, 별도 결제 관리 페이지, 추가 결제, 비동기 결제수단 |

### 11.3 Task 8과 병행할 때

| 상황 | 범위 |
|---|---|
| 결제 전담 1인 | 11.2 Must 전체 |
| Task 8 담당자가 병행 | A6를 구매 시트 필드로 대신, A8 사유를 고정 문구로 축소 |
| 12/9 저녁까지 9-2 미완료 | 사용자에게 범위 조정을 요청한다(확정 정책을 임의로 줄이지 않음). 후보: A8 사유 고정 문구, A6를 구매 시트 필드로 대체 |

### 11.4 충돌 회피

| 지점 | 대책 |
|---|---|
| Flyway | 6.4 |
| `PurchaseService.confirm`, `RecruitmentService.cancel` | 결제 로직은 `payment` 패키지 `PaymentLifecycle`, 공유 메서드에는 한 줄 호출. 같은 모집 잠금 안에서 실행 |
| `ErrorCode` | enum 끝에 결제 블록 |
| `PurchaseSheetResponse` | D17 확정안만 추가 |
| 프론트 페이지 | 결제 UI는 별도 컴포넌트, 페이지에는 삽입 지점만 |
| 테스트 | `payment_required` 기본 false, 9-3 완료 조건에 기존 전체 테스트 통과 |
| 브랜치 | 최신 main에서 `feat/backend-payment`, `feat/frontend-payment` |
| 인프라·의존성 | 신규 서버·큐·스케줄러 없음. 백엔드 신규 의존성 없음 |

---

## 12. 일정

| 날짜 | 백엔드 | 프론트 |
|---|---|---|
| 12/7(월) | 미확정 D 결정 | — |
| 12/8(화) | 오전 9-0 PoC, 오후 9-1·9-2 착수 | 9-F1 착수(계약 기준) |
| 12/9(수) | 9-2 완료 | 9-F1 |
| 12/10(목) | 9-3 | 9-F1 연동, 9-F2 착수 |
| 12/11(금) | 9-3 완료, 9-4 | 9-F2 |
| 12/12(토) | 9-5, 독립 검증 요청 | 9-F2 연동 — **기능 종료** |
| 12/13~15 | 검증 수정, 시연 리허설 | 같음 |
| 12/16(수) | 최종 발표 | |

여유는 하루 미만이다. Task 8-5·8-6과 같은 담당자가 병행하면 이 일정은 성립하지 않으며 11.3을 따른다.

---

## 13. 발표 시연 시나리오

준비: 테스트 키, 계정 4개(담당자, A·B·C), 브라우저 2개, 미수령 시연용 확정 모집 1개. 모든 화면에 테스트 배지.

| 순서 | 행위 | 결과 | 실제/모의 |
|---|---|---|---|
| 1 | 담당자 모집 생성 | 결제 필수 모집 | — |
| 2 | A 아메리카노 2잔, B 라떼 1잔 주문 | 예상 금액 | — |
| 3 | A 결제하기 → 토스 테스트 결제창(카드) → 승인 | "결제 완료 9,000원", 주문 수정 잠김 | **실제 테스트 API** |
| 4 | B 결제창 닫기 | "결제가 완료되지 않았어요" | 실제 |
| 5 | 담당자 주문 취합에서 A 결제 완료·B 미결제 확인 | 결제 현황 | — |
| 6 | 마감·구매 시작 | B는 "결제 미완료로 구매 제외", 카운터 목록·수량·인원에 A와 담당자만 | — |
| 7 | A 1잔 품절 기록, 요청 금액 4,500원(상한 9,000) | 금액 상한 | — |
| 8 | 구매 확정 → 4,500원 부분 환불, 개발자센터 테스트 결제내역 확인 | 차액 환불 | **실제 테스트 API** |
| 9 | 픽업 완료 → A "받았어요" | "모의 정산 완료 4,500원", 결제 9,000 = 정산 4,500 + 환불 4,500 | **모의** |
| 10 | 준비된 모집에서 C "받지 못했어요" | 그 몫만 "정산 보류" | **모의** |
| 보충 | 승인 처리 중 구매 시작 차단, 중복 결제 방지 | 동시성 테스트 결과·DB 제약 슬라이드 | — |

PoC에서 테스트 결제의 `isPartialCancelable`이 false로 나오면 8번은 "전량 품절 → 자동 0원 → 전액 환불"로 바꾸고, 부분 환불 불가 보류 화면을 함께 보여 준다.

---

## 14. 정책 결정 (최종)

### 14.1 D1~D21 최종 결정 (2026.12.07)

| # | 질문 | 최종 결정 | 상태 |
|---|---|---|---|
| D1 | 결제·환불·입금 관리·참여자별 수령 확인 제외 정책을 바꾸는가 | 결제 필수 모집에 한해 테스트 결제·환불, 모의 정산, 참여자별 수령 확인 도입 | 승인 |
| D2 | 언제 결제하는가 | OPEN·CLOSED에서 구매 시작 전까지 | 승인 |
| D3 | 어떤 모집이 결제 필수인가 | 모집별 `payment_required`(생성 시 서버 설정값), 기본 false, 하위 호환 | 승인 |
| D4 | 미결제 주문 처리 | 이력은 남기고 구매 목록·구매 수량·구매 대상 인원 집계에서 제외 | 승인 |
| D5 | 결제 후 주문 변경 | 구매 시작 전 참여자 직접 결제 취소 허용. 취소 완료 확인 후 잠금 해제, 기존 상태별 주문 정책 유지 | 승인 |
| D6 | 요청 금액과 결제 금액 | 추가 결제 없음, 요청 금액 ≤ 결제 금액, 초과 비용을 담당자에게 강제 부담시키지 않음(MIRI는 초과분을 기록·청구하지 않음) | 승인 |
| D7 | 차액 환불 | 확정 시 자동 부분 환불. `isPartialCancelable = false`면 PG 미호출, 정산 보류, 금액 입력 화면에 미리 표시 | 승인(권장안) |
| D8 | 수령 확인이 없으면 | 정산 대기 유지 | 승인 |
| D9 | 미수령 신고 | 그 몫만 보류, 분쟁 해결 기능 없음 | 승인 |
| D10 | 담당자 연락 두절 | MVP 제외, 한계로 명시 | 승인(권장안) |
| D11 | 연동 방식 | 결제창(API 개별 키, `method: "CARD"`), 스크립트 태그 | 승인(권장안) |
| D12 | Fake 공급자 | 자동 테스트용 필수, 오프라인 시연 화면은 토스 테스트 환경을 쓸 수 없을 때만 | 승인(권장안) |
| D13 | Flyway | Task 8과 충돌 방지, 적용된 마이그레이션 수정 금지(6.4) | 승인 |
| D14 | 웹훅 | 미사용, 재동기화로 대체 | 승인(권장안) |
| D15 | 결제 금액 범위 | **100~1,000,000원**(카드 최소 100원 [공식]). 벗어나면 결제 준비에서 거부 | 수정 승인 |
| D16 | 타임아웃·재시도 | Read 60초(공식), Connection 5초(팀 결정), 자동 재시도 없음, 재동기화 때 같은 멱등키 재요청 | 승인(권장안) |
| D17 | 구매 시트 응답 | `participants` 구매 대상만, `excludedParticipants` 이력, 집계·`targetParticipantCount` 구매 대상 기준, `paidAmount`·`partialCancelable` 추가. 결제 없는 모집은 기존 응답 | 승인(권장안) |
| D18 | 미확정 결과 정리 | 지속 폴링 없이 화면 진입 시 확인과 명시적 재동기화 | 승인 |
| D19 | 승인 처리 중 구매 시작 | **반려**: 승인 처리 중·결과 미확정이면 구매 시작 제한, READY는 차단 안 함, 원자적 처리 | 반려(대안 채택) |
| D20 | 정산 완료 조건 | 필요한 환불이 PG 응답·조회로 완료 확인된 뒤 모의 정산 | 승인 |
| D21 | 승인 처리 중 모집 취소 | 제한(409), 재동기화로 정리한 뒤 취소 | 승인(권장안) |

기술 정정: 부분 취소 가능 여부는 `isPartialCancelable` 기준, Read Timeout 60초, 외부 성공·로컬 저장 불일치를 인정하고 조회·동일 멱등키로 복구.

### 14.2 기존 정책 변경 사항 (9-1에서 문서에 반영)

| 대상 문서 | 현재 확정 내용 | 변경 내용 | 근거 |
|---|---|---|---|
| MVP §7 구현 제외 범위 | 실제 결제·송금, 자동 정산, 입금 여부 관리, 환불, 노쇼 보상, 참여자별 픽업 완료 제외 | "결제 필수 모집의 테스트 결제·환불, 모의 정산, 참여자별 수령 확인"을 제외 목록에서 빼고 범위에 추가. 실제 송금·지급대행·분쟁 조정·노쇼 보상은 계속 제외 | D1 |
| MVP §10 서비스 한계 | 결제·거래 이행 미보증 | 테스트 결제·모의 정산이며 실제 이행·지급을 보증하지 않는다는 문구로 보강 | D1 |
| MVP §11.4 일정 | Task 9 없음 | 12/8 PoC ~ 12/12 기능 종료 반영 | — |
| REQUIREMENTS PAY-06 | 송금·결제·입금 여부 미관리 | 결제 필수 모집은 테스트 결제·환불 상태를 관리. 실제 송금은 미관리 | D1 |
| BP-03·BP-05, 참여·주문 정책 P1 | 마감 전 주문 수정·철회 자유 | 결제 필수 모집에서 승인 처리 중·유효 결제·취소 처리 중이면 잠금. 취소 완료 확인 후 해제, 이후 기존 상태별 정책 | D2, D5 |
| BP-07 모집 취소 | OPEN·CLOSED·PURCHASING 취소 조건 | 승인 처리 중 결제가 있으면 일시 제한. 취소 시 유효 결제 전액 환불 | D21, 9.5.7 |
| BP-08, PUR-08 구매 시작 | 담당자 외 참여자 ≥ 1 | 결제 필수 모집은 구매 대상(결제 완료) 비담당 참여자 ≥ 1, 승인 처리 중·미확정 결제 없음 | D4, D19 |
| BP-10·구매 정책 3장 | 구매 시작 시 수량 미기록 | 결제 필수 모집은 구매 시작 시 미결제자 품목을 0·`결제 미완료`로 기록, 이후 수정 불가 | D4 |
| BP-17 금액·외부 거래 | 결제·송금·입금·환불은 서비스 외부 | 결제 필수 모집은 테스트 결제·환불을 서비스 안에서 처리. 결제 금액을 넘는 비용은 서비스 밖 협의 | D1, D6 |
| BP-18 정보 공개 | 참여자 공개 정보 목록 | 본인 결제·환불·정산 상태 추가. 다른 참여자의 결제 정보는 비공개 | D1 |
| BP-20 픽업 | 참여자별 수령 여부 미관리 | 결제 필수 모집은 정산 몫별 수령 확인·미수령 신고. 모집 단위 픽업 완료는 유지 | D1, D8, D9 |
| 구매 정책 G2·G9 | 요청 금액 직접 입력, 0~1,000,000 | 결제 필수 모집은 요청 금액 ≤ 결제 금액 | D6 |
| 구매 정책 7장 구매 시트 | 전체 참여자 기준 응답·집계 | 결제 필수 모집은 구매 대상 기준 집계, `excludedParticipants` 분리, 필드 추가 | D17 |
| 구매 정책 8장 확정 | 확정 시 자동 0원 저장 | 결제 필수 모집은 같은 트랜잭션에서 차액 환불 예약과 정산 대기 생성 | D7, D20 |
| 권한표 | 상태별 행위 | 결제 준비·승인·취소·수령 확인·미수령 신고·재동기화 행 추가 | D1~D21 |
| README | "결제, 송금, 정산은 구현하지 않습니다" | 테스트 결제·모의 정산 범위로 갱신 | D1 |
| 신규 `docs/policies/payment-policy.md` | — | 이 설계서의 확정 정책·API 계약·오류 코드를 정책 문서로 정리 | — |

`payment_required = false`인 모집에는 위 변경이 하나도 적용되지 않는다(B2).

---

## 15. 보안 및 운영상 한계

### 15.1 보안

- 시크릿 키는 환경 변수 `MIRI_TOSS_SECRET_KEY`로만 주입, `.env.example`에는 이름만. 기동 시 `test_sk` 접두가 아니면 기동 실패(라이브 키 차단). 키와 `Authorization` 헤더를 로그·예외·응답에 남기지 않는다.
- 클라이언트 키는 테스트 키만, 저장소 미포함.
- 금액 3중 비교와 주문 지문, 시도 소유권 확인(다른 회원 `orderId`는 404), 계정 일치 헤더, CSRF.
- PG에 회원 ID·이메일 미전송(`ANONYMOUS`, 랜덤 `orderId`). 카드 정보·토스 `secret` 미저장.

### 15.2 운영상 한계

- 정산 완료는 DB 상태일 뿐 실제 지급이 아니다.
- 스케줄러·자동 폴링이 없어 미확정 승인·미완료 환불은 화면 진입이나 재동기화 요청 전까지 남는다. 토스 장애 동안 미확정 승인이 있으면 구매 시작이 계속 막힌다.
- 확정·취소 요청 안에서 환불을 순차 호출하므로 최악의 경우 건당 60초까지 응답이 늦어질 수 있다.
- 수령 확인을 하지 않는 참여자 몫은 정산 대기로 남는다.
- 미수령 보류와 환불 실패 보류를 해결하는 운영자 기능이 없다.
- 담당자 잠적(D10), 허위 수령 확인, 허위 미수령 신고는 검증하지 않는다(MVP §10 유지).
- 웹훅이 없어 토스 측에서만 일어난 변화(상점관리자 직접 취소)는 반영되지 않는다.
- 단일 인스턴스 기준. 테스트 API 분당 100건 제한.
- PoC는 결제창 안의 간편결제로만 실행했다. 카드번호 직접 입력 결제, 실제 failUrl 리다이렉트(카드 거절·모바일), 승인 전 조회(`IN_PROGRESS`), 승인 기한 경과 응답은 실호출로 확인하지 않았다(19장). 해당 분기는 문서 기준으로 구현하고 Fake·장애 주입 테스트로만 검증한다.
- 테스트 환경은 100원 미만 결제를 막지 않았다. 라이브 환경의 최소 금액·부분 취소 정책은 다를 수 있다.

---

## 16. 출처

조회일 2026.12.07.

| 문서 | URL | 확인 내용 |
|---|---|---|
| 결제 흐름 | https://docs.tosspayments.com/guides/v2/get-started/payment-flow | 요청·인증·승인, 10분 기한 |
| 결제위젯 연동 | https://docs.tosspayments.com/guides/v2/payment-widget/integration | 금액 저장·비교, 키 |
| 환경 | https://docs.tosspayments.com/guides/v2/get-started/environment | 테스트 환경, 분당 100건, `TossPayments-Test-Code` |
| API 레퍼런스 | https://docs.tosspayments.com/reference | 승인·조회·취소, Payment 객체, `isPartialCancelable`, `balanceAmount`, `cancels[]` |
| 인증·멱등키 | https://docs.tosspayments.com/reference/using-api/authorization | Basic 인증, `Idempotency-Key`, 타임아웃 뒤 재전송 |
| 타임아웃 | https://docs.tosspayments.com/resources/glossary/timeout | 결제 관련 API Read Timeout 60초 |
| 오류 코드 | https://docs.tosspayments.com/reference/error-codes | 승인·취소 오류 |
| 웹훅 | https://docs.tosspayments.com/reference/using-api/webhook-events , https://docs.tosspayments.com/guides/v2/webhook | 공개 URL, 재전송 |
| JS SDK v2 | https://docs.tosspayments.com/sdk/v2/js , /sdk/v2/js/payment , /sdk/v2/js/payment-window | `payment()`, `widgets()`, `orderId`·`orderName` 규칙 |
| 지급대행 | https://docs.tosspayments.com/guides/v2/payouts , https://docs.tosspayments.com/reference/additional | 계약·암호화·테스트 제약 |
| 테스트 방법(공식 블로그) | https://docs.tosspayments.com/blog/how-to-test-toss-payments | 테스트 카드 없음, 실패 재현 |
| 공식 샘플 | https://github.com/tosspayments/tosspayments-sample (`express-javascript/server.js`, `public/payment/checkout.html`, `public/payment/success.html`, `public/fail.html`) | 승인 URL, 스크립트, localhost 구조, 실패 쿼리 |
| npm 레지스트리 | `npm view @tosspayments/tosspayments-sdk` | 패키지, latest 2.10.0 |
| 공개 엔드포인트 | `https://api.tosspayments.com/v1/payments/orders/{id}`(키 없이 403), `https://js.tosspayments.com/v2/standard`(200) | U1·U2 |
| 참고 블로그(비공식) | https://jaehee1007.tistory.com/158 | 본문을 가져오지 못해 반영하지 않음 |

공식 샘플은 금액 비교를 TODO로 남겨 두고 CARD 분기에 `break`가 없으므로 그대로 복사하지 않는다.

---

## 17. Task 9 전용 worktree·브랜치 준비 계획 (실행 전 승인 필요)

### 17.1 현재 상태 (2026.12.07 확인)

| 항목 | 상태 |
|---|---|
| 기본 checkout | `.`, `feat/backend-purchase`(main보다 뒤처짐). 미추적 `docs/design/payment-design.md`(이 문서), `docs/erd.html`(Task 9와 무관, 건드리지 않음) |
| 기존 worktree | `p-project-activity`, `p-project-receipt-analysis`, `p-project-frontend-api` 등 16개. 형제 폴더 `../p-project-<작업명>` 관례 |
| 원격 | `origin/main` = `5a45abb` |
| 브랜치 규칙 | README: `main`에서 직접 작업 금지, 최신 `main`에서 `feat/*` 생성, force push·공유 이력 재작성 금지 |

### 17.2 준비 절차

| 순서 | 작업 | 명령(PowerShell, 실행은 승인 후) |
|---|---|---|
| 1 | 원격 최신화 | `git -C . fetch origin --prune` |
| 2 | 최신 main 확인 | `git -C . log --oneline -5 origin/main` |
| 3 | 백엔드 worktree·브랜치 생성(원격 추적 없이) | `git -C . worktree add --no-track -b feat/backend-payment ../p-project-payment origin/main` |
| 4 | 설계서 이동 | 기본 checkout의 미추적 `docs/design/payment-design.md`를 새 worktree의 같은 경로로 복사하고 내용 일치를 확인. 원본 삭제는 그때 사용자 확인 후(미추적 파일 삭제는 복구 불가) |
| 5 | 기준선 테스트 | `cd ../p-project-payment/backend` 후 `.\gradlew.bat test`(Docker Desktop 실행 필요, Testcontainers). 착수 전 main 상태의 통과 여부를 기록 |
| 6 | 프론트 worktree | 9-F1 착수 시점의 최신 `origin/main`에서 `feat/frontend-payment`, 폴더 `../p-project-payment-frontend`. 지금 만들지 않는다 |

### 17.3 운영 규칙

- 커밋·push·PR은 사용자 지시가 있을 때만 한다. 첫 커밋 후보: `docs(payment): Task 9 결제·모의 정산 설계서 추가`, 이어서 9-1 `docs(payment): 결제 정책 확정 사항을 정책 문서에 반영`.
- Task 8이 먼저 main에 병합되면 push 전에는 리베이스, push 후에는 `main`을 병합해 따라간다(공유 이력 재작성 금지). 마이그레이션 번호는 6.4 R2에 따라 병합 직전에 확정한다.
- 브랜치 마이그레이션은 Testcontainers에만 적용하고 개발 DB(Docker Compose MySQL)에는 적용하지 않는다(6.4 R3).
- PoC 파일(18장)은 저장소 밖 폴더에 둔다.
- worktree 정리(`git worktree remove`)는 병합 후 사용자 지시로 한다.

---

## 18. Task 9-0 PoC 실행 절차

PoC는 사용자가 직접 실행한다. Claude는 테스트 키를 입력하거나 다룰 수 없으므로, 결과(키 값을 지운 응답 필드)를 공유하면 판정을 돕는다.

### 18.1 사용자가 준비할 것

| # | 준비물 | 방법 | 주의 |
|---|---|---|---|
| 1 | 토스페이먼츠 개발자센터 계정 | https://developers.tosspayments.com 에서 이메일로 가입. 가입하면 테스트 상점과 테스트 키가 발급된다 [공식] | 사업자 정보·계약은 필요 없다 |
| 2 | **API 개별 연동 키**의 테스트 클라이언트 키(`test_ck_…`)와 테스트 시크릿 키(`test_sk_…`) | 개발자센터 → API 키 메뉴. 결제위젯 키(`test_gck_`/`test_gsk_`)가 아니다(D11) | `live_` 키는 절대 사용 금지. 키를 채팅·문서·저장소에 붙여 넣지 않는다 |
| 3 | 결제창에서 입력할 카드 | 토스는 국내 테스트 카드번호를 제공하지 않으며 테스트 환경에서는 실제 카드를 입력해도 출금되지 않는다 [공식 블로그]. 신용카드 사용 권장(부분 취소 확인용) | 카드사 앱 인증 알림이 올 수 있다. 실제 출금이 없는지 PoC 후 카드 내역으로 한 번 확인 |
| 4 | 로컬 도구 | Python 3.12(설치 확인), Windows PowerShell 5.1 | 5173 포트를 쓰는 Vite 개발 서버는 PoC 동안 끈다 |
| 5 | PoC 폴더 | 저장소 밖, 예: `../../miri-toss-poc` | 저장소 안에 만들지 않는다 |
| 6 | 결과 확인 화면 | 개발자센터의 테스트 결제내역 | — |

구현 단계(9-2 이후)에서 쓸 설정. 이름만 미리 정하며 값은 각자 로컬에만 둔다.

| 변수 | 위치 | 값 |
|---|---|---|
| `MIRI_PAYMENT_ENABLED` | 백엔드 실행 환경변수 | `true`(시연), 테스트 기본 false |
| `MIRI_PAYMENT_PROVIDER` | 백엔드 실행 환경변수 | `toss` 또는 `fake` |
| `MIRI_TOSS_SECRET_KEY` | 백엔드 실행 환경변수(IDE 실행 구성 또는 셸) | `test_sk_…`. `test_sk_`가 아니면 기동 실패 |
| `VITE_TOSS_CLIENT_KEY` | `frontend/.env.local`(루트 `.gitignore`의 `.env.*`·`*.local`로 제외됨) | `test_ck_…` |
| `VITE_PAYMENT_PROVIDER` | `frontend/.env.local` | `toss` 또는 `fake` |
| 시연 계정 | 로컬 MIRI 회원가입 | 담당자 1, 참여자 3(A·B·C). 9-5에서 준비 |

`backend/.env.example`에는 9-2에서 변수 이름과 설명만 추가한다.

### 18.2 PoC 파일 (저장소 밖 폴더에 저장)

`checkout.html`: 클라이언트 키는 화면 입력란에 붙여 넣고 파일에 저장하지 않는다.

```html
<!doctype html>
<meta charset="utf-8">
<title>MIRI Toss PoC</title>
<script src="https://js.tosspayments.com/v2/standard"></script>
<p>테스트 결제 PoC · 실제 돈이 나가지 않습니다</p>
<input id="ck" placeholder="test_ck_ 테스트 클라이언트 키" size="60">
<input id="amount" type="number" value="10000">
<button id="pay">카드 결제</button>
<pre id="log"></pre>
<script>
  document.getElementById('pay').onclick = async () => {
    const clientKey = document.getElementById('ck').value.trim();
    if (!clientKey.startsWith('test_ck_')) { alert('test_ck_ 키만 사용'); return; }
    const value = Number(document.getElementById('amount').value);
    const orderId = 'miri-poc-' + crypto.randomUUID().replaceAll('-', '').slice(0, 20);
    document.getElementById('log').textContent = 'orderId=' + orderId;
    const payment = TossPayments(clientKey).payment({ customerKey: TossPayments.ANONYMOUS });
    try {
      await payment.requestPayment({
        method: 'CARD',
        amount: { currency: 'KRW', value },
        orderId,
        orderName: 'MIRI PoC 커피',
        successUrl: location.origin + '/success.html',
        failUrl: location.origin + '/fail.html',
        card: { useEscrow: false, flowMode: 'DEFAULT', useCardPoint: false, useAppCardOnly: false },
      });
    } catch (e) {
      document.getElementById('log').textContent += '\n요청 오류: ' + (e.code || '') + ' ' + (e.message || e);
    }
  };
</script>
```

`success.html`: 승인을 호출하지 않고 쿼리만 보여 준다(승인은 18.3의 PowerShell로).

```html
<!doctype html>
<meta charset="utf-8">
<title>PoC 성공 리다이렉트</title>
<pre id="q"></pre>
<script>
  const p = new URLSearchParams(location.search);
  document.getElementById('q').textContent = [
    'origin=' + location.origin, 'paymentKey=' + p.get('paymentKey'),
    'orderId=' + p.get('orderId'), 'amount=' + p.get('amount'),
    'paymentType=' + p.get('paymentType'), '10분 안에 승인하세요',
  ].join('\n');
</script>
```

`fail.html`:

```html
<!doctype html>
<meta charset="utf-8">
<title>PoC 실패 리다이렉트</title>
<pre id="q"></pre>
<script>
  document.getElementById('q').textContent = 'origin=' + location.origin + '\n' + location.search;
</script>
```

정적 서버: PoC 폴더에서 아래 명령을 실행하고 브라우저로 `http://localhost:5173/checkout.html`을 연다.

```powershell
python -m http.server 5173 --bind 127.0.0.1
```

### 18.3 서버 측 호출 (PowerShell)

새 PowerShell 창에서 시크릿 키를 **현재 세션에만** 설정한다(파일·프로필에 저장하지 않음).

```powershell
$env:TOSS_TEST_SECRET_KEY = Read-Host -Prompt 'test_sk_ 테스트 시크릿 키'
```

호출 함수(같은 창에 붙여 넣기). PowerShell 5.1은 TLS 1.2를 명시해야 한다.

```powershell
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
function Invoke-TossPoc {
  param([string]$Method, [string]$Path, $Body, [string]$IdempotencyKey, [string]$TestCode)
  $sk = $env:TOSS_TEST_SECRET_KEY
  if (-not $sk -or -not $sk.StartsWith('test_sk_')) { throw 'TOSS_TEST_SECRET_KEY가 test_sk_ 테스트 키가 아닙니다.' }
  $headers = @{ Authorization = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($sk + ':')) }
  if ($IdempotencyKey) { $headers['Idempotency-Key'] = $IdempotencyKey }
  if ($TestCode) { $headers['TossPayments-Test-Code'] = $TestCode }
  $request = @{ Method = $Method; Uri = 'https://api.tosspayments.com' + $Path; Headers = $headers; TimeoutSec = 60 }
  if ($Body) {
    $request.ContentType = 'application/json; charset=utf-8'
    $request.Body = [Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 5))
  }
  try {
    $r = Invoke-RestMethod @request
    $r | Select-Object status, orderId, totalAmount, balanceAmount, isPartialCancelable, method, approvedAt,
      @{ n = 'cancels'; e = { $_.cancels | Select-Object cancelAmount, cancelStatus, canceledAt } }
  } catch {
    'HTTP ' + [int]$_.Exception.Response.StatusCode
    $_.ErrorDetails.Message
  }
}
```

출력에서 `secret`, 카드 번호, `paymentKey` 전체는 기록하지 않는다(위 함수는 필요한 필드만 보여 준다). 결과 기록에는 `paymentKey` 끝 6자리만 적는다.

### 18.4 실행 순서

`<PK>`, `<OID>`는 `success.html`에 나온 값으로 바꾼다. 결제 A는 10,000원, 결제 B는 100원이다.

| ID | 검증 | 절차 | 기대 결과 | 대상 |
|---|---|---|---|---|
| P1 | 결제창, localhost 성공 리다이렉트(U3) | `checkout.html`에서 10,000원 카드 결제 | 토스 테스트 결제창 표시 → `http://localhost:5173/success.html?paymentKey&orderId&amount` 복귀, `amount=10000` | Must |
| P2 | 승인, `isPartialCancelable`(U8) | 10분 안에 `Invoke-TossPoc POST /v1/payments/confirm @{paymentKey='<PK>'; orderId='<OID>'; amount=10000} 'poc-confirm-a1'` | `status=DONE`, `totalAmount=10000`, `balanceAmount=10000`, `isPartialCancelable` 값 기록 | Must |
| P3 | 같은 멱등키 승인 재요청 | P2 명령을 같은 키로 다시 실행 | P2와 같은 응답(이중 승인 없음) | Must |
| P4 | 다른 키로 승인 재요청 | 키를 `'poc-confirm-a2'`로 바꿔 실행 | 오류(`ALREADY_PROCESSED_PAYMENT` 예상), 응답 형식 `{code, message}` 기록 | Should |
| P5 | 조회 | `Invoke-TossPoc GET "/v1/payments/<PK>"`, `Invoke-TossPoc GET "/v1/payments/orders/<OID>"` | 둘 다 `DONE`, 금액 일치 | Must |
| P6 | 부분 취소(U6) | `Invoke-TossPoc POST "/v1/payments/<PK>/cancel" @{cancelReason='PoC 차액 환불'; cancelAmount=1000} 'poc-cancel-a1'` | `cancels`에 1,000원 `DONE`, `balanceAmount=9000`, `status=PARTIAL_CANCELED` | Must |
| P7 | 같은 키 부분 취소 재요청 | P6를 같은 키로 다시 실행 | 같은 응답, `balanceAmount=9000` 유지(이중 취소 없음) | Must |
| P8 | 100원 미만 부분 취소(U9) | `@{cancelReason='PoC 소액'; cancelAmount=50}`, 키 `'poc-cancel-a2'` | 성공 여부와 오류 코드 기록(성공 시 잔액 8,950) | Must(결과 기록) |
| P9 | 전액 취소 | `@{cancelReason='PoC 전액'}`(금액 생략), 키 `'poc-cancel-a3'` | `status=CANCELED`, `balanceAmount=0` | Must |
| P10 | 취소된 결제 재취소 | P9 본문, 키 `'poc-cancel-a4'` | `ALREADY_CANCELED_PAYMENT` | Should |
| P11 | 실패 리다이렉트(U4) | 새 결제창을 열고 닫기 | `fail.html?code=…&message=…` 복귀, `orderId` 유무 기록 | Must |
| P12 | 최소 금액(D15, U9) | 99원으로 결제 요청 → 거부 위치(결제창 전 SDK, 결제창, 승인 API)와 코드 기록. 이어서 100원 결제 B 승인(키 `'poc-confirm-b1'`) 후 전액 취소(키 `'poc-cancel-b1'`) | 99원은 거부(`BELOW_MINIMUM_AMOUNT` 등), 100원은 승인·전액 취소 성공 | Must |
| P13 | 승인 전 조회(A10 근거) | 새 결제 C를 인증만 하고 승인 전에 `GET /v1/payments/orders/<OID>` | 상태(`IN_PROGRESS` 또는 404) 기록 | Should |
| P14 | 승인 기한 경과 | P13의 결제 C를 10분 뒤 승인 시도(키 `'poc-confirm-c1'`), 이어서 조회 | `NOT_FOUND_PAYMENT_SESSION` 등 기록, 조회 상태 기록 | Could |
| P15 | 오류 재현 헤더 | 새 결제 D 인증 후 승인에 `-TestCode 'REJECT_CARD_PAYMENT'`, 키 `'poc-confirm-d1'` | 지정 오류 응답, 형식 기록. 이후 D는 승인하지 않고 만료되게 둔다 | Should |
| P16 | 부분 취소 거부 재현 | P12의 결제 B와 별도로 결제 E(1,000원) 승인 후 취소에 `-TestCode 'NOT_ALLOWED_PARTIAL_REFUND'`, `cancelAmount=500` | 지정 오류 응답, `balanceAmount` 변화 없음(조회로 확인). 이후 E 전액 취소 | Should |

모든 결제는 PoC가 끝나면 전액 취소 상태로 남긴다(테스트 결제내역 정리).

### 18.5 결과 기록 양식

PoC 결과는 9-1에서 이 문서의 2.3절을 갱신하는 데 쓴다. 키·카드 정보는 적지 않는다.

| ID | 실행 일시 | 결과(통과/실패/기록) | 주요 응답 필드 | 비고 |
|---|---|---|---|---|
| P1 | | | origin, amount | |
| … | | | | |

### 18.6 판정 기준

| 판정 | 조건 | 다음 조치 |
|---|---|---|
| **성공** | Must P1·P2·P3·P5·P6·P7·P9·P11·P12 모두 통과, P8 결과 기록 | 9-1 → 9-2를 토스 테스트 연동으로 진행. U3·U6·U8·U9를 2.3절에 확인으로 갱신 |
| **조건부 성공 — 리다이렉트 출처** | `http://localhost:5173` 복귀만 실패하고 `http://127.0.0.1:5173` 등 다른 로컬 출처에서는 성공 | 프론트 개발 서버 출처를 그 값으로 바꾸고 진행(신규 인프라 없음). HTTPS·터널이 필요하면 사용자에게 보고 후 결정 |
| **조건부 성공 — 부분 취소** | P6 실패 또는 P2의 `isPartialCancelable = false` | 결제·전액 취소는 토스로 진행. 시연 8번을 전액 환불로 바꾸고 부분 환불 불가 보류 경로를 시연(D7 확정 설계 그대로) |
| **조건부 성공 — 소액 부분 취소** | P8만 실패 | D7 설계대로 100원 미만 차액은 환불 FAILED·정산 보류. 시연 금액은 100원 이상 차액으로 구성 |
| **실패** | 테스트 키 발급 불가, 결제창이 열리지 않음(P1), 승인 불가(P2), 조회 불가(P5), 전액 취소 불가(P9), 같은 멱등키 재요청이 이중 처리됨(P3·P7) 중 하나 | 토스 연동을 중단하고 사용자에게 보고. D12에 따라 오프라인 시연용 Fake 결제 화면을 Could에서 착수 대상으로 올릴지 결정 요청 |

판정은 사용자가 공유한 결과로 Claude가 초안을 작성하고 사용자가 확정한다.

---

## 19. Task 9-0 PoC 결과 (2026.12.08)

**판정: CONDITIONAL PASS.** 사용자가 수용하고 구현 착수를 승인했다. 추가 PoC는 하지 않는다. 원본 기록은 저장소 밖 PoC 폴더에 있고 키 원문은 기록하지 않았다.

| ID | 결과 | 요약 |
|---|---|---|
| P0 | PASS | 키 인증(없는 주문 조회 404 `NOT_FOUND_PAYMENT`) |
| P1 | PASS | localhost 복귀, 자체 쿼리 유지 |
| P2 | PASS | 승인 `DONE`, `isPartialCancelable` true, 약 0.9초 |
| P3 | PASS | 같은 멱등키 승인 재요청 → 같은 응답 |
| P4 | PASS | 다른 키 승인 재요청 → 400 `ALREADY_PROCESSED_PAYMENT` |
| P5 | PASS | paymentKey·orderId 조회 일치 |
| P6·P7 | PASS | 부분 취소 1,000원, 같은 키 재요청 이중 처리 없음 |
| P8 | PASS | 50원 부분 취소 성공 |
| P9 | PASS | 잔액 전액 취소, `balanceAmount` 0, `status`는 `PARTIAL_CANCELED` 유지 |
| P10 | PASS(코드 상이) | 잔액 0 재취소 → 403 `NOT_CANCELABLE_AMOUNT` |
| P11 | 기대와 다름 | PC에서 결제창 닫기 → SDK `USER_CANCEL` reject, failUrl 미이동 |
| P12 | 부분 | 100원 승인·취소 성공, 99원도 승인됨(테스트 환경) |
| P13·P14 | 미실행 | 선택 항목, 일정 우선 |
| P15·P16 | PASS | 오류 재현 헤더(승인 거절, 부분 취소 거부) 동작 |

설계 반영: 환불 완료는 `balanceAmount`·`cancels[]`로 검증(5.2), `ALREADY_CANCELED_PAYMENT`·`NOT_CANCELABLE_AMOUNT`는 조회로 확정(5.2), 프론트는 SDK reject와 failUrl을 모두 처리(8.5, 10장), 서버 금액 검증 100~1,000,000원 유지(4.3), 미검증 항목은 Fake·장애 주입 테스트로 검증(9.4, 15장).

---

## 20. Task 9-2 구현 결과 (2026.12.08)

| 구분 | 내용 |
|---|---|
| 게이트웨이 | `TossPaymentGateway`(RestClient, JDK HTTP 클라이언트, Connect 5초·Read 60초, `test_sk_`가 아니면 기동 실패, 키는 인증 헤더로만 사용). `FakePaymentGateway`(기본 공급자, 자동 테스트·장애 주입). 결과를 승인·확정 거절·이미 처리됨·미확정으로 나눈다 |
| API | A1 결제 준비(201), A2 승인(200 결제 완료, 202 결과 미확정), A4 내 결제 상태, A10 재동기화(승인 부분, 응답 `{paid, failed, confirming}`) |
| 트랜잭션 | Tx1(모집글 잠금·검증·CONFIRMING 선점) → PG 호출(트랜잭션 밖, 위반 시 `IllegalStateException`) → Tx2(모집글 잠금, CONFIRMING일 때만 반영). 같은 시도의 재요청과 재동기화는 저장된 멱등키만 쓴다 |
| 결과 미확정 복구 | 같은 요청 재전송(같은 멱등키) 또는 A10. A10은 선점 후 30초 지난 시도를 조회해 DONE이면 반영, 인증만 된 결제(IN_PROGRESS)·404는 같은 키로 재승인해 PG의 답대로 반영. 조회 실패·취소 등 그 밖의 상태는 미확정 유지(20.1에서 기한 경과 실패 규칙 폐기) |
| 기존 행위 제한 | `PaymentGuard`: 유효 결제가 있으면 주문 교체·철회 409, 승인 처리 중이면 구매 시작·모집 취소 409(구매 시작은 참여자 취소 미확정도). 결제 필수가 아닌 모집은 아무것도 하지 않는다 |
| 검증 | `TossPaymentGatewayTests` 24(MockRestServiceServer 계약, 읽기 타임아웃·연결 실패 장애 주입, 키 검증·마스킹), `PaymentApiTests` 16(HTTP 계약), `PaymentRecoveryAndConcurrencyTests` 11(응답 유실·타임아웃·승인 기한·조회 장애·승인과 구매 시작·모집 취소 경쟁·결제 비활성 회귀). 전체 백엔드 1,192건 통과. 실제 토스 API 호출 없음 |

**9-3 선행 조건·주의:**
- 9-2 상태에서는 결제 필수 모집의 구매 시작이 미결제 참여자를 아직 제외하지 않고(`NO_PAID_PARTICIPANTS` 없음), 모집 취소가 결제 완료 건을 환불하지 않는다. 9-3 완료 전에는 결제 필수 모집으로 시연하지 않는다.
- 게이트웨이에 취소 API(전액·부분, `balanceAmount`·`cancels[]` 완료 판정)를 추가해야 한다.
- 모집 취소 이후 기존 참여자 취소가 확정 실패해 환불 가능 잔액이 다시 생기는 경우를 9-3에서 반드시 처리·검증한다.
- PG가 저장 금액과 다른 금액으로 승인했다고 답하면 결제 완료로 단정하지 않고 CONFIRMING으로 남긴다(정상 동작에서는 발생하지 않음). 이 경우 자동 정리 경로가 없다.
- 9-3의 모든 환불 호출(A5, 확정 차액 환불, 모집 취소 환불, A10 환불 재동기화)은 20.1의 공급자 일치 규칙을 따른다: 결제에 저장된 공급자와 현재 공급자가 다르면 PG를 호출하지 않고 503 `PAYMENT_PROVIDER_UNAVAILABLE`, 결제·환불 상태는 바꾸지 않는다. 구매 확정·모집 취소처럼 환불을 함께 일으키는 기존 API에서 이 경우를 어떻게 다룰지(요청 전체 제한 여부)는 9-3 설계에서 정한다.

### 20.1 Task 9-2 독립 검증 결함 수정 (2026.12.08)

Codex 독립 검증 FAIL(결함 2건, 비차단 2건)을 반영했다.

| 결함 | 원인 | 수정 |
|---|---|---|
| 1. 승인 재요청과 만료 재동기화의 경쟁 | A10이 `confirm_started_at` 후 10분이 지나면 PG 조회 결과(IN_PROGRESS·404)만 보고 FAILED(`CONFIRM_WINDOW_EXPIRED`)를 확정했다. 같은 시각 A2 재요청이 같은 멱등키로 PG 승인을 받으면 Tx2는 이미 FAILED라 반영하지 못했고, 응답은 200(미결제 상태)이었다 | 서버 시각 기준 실패 확정을 없앴다. IN_PROGRESS·404면 기한과 관계없이 저장된 멱등키로 재승인하고 PG의 답만 반영한다. 시도당 멱등키가 하나라 PG는 두 경로에 같은 결과 또는 `IDEMPOTENT_REQUEST_PROCESSING`(미확정)을 준다. A2 응답은 반영 후 저장 상태를 따른다(PAID 200, CONFIRMING 202, FAILED 409 `PAYMENT_REJECTED`/`PAYMENT_FAILED`). Tx2가 이미 FAILED인데 PG 승인을 받는 경우는 구조상 생기지 않으며, 생기면 오류 로그를 남긴다 |
| 2. 결제 공급자 불일치 | 승인·재동기화가 시도에 저장된 `provider`를 보지 않고 현재 게이트웨이를 호출해, Fake 응답으로 TOSS 시도를 PAID로 만들 수 있었다 | A2의 READY·CONFIRMING 선점, A10 대상 선정, Tx2 반영 지점에서 저장 공급자와 현재 공급자를 비교한다. 다르면 PG를 부르지 않고 503 `PAYMENT_PROVIDER_UNAVAILABLE`, 상태는 그대로. 이미 PAID인 시도의 A2 재요청은 PG를 부르지 않으므로 현재 상태를 돌려준다 |
| 비차단: 철회한 참여자의 A4 | 시도 이력이 있으면 철회 후에도 A4·A10이 상태를 돌려줬다(설계 7.1은 미참여 404) | 참여 행이 없으면 404 `PARTICIPATION_NOT_FOUND`. 철회는 유효 결제가 없을 때만 가능하므로 잃는 정보는 READY·FAILED 이력뿐이다 |
| 비차단: 409 응답의 확인 중 인원 | 구매 시작·모집 취소 409에 인원 수가 없었다(설계 9.4·9.6) | 공통 오류 응답 형식(`code`, `message`)은 그대로 두고 `message`에 인원 수를 넣는다. `BusinessException`에 응답 문구 대체 생성자를 추가했다. 구조화된 `confirmingCount`는 A6(9-3)에서 제공한다 |

검증: Fake 공급자에 같은 멱등키 요청 처리 중 응답을 추가했다. 결함 재현 테스트는 수정 전 코드에서 실패하고(경쟁·공급자·철회·인원 수 8건) 수정 후 통과한다. 추가 테스트: 기한 경과 후 PG 승인 시 PAID, 기한 경과 후 PG 확정 거절 시 FAILED, 조회 404 시 같은 키 재승인, A2 재요청 중 A10(재현), A10 재승인 중 A2(202), Tx2 반영 실패 후 같은 키 재요청 복구, READY·CONFIRMING 공급자 불일치(A2·A10), HTTP 503·404·409 문구.

## 21. Task 9-3 구현 결과 (2026.12.08)

선행 수정(9-2 재검증 비차단 P2): A2의 HTTP 상태와 응답 본문을 반영과 같은 트랜잭션(모집글 잠금)에서 만든다. A10은 대상 선정 뒤 다른 요청이 확정한 결제를 실제 상태로 집계한다. 두 경쟁 모두 결정적 재현 테스트가 수정 전 실패·수정 후 통과한다.

| 구분 | 내용 |
|---|---|
| 게이트웨이 | `cancel(paymentKey, amount, reason, 멱등키)`, `findByPaymentKey`. 응답의 `balanceAmount`·`cancels[]`(거래 키·금액·상태·시각)를 그대로 넘기고 완료 판정은 서비스가 한다. `ALREADY_CANCELED_PAYMENT`·`NOT_CANCELABLE_AMOUNT`·`IDEMPOTENT_REQUEST_PROCESSING`·5xx·네트워크 오류는 결과 미확정, 그 밖 4xx는 확정 오류. Fake는 잔액·취소 이력, 같은 키 첫 응답 반환, 응답 유실·타임아웃·거절, 부분 취소 가능 여부, PoC P9의 `PARTIAL_CANCELED`를 재현한다 |
| 환불 실행 (`RefundService`) | 예약은 호출한 쪽 트랜잭션에서 커밋. 환불마다 읽기 Tx → 트랜잭션 밖 PG 호출(저장된 멱등키) → 그 행과 결제 누계·정산만 바꾸는 반영 Tx(모집글 잠금, PENDING일 때만). 한 환불의 실패가 다른 환불의 완료를 되돌리지 않는다 |
| 완료 판정 (5.2) | 응답의 취소 이력에 DB에 없는 이 금액의 DONE 건이 있고 잔액 = 결제 − (DB 완료 합계 + 이 금액)이면 DONE. 아니거나 미확정이면 결제 조회: 완료 합계·잔액이 "DB + 이 금액"과 맞으면 DONE, "DB"(요청 전) 그대로면 PENDING 유지, 그 밖은 `BALANCE_MISMATCH` 기록 후 PENDING 유지. FAILED는 확정 오류 응답에서만 |
| A5 참여자 결제 취소 | OPEN·CLOSED, 비담당, 승인 처리 중 아님, PAID 유효 결제. 진행 중 취소가 있으면 같은 행 재요청, 확정 실패 뒤에는 새 행. 응답은 A4(200) |
| 구매 시작 (D4) | 결제 필수 모집은 결제를 마친 비담당 참여자가 없으면 409 `NO_PAID_PARTICIPANTS`(9-4 선행 수정: 담당자만 있어도 같다. 결제 필수가 아닌 모집은 기존 `NO_OTHER_PARTICIPANTS`). 시작 시 미결제자 품목을 실제 수량 0·"결제 미완료"로 기록 |
| 구매 시트 (D17) | `participants` 구매 대상만(담당자 포함), `excludedParticipants`(사유 `UNPAID`), `targetParticipantCount`, 수량 합계·확정 조건·전달할 음료 없음은 대상 기준. 참여자에 `paidAmount`(결제 금액), `partialCancelable`. 제외자 품목 수정 409 `PARTICIPATION_NOT_PAID`, 일괄 반영은 제외자를 건너뛰고 예외 결과 확인에서도 뺀다. 결제 필수가 아니면 기존과 같다 |
| 요청 금액 상한 (D6) | 요청 금액 > 결제 금액(환불 예약 전 금액)이면 409 `REQUESTED_AMOUNT_EXCEEDS_PAID` |
| 구매 확정 (D7·D20) | 확정 조건은 구매 대상만으로 평가. 상태 변경 전 공급자 확인(503). 같은 Tx에서 참여자마다 요청 0이면 전액 환불(정산 없음), 요청 = 결제면 정산 대기만, 그 사이는 차액 환불 + 정산 대기. 부분 취소 불가면 PG 미호출 FAILED(`NOT_PARTIAL_CANCELABLE`) + 정산 보류(`REFUND_INCOMPLETE`). 커밋 후 환불 실행, 환불 결과와 관계없이 확정 유지. 환불 확정 실패 시 그 정산만 보류 |
| 모집 취소 (9.5.7) | 상태 변경 전 공급자 확인(503). 같은 Tx에서 유효 결제마다 남은 금액 `RECRUITMENT_CANCELLED` 예약(진행 중인 참여자 취소가 있는 결제는 남은 금액 0이라 만들지 않음), 커밋 후 실행 |
| 잔액 재발생 (필수 검증) | 모집 취소 뒤 참여자 취소가 확정 실패하면 반영 Tx에서 남은 잔액의 `RECRUITMENT_CANCELLED`를 바로 예약하고 이어서 실행한다. 같은 사유의 진행 중·완료 환불이 있거나 진행 중 환불이 있으면 만들지 않아 이중 환불이 없다 |
| A10 (환불) | 범위 안의 PENDING 환불을 같은 멱등키로 재요청. 취소된 모집은 잔액이 다시 생긴 PAID 결제(이전 모집 취소 환불 확정 실패 포함)에 새 모집 취소 환불을 예약해 실행. 공급자 불일치가 하나라도 있으면 아무것도 바꾸거나 호출하지 않고 503 |
| A6 | 담당자만(403), 결제 필수(409). 행: 상태·금액·환불·환불 실패·부분 취소 가능·정산 상태·금액·보류 사유. 합계: `paidTotal`, `refundTotal`, `refundPendingTotal`, `waitingTotal`, `onHoldTotal`, `releasedTotal`, `confirmingCount`. 구매 시작 전에는 현재 결제 상태로 나눈다 |
| A4 추가 | `refundFailed`(보이는 결제의 가장 최근 환불이 FAILED), `settlement`(상태·금액·보류 사유) |
| 검증 | `PaymentRefundAndPurchaseTests` 22(필수 시나리오 13개 전부, 매 테스트 후 I1·I2 환불 누계 불변식과 PG 취소의 트랜잭션 밖 호출 확인), `PaymentApiTests` +3(A5·A6·D17 HTTP), `TossPaymentGatewayTests` +10(취소·결제 키 조회 계약), `PaymentRecoveryAndConcurrencyTests` +2(P2). 전체 백엔드 1,239건 통과(2026.12.09). 실제 토스 API 호출 없음 |

**9-3에서 정한 세부 사항(설계서에 명시가 없던 것, 검토 요청):**
1. A5는 환불이 처리 중이거나 확정 실패해도 200과 A4 본문으로 응답한다(설계 7.1 "응답은 A4"). 실패는 `refundFailed`로 보인다.
2. 확정 실패한 모집 취소 환불은 A10이 새 환불 행(새 멱등키)으로 다시 요청한다. 같은 사유의 진행 중·완료 환불이 없을 때만이며, 결정적 오류는 A10을 부를 때마다 다시 실패할 수 있다. 확정 차액 환불의 실패는 다시 요청하지 않는다(`REFUND_INCOMPLETE` 보류 유지, 해제 경로 없음).
3. 구매 확정·모집 취소의 공급자 불일치는 요청 전체를 상태 변경 전에 503으로 제한한다(구매 확정은 구매 대상의 모든 결제, 모집 취소는 남은 금액이나 진행 중 환불이 있는 결제 기준).
4. 환불 재동기화에는 승인의 30초 유예를 두지 않는다. 같은 멱등키라 진행 중 요청과 겹쳐도 PG는 한 번만 처리하고 반영은 PENDING 조건부다.
5. A10 응답에 환불 건수 3개를 추가했다(승인 3개는 그대로).

**남은 위험:**
- 환불은 요청 안에서 순차 실행하므로 PG 지연 시 구매 확정·모집 취소 응답이 건당 최대 60초 늦어질 수 있다(15장).
- `NOT_CANCELABLE_AMOUNT`처럼 결과 미확정으로 분류된 응답이 계속되고 조회도 요청 전 상태면 PENDING이 남아 구매 시작(참여자 취소인 경우)이 막힐 수 있다. 설계상 잔액 불일치만으로 실패를 확정하지 않기 때문이며 운영 확인이 필요하다.
- 취소 응답 형태(`cancels[]`·`balanceAmount`)는 PoC 실측 응답을 기준으로 MockRestServiceServer와 Fake로만 검증했다. 새 백엔드로 실제 토스 테스트 환경의 취소는 아직 호출하지 않았다(9-5 수동 확인 대상).
- 같은 결제에 진행 중 환불이 동시에 두 건 생기지 않는다는 가정(참여자 취소 진행 중에는 구매 시작 불가, 모집 취소는 남은 금액만 예약)에 완료 판정이 기대고 있다.

**9-4 선행 조건:**
- A7 수령 확인(`Settlement.confirmReceipt`), A8 미수령 신고(`reportNonReceipt`)와 그 API·권한(PURCHASE_CONFIRMED·COMPLETED, 본인 정산 몫)을 구현한다. 환불 완료 반영 시 `onRefundStateChanged`는 이미 호출되므로 수령 확인 후 환불이 끝나면 RELEASED가 된다.
- 정산이 생긴 뒤 새 환불을 만들지 않는다는 규칙을 서비스에서 유지한다(현재 확정 이후 환불 생성 경로는 확정 Tx뿐).
- `REFUND_INCOMPLETE` 보류는 해제 경로가 없다(운영자 기능 제외). 화면 문구로 안내한다.
- 9-5 프론트: 구매 시트의 `excludedParticipants`·`paidAmount`·`partialCancelable`, A5 버튼과 상태 표시, A6 현황, 409 `PAYMENT_*`·503 처리, 실제 토스 테스트 환경에서 승인·취소 1회 수동 확인.

## 22. Task 9-4 구현 결과 (2026.12.09)

선행 수정: 결제 필수 모집은 담당자만 있어도 구매 시작이 409 `NO_PAID_PARTICIPANTS`다(결제 필수가 아니면 기존 `NO_OTHER_PARTICIPANTS`). 7.1 A10 응답 예시를 환불 건수를 포함한 계약으로 고쳤다.

| 구분 | 내용 |
|---|---|
| A7 수령 확인 | `POST /api/recruitments/{id}/participations/me/pickup-confirmation`, 본문 없음. 모집글 행 잠금 → 논리 상태 PURCHASE_CONFIRMED·COMPLETED → 본인 정산 몫 → `Settlement.confirmReceipt`. 응답 A4(200) |
| A8 미수령 신고 | `POST .../participations/me/pickup-issue` `{"reason": "..."}`. 사유 검사(400) → 잠금 → 상태 → 본인 몫 → `reportNonReceipt`. 그 몫만 NON_RECEIPT 보류, 환불·분쟁 처리 없음. 응답 A4(200) |
| 최초·중복 구분 | 수령 시각은 최초 확인 때 한 번만 기록한다. 이미 기록돼 있으면 409 `PICKUP_ALREADY_CONFIRMED`이며 상태·시각·보류를 바꾸지 않는다. 모집글 행 잠금으로 직렬화돼 동시 두 요청 중 하나만 성공한다 |
| 정산 완료 | RELEASED = 수령 확인 AND 필요한 환불(결제 − 정산) 완료 누계 일치 AND 진행 중 환불 없음. 수령 확인과 환불 완료 반영(`RefundService.apply`)은 같은 모집글 행 잠금 아래에서 일어나므로 나중에 온 쪽이 완료시킨다 |
| 환불 미완료·실패 | 환불 PENDING이면 수령 확인 후에도 WAITING. 환불 FAILED(REFUND_INCOMPLETE)는 수령 시각만 기록하고 보류 유지(해제 경로 없음). 이 상태에서 A8은 409 |
| 모집 완료와 구분 | 담당자의 `POST /complete`(모집 단위 픽업 완료)는 정산·수령 시각을 바꾸지 않는다. 완료 뒤에도 참여자가 A7을 할 수 있다 |
| 환불 생성 제한 | A7·A8은 환불을 만들거나 바꾸지 않는다. 정산이 생긴 뒤 새 환불은 여전히 확정 트랜잭션의 차액 환불뿐이다 |
| A4 | `settlement`: `status`, `amount`, `holdReason`, `receivedAt`, `issueReason`(본인 사유) |
| A6 | 행에 `receivedAt`(신고 사유는 응답하지 않음), 합계에 `receiptPendingCount`(정산 몫이 있고 수령 미확인 인원) |
| 검증 | `PickupSettlementTests` 14(완료 전이 3경로, REFUND_INCOMPLETE 수령, 중복·동시 수령, 신고 후 수령, 사유 규칙, A7/A8 동시, 환불 완료와 수령 확인 경쟁, 권한·상태, 모집 완료 구분, 매 테스트 I5 불변식), `PaymentApiTests` +1(HTTP), `PaymentRefundAndPurchaseTests` +1(선행 수정), 도메인 테스트 중복 코드 갱신. 영향 범위 `payment.*`·`purchase.*`·`OpenApiDocsTests` 419건 통과. 전체 백엔드는 Task 9 통합 검증 때 실행 |

**9-4에서 정한 사항(검토 요청):**
1. 중복 수령 확인 전용 오류 코드 `PICKUP_ALREADY_CONFIRMED`(409)를 추가했다(설계 표는 `SETTLEMENT_NOT_ACTIONABLE`). 최초 확인과 재요청을 Task 10과 프론트가 구분하기 위해서다.
2. `REFUND_INCOMPLETE`에서 A7을 허용(수령 시각 기록, 보류 유지)한다. 설계 본문과 9-1 도메인 동작을 표에 반영한 것이며 표와 본문의 불일치를 해소했다.
3. A8은 환불 실패 보류 중에는 409다. 보류 사유가 하나뿐이라 신고로 `REFUND_INCOMPLETE`를 덮어쓰지 않기 위해서다.
4. A6에는 참여자의 미수령 신고 사유를 넣지 않았다(설계 A6 필드 목록에 없음). 담당자가 사유를 봐야 하면 추가 결정이 필요하다.

**Task 10 연계:** 최초 수령 저장은 `PaymentService.confirmPickup` 트랜잭션 안의 `settlement.confirmReceipt(now)` 직후다(주석으로 표시). 같은 트랜잭션에서 포인트 확정·적립을 호출하면 수령과 포인트가 함께 커밋·롤백된다. 중복 요청은 그 전에 409로 끝나므로 적립이 두 번 일어나지 않는다. 잠금 순서는 모집글 행 → (Task 10) 포인트 계정 행으로 Task 10 설계 §8과 맞다. 픽업 실적은 `settlement.received_at IS NOT NULL`로 셀 수 있고, `REFUND_INCOMPLETE`에서도 기록되므로 환불 상태와 독립이다.

**9-F 프론트 연동 계약:** 결제 필수 모집 상세에서 A4의 `settlement`가 있고 `receivedAt`이 없으면 "받았어요"(A7)·"받지 못했어요"(A8) 버튼을 보인다. A8은 `holdReason`이 없을 때만. 409 `PICKUP_ALREADY_CONFIRMED`는 A4를 다시 읽어 완료 표시로 바꾼다. `settlement.status`·`holdReason`으로 "정산 대기"·"정산 보류(미수령 신고/환불 실패)"·"모의 정산 완료"를 표시하고 "모의 정산 · 실제 지급 없음"을 함께 쓴다. 담당자 화면은 A6 `receiptPendingCount`로 "수령 확인 대기 N명", 행의 `receivedAt`으로 참여자별 확인 여부를 보인다.

**남은 위험:** A7·A8 HTTP 동작은 MockMvc로, 동시성은 서비스 계층 스레드 경쟁으로 검증했다(잠금 순서를 고정한 결정적 재현은 아님). 전체 백엔드 테스트는 실행하지 않았다(공통 설정·스키마 변경 없음, `ErrorCode`에 항목 하나 추가).

