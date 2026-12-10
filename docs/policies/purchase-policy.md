# MIRI 구매 정책

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (G1~G11 권장안과 보완 사항 5개 승인 2026.11.28, 구현 규칙 I1~I9 승인 2026.11.28). 구매 시작, 실제 구매 수량·사유, 정상 구매 일괄 반영, PURCHASING 취소, 담당자 구매 시트는 Task 6-2a, 금액 입력, 구매 확정, 픽업 완료, 참여자 구매 결과 공개는 Task 6-2b에서 구현. 6-2b 구현 규칙 J1~J5 승인 2026.11.28. Task 6-3 검증 결함 수정 반영 |
| 대상 | 구매 시작부터 픽업 완료까지의 상태 전이, 실제 구매 수량과 미구매 사유, 요청 금액, 구매 확정 조건 |
| 관련 문서 | [구매 DB 설계](../design/database/purchase-schema.md), [참여·주문 정책](order-policy.md), [모집 정책](recruitment-policy.md), [요구사항 정의서](../spec/REQUIREMENTS.md) PUR·PAY·BP-07·BP-10·BP-11·BP-15~17, [권한표](../spec/PERMISSION_MATRIX.md) 3·4·5·9.3·12·14·15·18장 |

**(기존)** 은 요구사항·권한표·논리 설계에서 이미 확정된 내용이다. **(Gn)** 은 Task 6-1의 결정이고, **(보완 n)** 은 승인 시 추가된 보완 사항이다. **(구현 규칙)** 은 구현하면서 정한 세부 규칙이다(11장). 6-2a의 I1~I9와 6-2b의 J1~J5 모두 승인됐다.

## 1. 범위 (G1)

Task 6은 구매 시작, 실제 구매 수량·사유, 정상 구매 일괄 반영, 요청 금액, 구매 확정, PURCHASING 취소, 픽업 완료까지다. 공지, 내 활동, 마감 이후 복귀 시각 변경은 Task 7이다. OCR과 AI 분석(확인 경로, 분석 활용 여부)은 2차 마일스톤이며 1차 MVP는 수동 확인만 있다.

| 단계 | 범위 |
|---|---|
| 6-2a | V6과 제약 테스트, 엔티티 확장, 구매 시작, 수량·사유 저장, 일괄 반영, PURCHASING 취소, 담당자 구매 시트 조회 |
| 6-2b | 금액 입력(자동 0원, 재확인 해제), 구매 확정, 픽업 완료, 참여자 구매 결과 공개, 통합 흐름 테스트 |

## 2. 상태 전이 (기존)

| 현재 논리 상태 | 행위 | 다음 상태 | 조건 | 구현 |
|---|---|---|---|---|
| CLOSED | 구매 시작 | PURCHASING | 담당자 외 참여자 1명 이상 (BP-08) | 6-2a |
| PURCHASING | 취소 | CANCELLED | 1 이상 기록된 품목 없음, 실제 미구매 확인, 사유 (BP-07) | 6-2a |
| PURCHASING | 구매 확정 | PURCHASE_CONFIRMED | 8장의 확정 조건 | 6-2b |
| PURCHASE_CONFIRMED | 픽업 완료 | COMPLETED | 담당자의 종료 행위 | 6-2b |

- 모든 쓰기는 담당자만 한다. 비담당자는 403 `ACCESS_DENIED`, 비로그인은 401이다 **(기존)**.
- 판매 중단 카페의 모집도 구매, 확정, 픽업을 모두 할 수 있다 **(기존, CAT-06)**.
- 마감 이후 주문 원본(메뉴, 옵션, 수량)은 바뀌지 않는다. 주문 API의 논리 상태 OPEN 검사가 보장한다 **(기존, BP-10, I6)**.
- **시각 순서 (보완 5):** `purchase_started_at ≤ confirmed_at ≤ completed_at`을 애플리케이션과 DB CHECK로 보장한다. 각 시각은 잠금 뒤에 읽은 현재 시각이다.

## 3. 구매 시작 (6-2a)

- 논리 상태가 CLOSED여야 한다. 시간 마감(저장 상태 OPEN)도 포함한다. 아니면 409 `RECRUITMENT_NOT_CLOSED`.
- 담당자 외 참여 행이 1개 이상이어야 한다. 담당자 본인 주문만 있으면 409 `NO_OTHER_PARTICIPANTS` **(기존, BP-08, PUR-08)**.
- 성공하면 `status = PURCHASING`, `purchase_started_at = 현재 시각`. 시간 마감이었으면 `closed_at = deadline_at`도 함께 저장한다 **(기존, 모집 정책 4.2)**.
- `POST /api/recruitments/{id}/purchase/start`, 본문 없음. 응답은 모집 상세(200)다.

## 4. 실제 구매 수량과 미구매 사유 (6-2a)

### 4.1 결과 (기존, BP-10, 권한표 12장)

| 결과(`result`) | 실제 수량 | 사유 |
|---|---|---|
| `UNCONFIRMED` 미확인 | NULL | 없음 |
| `PURCHASED` 정상 구매 | 주문 수량과 같음 | 없음(자동 삭제, G7) |
| `PARTIAL` 일부 구매 | 1 이상 주문 수량 미만 | 확정 시 필수 |
| `NOT_PURCHASED` 미구매 | 0 | 확정 시 필수 |

- 결과는 저장하지 않고 수량에서 계산한다. 미확인(NULL)과 0은 구분한다 **(기존, PUR-18)**.
- 실제 수량에는 요청된 메뉴·옵션과 일치하는 음료만 포함한다. 다른 메뉴로 대체하거나 혼합 구매한 기록은 받지 않는다 **(기존, BP-11, PUR-17·20)**.
- 사유 누락은 저장 시점이 아니라 확정 시점에 검사한다. 수량을 먼저 기록하고 사유를 나중에 쓸 수 있기 때문이다 **(기존, 논리 설계 4장)**.

### 4.2 저장 API (G5, 보완 3)

`PATCH /api/recruitments/{id}/purchase/items`

```json
{ "items": [ { "orderItemId": 31, "actualQuantity": 1, "shortageReason": "ICE 품절" } ] }
```

- 요청에 담긴 품목만 바꾼다. 다른 품목과 금액은 그대로다.
- **품목 단위 교체 (구현 규칙):** 요청의 각 품목은 실제 수량과 사유를 함께 정한다. `actualQuantity`는 필수다. `shortageReason`이 없거나 null이면 사유 없음으로 저장한다. 한 번 기록한 수량을 미확인(NULL)으로 되돌리는 요청은 받지 않고, 잘못 기록한 수량은 사실에 맞는 값으로 정정한다(BP-07).
- **사유 규칙 (G7):** 앞뒤 공백을 제거한 뒤 1~100자, 줄바꿈과 제어 문자 불가. 줄바꿈에는 LF·CR과 유니코드 줄 구분자(U+2028, U+2029)가 포함되며, 공백 제거 전에 검사한다(Task 6-3). 빈 문자열은 400이다(구현 규칙). 정상 구매가 되면 보낸 사유와 관계없이 사유를 지운다.
- 응답은 변경 후의 구매 시트(7장)다.

### 4.3 검증 순서

| 순서 | 검사 | 오류 |
|---|---|---|
| 1 | 인증, CSRF | 401, 403 |
| 2 | 형식: `items`, `orderItemId`, `actualQuantity` 필수, 숫자는 JSON 정수만 | 400 `INVALID_INPUT` |
| 3 | 품목 수 1~30, 같은 `orderItemId` 두 번 없음 (구현 규칙) | 400 `INVALID_INPUT` |
| 3 | 실제 수량 0 이상 | 400 `INVALID_ACTUAL_QUANTITY` |
| 3 | 사유 규칙 | 400 `INVALID_SHORTAGE_REASON` |
| 4 | 모집글 행 잠금, 존재, 담당자 | 404 `RECRUITMENT_NOT_FOUND`, 403 `ACCESS_DENIED` |
| 5 | 잠금 뒤 현재 시각으로 논리 상태 PURCHASING | 409 `PURCHASE_NOT_IN_PROGRESS` |
| 6 | 모든 품목이 이 모집의 주문 품목 | 400 `INVALID_PURCHASE_TARGET` |
| 7 | 실제 수량 ≤ 주문 수량 | 400 `INVALID_ACTUAL_QUANTITY` |

- 품목 수 상한 30은 정원 상한(R3)에서 나온다. 모집의 품목 수량 합이 30 이하이고 품목 수량이 1 이상이므로 품목은 30개를 넘지 않는다.
- 한 줄이라도 거부되면 요청 전체가 반영되지 않는다.
- 존재하지 않는 품목과 다른 모집의 품목은 구분하지 않고 400이다. 다른 모집의 존재를 알려 주지 않는다.

## 5. 정상 구매 일괄 반영 (6-2a, G6)

`POST /api/recruitments/{id}/purchase/apply-all`, 본문 `{"overwrite": false}`

- 모든 품목의 실제 수량을 주문 수량으로 바꾸고 사유를 지운다 **(기존, BP-11, PUR-13)**.
- 일부 구매나 미구매로 기록된 품목(예외 결과)이 있으면 `overwrite: true`일 때만 덮어쓴다. 아니면 409 `PURCHASE_EXCEPTIONS_EXIST`이고 아무것도 바꾸지 않는다. 미확인과 정상 구매는 예외가 아니다.
- `overwrite`는 필수이며 JSON boolean만 받는다(`"true"`, `1`은 400 `INVALID_INPUT`, 구현 규칙).
- 일괄 반영만으로는 확정되지 않는다. 상태는 PURCHASING 그대로다 **(기존)**.
- 검증 순서는 4.3의 1·2·4·5단계와 같고, 그 뒤에 예외 결과를 검사한다. 응답은 변경 후의 구매 시트다.

## 6. 요청 금액 (G2~G4, G9, 보완 1, 2026.12.10 자동 계산)

6-2a는 수량이 바뀔 때 금액 상태를 함께 관리하고, 6-2b는 금액 입력 API와 확정 시 0원 저장을 구현한다. 2026.12.10 사용자 결정으로 요청 금액은 서버가 자동 계산하고 담당자는 필요할 때만 고친다(G2 변경, 13장).

### 6.1 의미

| 저장값(`requested_amount`) | 구매 진행 중 응답(`requestedAmount`, `amountManual`) | 의미 |
|---|---|---|
| NULL, 담당자 | null, false | 담당자는 금액이 없다(PAY-10) |
| NULL, 전량 미구매 | 0, false (`autoZeroAmount: true`) | 자동 0원. 확정 시 0을 저장한다 |
| NULL, 그 밖 | 자동 계산 금액, false | 자동 계산. 수량을 고치면 함께 바뀐다 |
| NULL, 자동 계산 금액이 1,000,000원 초과 | null, false | 상한을 넘어 저장할 수 없으므로 직접 입력해야 확정할 수 있다(`REQUESTED_AMOUNT_MISSING`) |
| 0~1,000,000 | 그 값, true | 담당자가 직접 고친 금액(수동 금액). 0원은 일부라도 구매한 참여자만 가능하다 |

- **자동 계산 (G2 변경):** 요청 금액 = 기록된 실제 수량 × 주문 시점 한 잔 가격(스냅샷)의 합이다. 미구매 품목과 미확인 품목은 0이다. 구매 시트의 `referenceAmount`와 같은 값이며 저장하지 않는다. 결제 필수 모집의 결제 금액은 같은 스냅샷의 주문 수량 기준이므로 자동 계산 금액은 결제 금액을 넘지 않는다.
- **직접 수정:** 할인이나 현장 가격 차이가 있으면 담당자가 금액을 고친다. 고친 금액만 `requested_amount`에 저장한다. 자동 계산 금액과 같은 금액을 저장하면 수동 금액으로 남기지 않고 자동으로 둔다. 원화 0~1,000,000원 정수다(G9). 결제 필수 모집은 결제 금액 이하다(14장). 담당자 본인의 금액은 항상 NULL이다 **(기존, PAY-10, I7)**.
- **자동 계산으로 되돌리기:** 금액 저장 API에 `requestedAmount: null`을 보내면 수동 금액을 지운다(6.2).
- **확정 시 저장:** 구매 확정 때 비담당 참여자의 적용 금액(수동 금액, 없으면 자동 계산 금액)을 `requested_amount`에 저장한다. 이후 차액 환불·정산·포인트 반환과 참여자 공개(8.3)는 이 확정 금액을 쓴다. 확정 이후 `amountManual`은 확정 금액이 자동 계산 금액과 다른지다.
- **자동 0원 (G3, 보완 1):** 모든 품목이 미구매(0)로 확인된 비담당 참여자는 자동 0원이다.
  - 구매 진행 중에는 별도 컬럼 없이 수량에서 계산해 0원으로 응답한다(`autoZeroAmount: true`, `requestedAmount: 0`).
  - 수량 변경을 반영한 결과 전량 미구매이면 기존 입력 금액과 재확인 플래그를 초기화한다(`requested_amount = NULL`, `amount_recheck_required = FALSE`).
  - 자동 0원 대상은 금액을 수정할 수 없다(409 `AMOUNT_NOT_EDITABLE`).
  - 다시 구매 수량이 생기면 자동 계산 금액이 적용된다(기존 PAY-11의 재입력은 자동 계산으로 대체).
  - 구매 확정 시 DB에 0을 저장한다.
- **재확인 (G4):** 수동 금액이 있는 참여자의 품목 실제 수량이 바뀌면 재확인이 필요하다(`amount_recheck_required = TRUE`). 자동 계산 금액은 수량을 따라가므로 재확인하지 않는다. 일괄 반영도 같다. 같은 값으로 다시 저장하면 바뀐 것이 아니다(I4). 금액을 다시 저장하면 해제된다. 같은 금액을 다시 저장해도 확인한 것으로 보고 해제한다(J2).
- **판단 시점 (Task 6-3):** 한 요청(수량 저장, 일괄 반영)의 품목 변경을 모두 적용한 뒤 참여자별 최종 수량으로 한 번만 판단한다. 수량이 바뀌었는지도 참여자의 품목 전체를 요청 전과 비교해 판단한다. 따라서 같은 요청 안에서 품목 순서가 달라도 결과가 같고, 처리 도중 잠깐 전량 미구매가 되는 순서여도 금액을 지우지 않는다.

| 최종 상태 | 금액 | 재확인 |
|---|---|---|
| 전량 미구매 | NULL로 초기화 | FALSE |
| 구매 수량 있음, 수동 금액 있음, 수량 바뀜 | 유지 | TRUE |
| 구매 수량 있음, 수동 금액 없음 | NULL(자동 계산) | FALSE |
| 수량이 바뀌지 않음 | 유지 | 유지 |

### 6.2 금액 저장 API (G5, 보완 3)

`PATCH /api/recruitments/{id}/purchase/amounts`

```json
{ "amounts": [ { "participationId": 12, "requestedAmount": 4500 }, { "participationId": 13, "requestedAmount": null } ] }
```

`requestedAmount`가 숫자면 수동 금액으로 저장하고, null(또는 생략)이면 수동 금액을 지우고 자동 계산 금액으로 되돌린다.

| 순서 | 검사 | 오류 |
|---|---|---|
| 1 | 인증, CSRF | 401, 403 |
| 2 | 형식: `amounts`, `participationId` 필수, `requestedAmount`는 JSON 정수 또는 null | 400 `INVALID_INPUT` |
| 3 | 참여 수 1~30, 같은 참여 두 번 없음 (J1) | 400 `INVALID_INPUT` |
| 3 | 금액 0~1,000,000 (G9, null 제외) | 400 `INVALID_REQUESTED_AMOUNT` |
| 4 | 모집글 행 잠금, 존재, 담당자 | 404, 403 |
| 5 | 잠금 뒤 논리 상태 PURCHASING | 409 `PURCHASE_NOT_IN_PROGRESS` |
| 6 | 모든 참여가 이 모집의 참여 | 400 `INVALID_PURCHASE_TARGET` |
| 7 | 담당자 본인이 아니고 자동 0원 대상이 아님 | 409 `AMOUNT_NOT_EDITABLE` |

- 요청에 담긴 참여만 바꾼다. 저장하거나 되돌리면 재확인 표시를 해제한다.
- 결제 필수 모집의 수동 금액은 결제 금액 이하다(409 `REQUESTED_AMOUNT_EXCEEDS_PAID`). 되돌리기는 상한 검사를 하지 않는다(자동 계산 금액은 결제 금액 이하).
- 품목에 미확인이 남아 있어도 금액을 고칠 수 있다. 이후 수량이 바뀌면 재확인이 필요하다.
- 응답은 변경 후의 구매 시트다.

## 7. 담당자 구매 시트 (6-2a, G10)

`GET /api/recruitments/{id}/purchase`

| 수준 | 필드 |
|---|---|
| 모집 | `recruitmentId`, `status`, `totalQuantity`(주문 수량 합), `totalActualQuantity`(기록된 실제 수량 합), `blockers`, `nothingToDeliver` |
| 참여자 | `participationId`, `nickname`, `host`, `items`, `requestedAmount`(적용 금액), `autoZeroAmount`, `amountManual`, `amountRecheckRequired`, `referenceAmount`(자동 계산 금액) |
| 품목 | `orderItemId`, `menuId`, `menuName`, `options`, `unitPrice`, `quantity`, `actualQuantity`, `shortageReason`, `result` |

- 담당자만 본다. 비담당자(참여자 포함)는 403이다 **(기존, 권한표 5·9.3장)**. 회원 ID와 이메일은 보내지 않는다.
- PURCHASING, PURCHASE_CONFIRMED, COMPLETED에서 볼 수 있다. OPEN, CLOSED, CANCELLED는 409 `PURCHASE_NOT_IN_PROGRESS`다 **(기존, 권한표 9.3장 "실제 구매 결과 조회")**.
- **자동 계산 금액 (구현 규칙):** `referenceAmount`는 기록된 실제 수량 × 스냅샷 한 잔 가격의 합이다. 미확인 품목은 넣지 않는다. 구매 진행 중 수동 금액이 없으면 `requestedAmount`와 같다(6.1). 저장하지 않는다(PAY-02).
- **남은 확정 조건 (`blockers`, 구현 규칙):** PURCHASING일 때 아직 충족하지 않은 확정 조건을 8장의 순서로 나열한다. 다른 상태에서는 빈 목록이다. `NOTHING_PURCHASED`는 미확인 품목이 없을 때만 넣는다.
- **전달할 음료 없음 (`nothingToDeliver`, J3):** 확정 이후(PURCHASE_CONFIRMED, COMPLETED) 담당자 외 참여자의 실제 수량 합이 0이면 true다. 그 전에는 false다. 저장하지 않고 계산한다(논리 설계 3장).
- 참고 금액과 합계는 `long`으로 계산한다. 한 잔 가격이 INT 최댓값이어도 넘치지 않는다.
- 쿼리 3개(모집, 참여·회원·품목, 옵션 배치)로 읽는다. 참여자 수와 관계없이 같다.

## 8. 구매 확정 (G11)

`POST /api/recruitments/{id}/purchase/confirm`, 본문 없음. 응답은 확정 후의 구매 시트다(J3).

잠금·존재(404), 담당자(403), 논리 상태 PURCHASING(409 `PURCHASE_NOT_IN_PROGRESS`)을 검사한 뒤 아래 조건을 고정 순서로 검사하고 첫 오류를 반환한다. 모두 409다. 구매 시트의 `blockers`와 같은 평가를 쓰므로, 확정 실패 코드는 그 시점 `blockers`의 첫 항목과 같다.

| 순서 | 조건 | 오류 코드 |
|---|---|---|
| 1 | 모든 품목의 실제 수량 확인 | `ACTUAL_QUANTITY_UNCONFIRMED` |
| 2 | 주문 수량보다 적은 품목의 사유 기록 | `SHORTAGE_REASON_MISSING` |
| 3 | 전체 실제 수량 1 이상. 0이면 확정 대신 취소 | `NOTHING_PURCHASED` |
| 4 | 자동 0원이 아닌 비담당 참여자의 금액 확정 가능. 자동 계산되므로 자동 계산 금액이 1,000,000원을 넘고 수동 금액이 없을 때만 걸린다 | `REQUESTED_AMOUNT_MISSING` |
| 5 | 재확인이 필요한 수동 금액 없음 | `AMOUNT_RECHECK_REQUIRED` |

- **담당자 음료만 구매한 경우 (보완 2):** 다른 참여자는 미구매·자동 0원으로 확정하고 PURCHASE_CONFIRMED를 거친다. 이후 별도의 종료 행위로 COMPLETED가 된다. 종료는 일반 픽업 완료와 같은 `POST /api/recruitments/{id}/complete`를 쓴다. "전달할 음료 없음"은 저장하지 않고 담당자 외 실제 수량 합으로 계산한다 **(기존, BP-16, 논리 설계 3장)**.
- 1차 MVP는 수동 확인만 있으므로 AI 검토 조건은 없다 **(기존, 권한표 4.4)**.
- 성공하면 `status = PURCHASE_CONFIRMED`, `confirmed_at = 현재 시각`. 비담당 참여자의 적용 금액(수동 금액, 없으면 자동 계산 금액. 자동 0원은 0, G3)을 저장한다. 담당자 금액은 NULL 그대로다.
- 확정 후에는 주문, 실제 수량, 사유, 금액을 바꿀 수 없다 **(기존, PUR-10, PAY-05)**. 주문 API는 OPEN이 아니면 409 `RECRUITMENT_NOT_OPEN`, 구매 API는 PURCHASING이 아니면 409 `PURCHASE_NOT_IN_PROGRESS`, 취소는 409 `RECRUITMENT_CANNOT_BE_CANCELLED`다.

### 8.1 픽업 완료 (보완 2)

`POST /api/recruitments/{id}/complete`, 본문 없음. 응답은 완료 후의 구매 시트다(J3).

- 논리 상태가 PURCHASE_CONFIRMED여야 한다. 아니면 409 `PURCHASE_NOT_CONFIRMED`.
- 성공하면 `status = COMPLETED`, `completed_at = 현재 시각`.
- 일반 픽업 완료와 전달할 음료 없는 종료는 같은 API다. 구분은 `nothingToDeliver`로 계산한다(권한표 4.5).

### 8.2 시각 순서 (보완 5)

- 확정 시각은 구매 시작 시각 이후, 완료 시각은 확정 시각 이후다. 같은 시각은 허용한다.
- 애플리케이션은 상태 전이 직전에 검사한다. 시각은 잠금 뒤에 읽은 서버 시각이라 정상적으로는 어길 수 없으므로, 어기면 불변식 위반(`IllegalStateException`, 500)으로 롤백한다(J5). DB CHECK가 최종 방어선이다.

### 8.3 참여자 구매 결과 공개 (PUR-09, PAY-03)

`GET /api/recruitments/{id}/participations/me`의 응답에 `purchase`를 추가한다(J4).

```json
"purchase": {
  "items": [ { "orderItemId": 31, "actualQuantity": 1, "shortageReason": "ICE 품절", "result": "PARTIAL" } ],
  "totalActualQuantity": 1,
  "requestedAmount": 1500
}
```

- PURCHASE_CONFIRMED, COMPLETED에서만 값이 있고, 그 전과 취소된 모집에서는 null이다 **(기존, 권한표 5장)**.
- 본인 참여만 보인다. 다른 참여자의 결과와 금액, 회원 ID, 이메일은 보내지 않는다.
- 담당자 본인 주문의 `requestedAmount`는 항상 null이다(PAY-10). 담당자는 구매 시트로 전체를 본다.
- 주문 저장 응답(`PUT`)은 OPEN에서만 성공하므로 `purchase`가 항상 null이다.

## 9. PURCHASING 취소 (6-2a, G8)

기존 `POST /api/recruitments/{id}/cancel`을 확장한다.

```json
{ "reason": "카페 휴무로 구매하지 못했습니다", "confirmNoPurchase": true }
```

| 순서 | 검사 | 오류 |
|---|---|---|
| 1~3 | 기존과 같음: 형식, 사유 규칙(400 `INVALID_CANCEL_REASON`), 잠금·존재·담당자 | 400, 404, 403 |
| 4 | 논리 상태 OPEN, CLOSED, PURCHASING | 409 `RECRUITMENT_CANNOT_BE_CANCELLED` |
| 5 | (PURCHASING) 실제 수량 1 이상으로 기록된 품목 없음 | 409 `PURCHASE_RECORDED` |
| 6 | (PURCHASING) `confirmNoPurchase: true` | 409 `NO_PURCHASE_NOT_CONFIRMED` |

- 미기록 상태와 전부 0으로 기록된 상태 모두 취소할 수 있다 **(기존, 권한표 15장)**.
- 5단계를 6단계보다 먼저 검사한다(구현 규칙). 기록된 구매가 있으면 확인 여부와 관계없이 취소할 수 없기 때문이다.
- `confirmNoPurchase`는 JSON boolean만 받는다. OPEN·CLOSED의 취소에서는 보내지 않아도 되고 보내도 무시한다. 기존 요청 `{"reason"}`은 그대로 동작한다.
- 취소해도 기록된 수량, 사유, 금액, `purchase_started_at`은 지우지 않는다.

## 10. 동시성과 트랜잭션

- 기존 모집글 행 비관적 잠금을 유지한다 **(기존, 모집 정책 11장, 보완 4)**. 모든 구매 쓰기는 트랜잭션의 첫 DB 작업으로 모집글 행을 잠그고, 그 뒤에 현재 시각을 읽고 논리 상태를 검사한다. 참여와 품목은 잠금 뒤에 읽는다.
- 구매 단계에서는 주문이 바뀌지 않으므로 참여·품목 행을 따로 잠그지 않는다. 분산 락과 `@Version`은 쓰지 않는다.
- 같은 모집의 요청은 잠금 순서대로 처리되고, 뒤의 요청은 앞의 결과를 보고 조건을 다시 검사한다. 순서에 따라 둘 다 성공하는 것은 정상이다.

| 동시 요청 | 결과 |
|---|---|
| 구매 시작 ↔ 취소 | 시작이 먼저면 둘 다 성공할 수 있다(기록 없음, 미구매 확인). 취소가 먼저면 시작은 409 `RECRUITMENT_NOT_CLOSED` |
| 구매 시작 중복 | 뒤의 요청은 409 `RECRUITMENT_NOT_CLOSED` |
| 수량 저장(1 이상) ↔ PURCHASING 취소 | 저장이 먼저면 취소는 409 `PURCHASE_RECORDED`. 취소가 먼저면 저장은 409 `PURCHASE_NOT_IN_PROGRESS` |
| 일괄 반영 ↔ 예외 수량 저장 | 순서대로 적용. 저장이 먼저면 `overwrite: false`의 일괄 반영은 409 |
| 대기 중 마감 시각 경과 | 잠금 뒤의 시각으로 판정한다. 시간 마감된 모집의 구매 시작은 성공한다 |
| 구매 확정 ↔ 수량·금액 저장 | 먼저 잠근 확정이 성공한 경우에만 저장은 409 `PURCHASE_NOT_IN_PROGRESS`다. 먼저 잠근 확정이 조건 미충족으로 실패하면 롤백되어 PURCHASING이 유지되므로 저장은 성공한다(예: 금액 누락으로 `REQUESTED_AMOUNT_MISSING` 뒤 금액 저장 성공). 저장이 먼저면 확정은 바뀐 상태로 조건을 다시 검사한다 |
| 구매 확정 ↔ 취소 | 확정 조건을 갖춘 상태라면 확정만 성공한다. 확정이 먼저면 취소는 `RECRUITMENT_CANNOT_BE_CANCELLED`, 취소가 먼저면 `PURCHASE_RECORDED`다 |
| 전량 미구매의 확정 ↔ 취소 | 취소만 성공한다. 확정이 먼저면 `NOTHING_PURCHASED`, 취소가 먼저면 `PURCHASE_NOT_IN_PROGRESS`다 |
| 정상 구매 일괄 반영 ↔ 확정 | 확정 준비가 된 상태에서 일괄 반영이 먼저면 수량이 바뀌지 않아 둘 다 성공한다. 먼저 잠근 확정이 성공한 경우에만 일괄 반영은 409다. 금액만 먼저 입력하고 수량이 미확인이었다면 확정은 일괄 반영이 먼저일 때 `AMOUNT_RECHECK_REQUIRED`, 확정이 먼저일 때 `ACTUAL_QUANTITY_UNCONFIRMED`로 실패하고 일괄 반영은 어느 순서든 성공한다 |
| 구매 확정 ↔ 픽업 완료 | 확정이 먼저면 둘 다 성공한다. 완료가 먼저면 완료는 `PURCHASE_NOT_CONFIRMED`다 |
| 구매 확정 중복, 픽업 완료 중복 | 뒤의 요청은 409 (`PURCHASE_NOT_IN_PROGRESS`, `PURCHASE_NOT_CONFIRMED`) |

- 한 요청은 한 트랜잭션이다. 수량 저장과 금액 초기화·재확인 표시는 함께 반영되거나 함께 롤백된다.
- 위 경쟁 상황은 두 잠금 획득 순서를 모두 결정적으로 재현해 회귀 테스트로 둔다(Task 6-3, `PurchaseConcurrencyTests`). 첫 요청이 잠금을 쥔 채 멈춘 동안 두 번째 요청의 세션이 해당 모집글 행의 PK 잠금을 기다리는 것을 MySQL(`performance_schema.data_lock_waits`)에서 확인한 뒤 진행한다. 다른 세션이나 다른 행의 잠금 대기로는 진행하지 않는다(Task 7-2 후속, `RecruitmentLockSupportTests`).

## 11. 구현 규칙

확정 정책을 구현하면서 정한 세부 규칙이다. 확정 정책을 바꾸지 않는다.

### 11.1 Task 6-2a (I1~I9, 승인 2026.11.28)

| # | 규칙 | 이유 |
|---|---|---|
| I1 | 수량 저장 요청의 각 품목은 실제 수량(필수)과 사유를 함께 교체한다. 미확인으로 되돌리기는 받지 않는다 | 사유만 따로 보내는 부분 수정은 null과 "변경 없음"을 구분해야 해서 복잡하다. 정정은 사실에 맞는 값으로 한다(BP-07) |
| I2 | 품목 수 1~30, 같은 품목 두 번은 400 `INVALID_INPUT` | 주문 요청(P2, 상한 30)과 같은 방식. 새 오류 코드를 만들지 않는다 |
| I3 | 사유가 빈 문자열이면 400 `INVALID_SHORTAGE_REASON` | 사유 없음은 null로 표현한다. 취소 사유와 같은 방식 |
| I4 | 같은 수량으로 다시 저장하면 재확인을 표시하지 않는다 | 금액에 영향이 없다(PAY-12) |
| I5 | 구매 시트는 OPEN·CLOSED·CANCELLED에서 409 `PURCHASE_NOT_IN_PROGRESS` | 권한표 9.3장. 새 오류 코드를 만들지 않는다 |
| I6 | `referenceAmount` = 기록된 실제 수량 × 스냅샷 한 잔 가격의 합 | 정상 구매한 품목의 판매가 기준(PAY-02) |
| I7 | `blockers`의 `NOTHING_PURCHASED`는 미확인 품목이 없을 때만 표시 | 미확인 상태에서 0으로 보이는 합계를 "전량 미구매"로 안내하지 않는다 |
| I8 | PURCHASING 취소는 `PURCHASE_RECORDED`를 `NO_PURCHASE_NOT_CONFIRMED`보다 먼저 검사 | 9장 |
| I9 | `overwrite`, `confirmNoPurchase`는 JSON boolean 토큰만 받는다 | 모집 정책 17장의 숫자 형식 검증과 같은 이유 |

### 11.2 Task 6-2b (J1~J5, 승인 2026.11.28)

| # | 규칙 | 이유 |
|---|---|---|
| J1 | 금액 저장 요청은 참여 1~30개, 같은 참여 두 번은 400 `INVALID_INPUT`. ~~`requestedAmount`는 필수이며 미입력(NULL)으로 되돌리지 않는다~~ 2026.12.10부터 null은 자동 계산으로 되돌리기 | 수량 저장(I1, I2)과 같은 방식. NULL은 "아직 입력하지 않음"이며 입력 후에는 금액을 고친다 |
| J2 | 같은 금액을 다시 저장해도 재확인을 해제한다 | 재확인은 담당자가 금액을 다시 확인했다는 행위이므로 값이 같아도 된다(PAY-12) |
| J3 | 구매 확정과 픽업 완료의 응답은 구매 시트다. 시트에 `nothingToDeliver`를 추가한다 | 두 행위 모두 담당자의 구매 화면에서 일어나고, "전달할 음료 없음" 표시가 필요하다(권한표 4.5) |
| J4 | 참여자 공개는 내 주문 응답의 `purchase`(확정 전 null)로 한다. 담당자 본인의 금액은 null | 새 API 없이 권한표 5장의 조건부 공개를 지킨다 |
| J5 | 확정·완료 시각이 앞선 시각보다 이르면 `IllegalStateException`(500)으로 롤백한다 | 잠금 뒤의 서버 시각이라 사용자 입력으로는 생기지 않는 불변식 위반이다 |

## 12. 오류 코드

| 상태 | code | 상황 |
|---|---|---|
| 400 | `INVALID_INPUT` | 형식 오류, 품목 수 범위, 같은 품목 중복 |
| 400 | `INVALID_ACTUAL_QUANTITY` | 실제 수량이 0 미만이거나 주문 수량 초과 |
| 400 | `INVALID_SHORTAGE_REASON` | 사유 규칙 위반 |
| 400 | `INVALID_PURCHASE_TARGET` | 이 모집의 품목이 아님(없는 품목 포함) |
| 409 | `RECRUITMENT_NOT_CLOSED` | CLOSED가 아닌 모집의 구매 시작 |
| 409 | `NO_OTHER_PARTICIPANTS` | 담당자 외 참여자 없음 |
| 409 | `PURCHASE_NOT_IN_PROGRESS` | PURCHASING이 아닌 모집의 수량 저장·일괄 반영, 구매 이전·취소 모집의 구매 시트 |
| 409 | `PURCHASE_EXCEPTIONS_EXIST` | 예외 결과가 있는데 `overwrite`가 false |
| 409 | `PURCHASE_RECORDED` | 실제 수량 1 이상이 기록된 모집의 취소 |
| 409 | `NO_PURCHASE_NOT_CONFIRMED` | PURCHASING 취소에서 미구매 확인 없음 |
| 400 | `INVALID_REQUESTED_AMOUNT` | 요청 금액이 0~1,000,000 밖 (6-2b) |
| 409 | `AMOUNT_NOT_EDITABLE` | 담당자 본인 또는 자동 0원 대상의 금액 저장·되돌리기 (6-2b) |
| 409 | `PURCHASE_NOT_CONFIRMED` | PURCHASE_CONFIRMED가 아닌 모집의 픽업 완료 (6-2b) |
| 409 | `ACTUAL_QUANTITY_UNCONFIRMED`, `SHORTAGE_REASON_MISSING`, `NOTHING_PURCHASED`, `REQUESTED_AMOUNT_MISSING`, `AMOUNT_RECHECK_REQUIRED` | 8장의 확정 조건 (6-2b) |

## 13. 결정 결과 (2026.11.28)

| # | 결정 |
|---|---|
| G1 | Task 6 범위: 구매 시작·수량·금액·확정·PURCHASING 취소·픽업 완료. 공지·내 활동·복귀 시각 변경은 Task 7 |
| G2 | ~~요청 금액은 담당자가 직접 입력. 서버 예상 금액은 참고값으로만 응답하고 저장하지 않음~~ → **2026.12.10 변경:** 서버가 실제 수량 × 스냅샷 가격으로 자동 계산하고, 담당자는 필요할 때만 고친다. 고친 금액만 저장하고 `null`로 자동 계산에 되돌린다. 확정 시 적용 금액 저장(6.1) |
| G3 | 자동 0원은 별도 컬럼 없이 수량에서 계산. 전량 미구매가 되면 입력 금액을 비우고 확정 시 0 저장 |
| G4 | 금액이 입력된 참여자의 품목 수량이 바뀌면 항상 재확인(일괄 반영 포함). 금액을 다시 저장하면 해제. 2026.12.10부터 수동 금액에만 적용 |
| G5 | 수량·사유 일괄 저장과 금액 일괄 저장을 분리. 요청에 담긴 것만 변경 |
| G6 | 예외 결과가 있으면 일괄 반영에 `overwrite: true` 필요, 없으면 409 |
| G7 | 미구매 사유 1~100자, 줄바꿈 불가, 정상 구매가 되면 자동 삭제 |
| G8 | PURCHASING 취소는 기존 취소 API에 `confirmNoPurchase: true` 필수 |
| G9 | 요청 금액 0~1,000,000원 |
| G10 | 담당자 구매 시트 API 신설 |
| G11 | 확정 실패는 조건별 오류 코드를 고정 순서로 |
| 보완 1 | 전량 미구매자는 구매 진행 중 자동 0원으로 응답, 확정 시 DB에 0 저장. 기존 입력 금액과 재확인 플래그 초기화, 다시 구매 수량이 생기면 금액 재입력(2026.12.10부터 자동 계산) |
| 보완 2 | 담당자 음료만 구매해도 PURCHASE_CONFIRMED를 거쳐 별도 종료 행위로 COMPLETED. 기존 complete API 재사용 |
| 보완 3 | 수량·사유, 요청 금액의 부분 수정 API는 PATCH |
| 보완 4 | 모집글 행 비관적 잠금 유지. 처리 순서에 따른 복수 성공과 확정 조건 재검사 고려. 동시성은 Task 6-3에서 집중 검증 |
| 보완 5 | 구매 시작·확정·완료 시각의 순서를 애플리케이션과 DB CHECK로 보장 |

## 14. 결제 필수 모집 (Task 9)

`payment_required = true`인 모집에는 이 정책에 다음 예외가 적용된다. 상세는 [결제 정책](payment-policy.md) 4장이다. 결제 필수가 아닌 모집은 이 문서 그대로다.

| 대상 | 예외 |
|---|---|
| 구매 시작(3장) | 결제 승인 처리 중인 참여자가 있으면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`, 참여자 직접 취소가 진행 중·미확정이면 409 `PAYMENT_REFUND_IN_PROGRESS`. 구매 대상 비담당 참여자가 없으면 409 `NO_PAID_PARTICIPANTS`. 성공 시 미결제자 품목을 0·`결제 미완료`로 기록 |
| 수량 저장·일괄 반영(4·5장) | 미결제로 제외된 참여자 품목 수정 409 `PARTICIPATION_NOT_PAID`, 일괄 반영에서 제외 |
| 요청 금액(6장) | 수동 금액 ≤ 결제 금액(409 `REQUESTED_AMOUNT_EXCEEDS_PAID`). 자동 계산 금액은 결제 금액을 넘지 않는다. 확정 시에도 다시 확인한다 |
| 구매 시트(7장) | `participants`는 구매 대상만, `excludedParticipants`는 제외 이력. 집계·`blockers`·`nothingToDeliver`·`targetParticipantCount`는 구매 대상 기준. `paidAmount`, `partialCancelable` 추가 |
| 구매 확정(8장) | 같은 트랜잭션에서 차액 환불 예약과 정산 대기 생성 |
| 취소(9장) | 결제 승인 처리 중이면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`. 취소 시 유효 결제 전액 환불 |

## 15. 변경 이력

| 일자 | 변경 |
|---|---|
| 2026.11.28 | G1~G11과 보완 사항 확정. Task 6-2a 범위의 정책과 구현 규칙(11장) 작성 |
| 2026.11.28 | Task 6-2a 구현. 확인 결과는 [구매 DB 설계](../design/database/purchase-schema.md) 5장 |
| 2026.11.28 | I1~I9, `ck_participation_amount_recheck`, 6-2a 오류 코드·API 계약 승인. Task 6-2b: 금액 저장(6.2), 구매 확정(8장), 픽업 완료(8.1), 시각 순서 검사(8.2), 참여자 공개(8.3), 구현 규칙 J1~J5 |
| 2026.11.28 | J1~J5, 6-2b API 계약 승인. Task 6-3 결함 수정: 금액 상태를 요청 적용 후 참여자별 최종 수량으로 한 번 판단(6.1), 사유의 U+2028·U+2029 거부(4.2). 동시성 표를 잠금 순서별 결과로 보강(10장) |
| 2026.12.08 | 결제 필수 모집의 예외(14장) 추가. Task 9 |
| 2026.12.10 | 요청 금액 자동 계산(사용자 결정). G2 변경: 실제 수량 × 스냅샷 가격 자동 계산, 수동 금액만 저장, `requestedAmount: null`로 자동 계산 복귀(J1 변경), 재확인은 수동 금액만(G4), 확정 시 적용 금액 저장, 구매 시트 `amountManual` 추가, `REQUESTED_AMOUNT_MISSING`은 자동 계산 금액이 상한을 넘을 때만 |
| 2026.11.28 | 10장 동시성 표: 확정이 먼저일 때 후행 저장·일괄 반영의 409는 확정이 성공한 경우에만 해당함을 명시. 잠금 대기 확인을 후행 요청의 세션과 대상 행으로 한정(정책 변경 없음) |
