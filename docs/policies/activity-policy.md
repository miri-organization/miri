# MIRI 공지·내 활동·복귀 시각 정책

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (H1~H14 권장안과 보완 사항 6개 사용자 승인 2026.11.28). Task 7-2에서 구현. 구현 규칙 K1~K6 승인(2026.11.28, 8장) |
| 대상 | 담당자 공지 등록·수정과 조회 권한, 마감 이후 예상 복귀 시각 변경, 내 활동(작성한 모집, 참여한 모집) |
| 관련 문서 | [모집 정책](recruitment-policy.md), [구매 정책](purchase-policy.md), [모집 DB 설계](../design/database/recruitment-schema.md), [요구사항 정의서](../spec/REQUIREMENTS.md) NTC·ACT·BP-06·BP-18·BP-20·BP-21, [권한표](../spec/PERMISSION_MATRIX.md) 5~9·11·18장 |

**(기존)** 은 요구사항·권한표·논리 설계에서 이미 확정된 내용이다. **(Hn)** 은 Task 7-1의 결정, **(보완 n)** 은 승인 시 추가된 보완 사항, **(Kn)** 은 Task 7-2의 구현 규칙이다.

## 1. 범위 (H1)

공지, 마감 이후 복귀 시각 변경, 내 활동을 Task 7-2에서 한 번에 구현한다. 비공개 모집(P1)과 초대 코드, OCR·AI는 범위가 아니다.

## 2. 담당자 공지

### 2.1 규칙

- 모집글당 현재 공지 하나만 둔다. 마지막 등록·수정 시각을 함께 저장하고 표시한다 **(기존, NTC-05·06, BP-20)**.
- 담당자만 등록·수정한다. OPEN, CLOSED, PURCHASING, PURCHASE_CONFIRMED에서 할 수 있고, COMPLETED·CANCELLED에서는 409 `RECRUITMENT_ENDED`다 **(기존, NTC-01·04, 권한표 9.1, H5)**. NTC-01의 "진행 중인 모집"은 "종료 전"으로 해석한다.
- 내용은 앞뒤 공백을 제거한 뒤 1~500자다. 줄바꿈(LF)을 허용하고 CRLF는 LF로 바꾼다. 그 밖의 제어 문자와 유니코드 줄 구분자(U+2028, U+2029)는 400 `INVALID_NOTICE`다 **(H3, K4)**. 줄바꿈 규칙은 취소 사유와 같다(모집 정책 R7).
- 삭제는 제공하지 않는다. 새 내용으로 교체만 한다 **(H4)**. 같은 내용으로 다시 저장해도 수정 시각을 갱신한다 **(K6)**.
- 판매 중단 카페의 모집에서도 공지를 쓸 수 있다. 공지는 주문 증가가 아니다(CAT-06).

### 2.2 조회 (H2)

모집 상세 응답(`GET /api/recruitments/{id}`)의 `notice`로 준다. 별도 조회 API는 두지 않는다.

```json
"notice": { "body": "10분 정도 늦어요. 2층 로비로 와 주세요.", "updatedAt": "2026-12-01T05:40:00Z" }
```

| 역할 | `notice` |
|---|---|
| GUEST, MEMBER | 항상 null **(기존, NTC-07, BP-18, 권한표 6·7장)** |
| PARTICIPANT, HOST | 등록된 공지. 없으면 null. 모든 상태에서 볼 수 있다(취소된 모집 포함) **(기존, 권한표 8·9.1장)** |

- 참여자는 참여 행이 있는 회원이다. 마감 전에 철회하면 MEMBER가 되어 공지를 볼 수 없다. 모집이 취소되어도 참여 행은 남으므로 참여자는 계속 볼 수 있다.
- 목록 응답(`GET /api/recruitments`, 내 활동)에는 공지를 넣지 않는다.

### 2.3 API

`PUT /api/recruitments/{id}/notice`, 본문 `{"body": "..."}`. 응답은 모집 상세(200, 담당자 관점)다.

| 순서 | 검사 | 오류 |
|---|---|---|
| 1 | 인증, CSRF | 401, 403 |
| 2 | 형식: `body` 필수, JSON 문자열만. 숫자·불리언·배열·객체·null·누락은 거부하고 `"123"`, `"true"` 같은 문자열은 받는다 (Task 7-3 수정) | 400 `INVALID_INPUT` |
| 3 | 공지 규칙 | 400 `INVALID_NOTICE` |
| 4 | 모집글 행 잠금, 존재, 담당자 | 404, 403 `ACCESS_DENIED` |
| 5 | 잠금 뒤 논리 상태가 종료 전 | 409 `RECRUITMENT_ENDED` |

## 3. 예상 복귀 시각 변경 (H6~H8)

### 3.1 규칙

`PATCH /api/recruitments/{id}/expected-return`, 본문 `{"expectedReturnAt": "2026-12-01T15:10:00+09:00"}`. 응답은 모집 상세(200, 담당자 관점)다.

- 담당자만 바꾼다. OPEN~PURCHASE_CONFIRMED에서 할 수 있고, 다른 참여자가 있어도 된다 **(기존, BP-06, 권한표 9.1·11장)**. COMPLETED·CANCELLED는 409 `RECRUITMENT_ENDED`.
- 시각 형식과 초 단위 절삭은 모집 요청과 같다(모집 정책 2장, 17장).
- 잠금 뒤의 현재 시각으로 논리 상태를 정하고 그에 맞는 범위를 검사한다. 범위를 벗어나면 400 `INVALID_EXPECTED_RETURN`.

| 잠금 뒤 논리 상태 | 범위 |
|---|---|
| OPEN | 마감 시각 < 복귀 시각 ≤ 마감 시각 + 24시간 **(기존 R2, 수정 API와 같음)** |
| CLOSED, PURCHASING, PURCHASE_CONFIRMED | 현재 시각 < 복귀 시각 ≤ 실제 마감 시각 + 24시간 **(H7, 논리 설계 Q3)** |

- **실제 마감 시각 (보완):** 수동 마감은 `closed_at`, 시간 마감은 `deadline_at`이다. 시간 마감된 모집은 저장 상태가 OPEN이라 `closed_at`이 NULL일 수 있다. 응답의 `closedAt`과 같은 값이다(모집 정책 4.2).
- 일찍 마감한 모집은 마감 시각 이전으로 복귀할 수 있으므로 마감 이후에는 "복귀 > 마감"을 요구하지 않는다(Q3). BP-06의 "복귀 시간은 마감 시간 이후"는 마감 전의 규칙으로 본다.
- **변경 기한 (보완):** 실제 마감 후 24시간이 지나면 변경할 수 없다. 이때는 범위를 만족하는 값이 없으므로 400 `INVALID_EXPECTED_RETURN`이다 **(K3)**.
- 상태 전이가 아니므로 시간 마감된 모집에서 바꿔도 `closed_at`을 기록하지 않는다.
- 기존 `PUT /api/recruitments/{id}`(OPEN 전체 수정)는 그대로다.

### 3.2 지연 표시 (H8, D-13)

원래 복귀 시각이나 지연 여부는 저장하지 않는다. 바뀐 `expectedReturnAt`만 보여 주고, 지연 사유는 공지로 안내한다. 프로토타입에도 별도 지연 표시가 없다.

### 3.3 검증 순서

| 순서 | 검사 | 오류 |
|---|---|---|
| 1 | 인증, CSRF | 401, 403 |
| 2 | 형식: `expectedReturnAt` 필수, 오프셋 있는 ISO-8601 문자열만 | 400 `INVALID_INPUT` |
| 3 | 모집글 행 잠금, 존재, 담당자 | 404, 403 |
| 4 | 잠금 뒤 논리 상태가 종료 전 | 409 `RECRUITMENT_ENDED` |
| 5 | 상태별 범위 | 400 `INVALID_EXPECTED_RETURN` |

## 4. 내 활동 (H9~H14)

### 4.1 API

`GET /api/members/me/recruitments?relation=joined&bucket=ongoing&page=0&size=20`. 로그인한 회원만 쓴다.

- `/api/recruitments/*`의 GET은 비로그인에게 허용되어 있어, 그 아래에 두면 인증 없이 실행된다. 그래서 회원 경로 아래에 둔다 **(H9)**.

| 파라미터 | 값 | 기본값 |
|---|---|---|
| `relation` | `hosted`(작성한 모집), `joined`(참여한 모집) | `joined` **(K1)** |
| `bucket` | `ongoing`, `done`, `cancelled` | `ongoing` **(K1)** |
| `page`, `size` | 0 이상, 1~50 | 0, 20 **(H14)** |

잘못된 값은 400 `INVALID_INPUT`이다.

- 기본값은 파라미터를 생략했을 때만 쓴다. `?page=`처럼 명시한 빈 값과 공백만 있는 값은 400 `INVALID_INPUT`이다 **(Task 7-3 수정)**.

### 4.2 대상 (기존, ACT-01~05, BP-21)

| relation | 대상 |
|---|---|
| `hosted` | 내가 담당자인 모든 모집 |
| `joined` | 내 참여 행이 있고 담당자가 내가 아닌 모집 **(H10)** |

- 담당자 본인 주문은 `hosted`에만 나온다. 항목의 `myQuantity`로 본인 주문 수량을 보여 준다 **(H10)**.
- 마감 전에 철회하면 참여 행이 지워지므로 나오지 않는다(ACT-05). 모집이 취소되어도 참여 행이 남으므로 "취소 직전까지 참여한 모집"으로 나온다(BP-21). 마감 이후에는 주문이 바뀌지 않으므로 참여 행이 있으면 "마감 시점에 유효한 주문이 있던 모집"이다(ACT-02).
- 판매 중단 카페의 모집도 나온다(모집 정책 R12).

### 4.3 구분과 정렬 (H11, H12)

| bucket | 상태 | 정렬 |
|---|---|---|
| `ongoing` | OPEN, CLOSED, PURCHASING, PURCHASE_CONFIRMED | `deadline_at ASC, id ASC` (마감 임박 순) |
| `done` | COMPLETED | `completed_at DESC, id DESC` |
| `cancelled` | CANCELLED | `cancelled_at DESC, id DESC` |

- 시간 마감은 OPEN과 CLOSED 모두 `ongoing`이므로 저장 상태로 나눠도 결과가 같다. 항목의 `status`는 논리 상태다.
- **탭별 개수 (보완):** `counts`는 선택한 `relation` 전체를 기준으로 세 bucket의 개수를 준다. 목록과 같은 읽기 전용 트랜잭션에서 읽으므로 같은 스냅샷이다(MySQL REPEATABLE READ의 일관된 읽기). 목록과 개수가 서로 어긋나지 않는다.

### 4.4 응답 (H13)

```json
{
  "relation": "joined", "bucket": "ongoing",
  "items": [{
    "recruitmentId": 3, "title": "커피 사러 가요",
    "cafe": {"cafeId": 1, "name": "가천커피", "active": true},
    "pickupPlace": "AI공학관", "deadlineAt": "...", "expectedReturnAt": "...",
    "maxQuantity": 10, "orderedQuantity": 6, "remainingQuantity": 4,
    "status": "PURCHASING", "hostNickname": "kim",
    "myQuantity": 2, "nothingToDeliver": null
  }],
  "counts": {"ongoing": 2, "done": 1, "cancelled": 0},
  "page": 0, "size": 20, "hasNext": false
}
```

- `myQuantity`: 내 주문 품목 수량의 합. `hosted`에서 본인 주문이 없으면 0이다 **(K2)**.
- `nothingToDeliver` **(보완)**: PURCHASE_CONFIRMED·COMPLETED에서만 계산한다. 담당자 외 참여자의 실제 구매 수량 합이 0이면 true다(구매 정책 8.1과 같은 계산). 그 전 상태에서는 null이다. 확정 전의 기록 중인 구매 결과가 간접적으로 드러나지 않게 하기 위해서다.
- 다른 참여자의 주문, 구매 결과, 금액, 회원 ID, 이메일은 넣지 않는다. 상세 정보는 기존 상세 API로 본다(ACT-04).

### 4.5 쿼리와 인덱스

| 쿼리 | 인덱스 |
|---|---|
| 작성한 모집 목록과 개수 | `idx_recruitment_host`(`host_id`) |
| 참여한 모집 목록과 개수 | `idx_participation_member`(`member_id`)로 내 참여를 찾고 모집 PK로 조인 |
| 내 주문 수량 | `uk_participation_recruitment_member`, `idx_order_item_participation` |
| 전달할 음료 없음 | 같음. 확정·완료 모집이 페이지에 있을 때만 실행 |

- 쿼리는 최대 4개(목록, 개수, 내 주문 수량, 전달할 음료 없음)다. 페이지 크기와 관계없이 같다.
- 새 인덱스는 만들지 않는다. 기존 인덱스를 쓰는지 EXPLAIN으로 확인한다 **(보완)**. 결과는 [모집 DB 설계](../design/database/recruitment-schema.md) 12장에 둔다.

## 5. 트랜잭션과 동시성

- 공지와 복귀 시각 변경은 기존 모집글 행 비관적 잠금을 따른다. 트랜잭션의 첫 DB 작업으로 행을 잠그고, 그 뒤에 현재 시각을 읽어 논리 상태를 검사한다 **(기존, 모집 정책 11장, 보완)**. 참여·품목 행은 읽거나 잠그지 않는다.
- 내 활동은 잠그지 않는 읽기 전용 트랜잭션이다.

| 동시 요청 | 먼저 잠근 요청에 따른 결과 |
|---|---|
| 공지 ↔ 픽업 완료 | 공지가 먼저면 둘 다 성공한다. 완료가 먼저면 공지는 409 `RECRUITMENT_ENDED` |
| 복귀 시각 변경 ↔ 취소 | 변경이 먼저면 둘 다 성공한다. 취소가 먼저면 변경은 409 `RECRUITMENT_ENDED` |
| 공지 ↔ 공지 | 잠금 순서대로 적용되고 뒤의 요청이 최종값 |
| 복귀 시각 변경 ↔ OPEN 전체 수정 | 뒤의 요청은 앞의 요청이 반영된 최신 상태로 다시 검증하고, 유효할 때만 성공해 최종값이 된다. 예: 전체 수정이 마감을 늦춘 뒤에는 늦춘 마감보다 이른 복귀 시각으로 바꾸는 후행 변경이 400 `INVALID_EXPECTED_RETURN`이고 전체 수정의 값이 남는다. 전체 수정은 자기 복귀 시각을 함께 검증하므로 앞선 변경과 관계없이 판정된다 **(Task 7-3 수정)** |
| 대기 중 마감 시각 경과 | 잠금 뒤의 시각으로 OPEN 규칙과 마감 이후 규칙 중 하나를 고른다 |
| 대기 중 변경 기한(실제 마감 + 24시간) 경과 | 잠금 뒤의 시각으로 판정해 400 |

## 6. 오류 코드

| 상태 | code | 상황 |
|---|---|---|
| 400 | `INVALID_NOTICE` | 공지 규칙 위반 (신규) |
| 400 | `INVALID_EXPECTED_RETURN` | 복귀 시각 범위 위반, 변경 기한 경과 (기존 코드) |
| 409 | `RECRUITMENT_ENDED` | 종료된 모집(COMPLETED, CANCELLED)의 공지·복귀 시각 변경 (신규). 권한표 18장 "종료된 모집 수정 시도" |

## 7. 결정 결과 (2026.11.28)

| # | 결정 |
|---|---|
| H1 | Task 7-2 한 번에 구현 |
| H2 | 공지는 상세 응답의 `notice`. HOST·PARTICIPANT만 값 |
| H3 | 공지 1~500자, 줄바꿈 허용, 다른 제어 문자 불가 |
| H4 | 공지 삭제 미제공, 교체만 |
| H5 | 공지 쓰기는 OPEN~PURCHASE_CONFIRMED, 종료 후 409 `RECRUITMENT_ENDED` |
| H6 | 복귀 시각 변경 전용 PATCH를 OPEN~PURCHASE_CONFIRMED에서 허용. OPEN은 R2 |
| H7 | 마감 이후 `현재 < 복귀 ≤ 실제 마감 + 24시간`. 실제 마감은 수동 `closed_at`, 시간 마감 `deadline_at`. 24시간이 지나면 변경 불가 (보완) |
| H8 | 지연 표시는 저장하지 않고 공지로 안내 |
| H9 | 내 활동 경로 `/api/members/me/recruitments` |
| H10 | 담당자 본인 주문은 작성한 모집에만 |
| H11 | `ongoing`·`done`·`cancelled`, 탭별 개수 포함. 개수는 선택한 relation 전체, 목록과 같은 스냅샷 (보완) |
| H12 | 진행 중 `deadline_at ASC, id ASC`, 완료 `completed_at DESC, id DESC`, 취소 `cancelled_at DESC, id DESC` (보완) |
| H13 | `myQuantity`, `nothingToDeliver` 포함. `nothingToDeliver`는 확정·완료에서만 계산하고 그 전에는 null (보완) |
| H14 | Slice 페이지, 최대 50개 |
| 보완 | 기존 인덱스를 재사용하고 EXPLAIN으로 확인. 동시성은 모집 행 잠금을 유지하고 처리 순서별 결과를 검증 |

## 8. 구현 규칙 (Task 7-2, 승인 2026.11.28)

| # | 규칙 | 이유 |
|---|---|---|
| K1 | `relation` 기본값 `joined`, `bucket` 기본값 `ongoing` | 프로토타입 내 활동 화면의 첫 탭과 같다 |
| K2 | `hosted`에서 본인 주문이 없으면 `myQuantity`는 0 | 프로토타입이 "내 주문 n잔"을 항상 표시한다. null과 0을 구분할 필요가 없다 |
| K3 | 실제 마감 후 24시간이 지난 변경 요청은 400 `INVALID_EXPECTED_RETURN` | 범위를 만족하는 값이 없는 입력 오류로 본다. 새 오류 코드를 만들지 않는다 |
| K4 | 유니코드 줄 구분자(U+2028, U+2029)를 줄바꿈으로 보고, 줄바꿈을 받지 않는 제목·픽업 장소에서는 거부하고 LF만 허용하는 취소 사유·공지에서도 거부한다. 공백 제거 전에 검사한다 | 모집 정책 2장의 "제목·장소는 줄바꿈 없음, 취소 사유는 LF만 허용"을 그대로 적용한다. 미구매 사유(Task 6-3)와 같은 방식 |
| K5 | 공지와 복귀 시각 변경의 응답은 모집 상세(담당자 관점) | 마감·취소 API와 같다 |
| K6 | 같은 공지 내용으로 다시 저장해도 수정 시각을 갱신한다 | 담당자가 다시 안내했다는 사실을 참여자에게 보여 준다 |

## 9. 변경 이력

| 일자 | 변경 |
|---|---|
| 2026.11.28 | H1~H14와 보완 사항 확정. Task 7-2 구현 규칙 K1~K6 작성 |
| 2026.11.28 | Task 7-2 구현. 실행 계획과 확인 결과는 [모집 DB 설계](../design/database/recruitment-schema.md) 12.1 |
| 2026.11.28 | K1~K6, 신규 오류 코드(`INVALID_NOTICE`, `RECRUITMENT_ENDED`), API 계약, 기존 모집 정책 수정(줄 구분자) 승인 |
| 2026.11.28 | Task 7-3 검증 반영. 공지 `body`의 JSON 문자열 검증(2.3), 내 활동 파라미터의 빈 값 거부(4.1) 명시. 5장 동시성 표의 "복귀 시각 변경 ↔ OPEN 수정"을 후행 요청도 최신 상태에서 유효할 때만 성공한다고 바로잡음. 비즈니스 규칙은 그대로이고 입력 형식 검증만 강화 |
