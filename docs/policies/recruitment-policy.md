# MIRI 모집 정책

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (R1~R13 사용자 승인 2026.11.27, Task 4-2 구현). 참여자 관련 규칙은 참여·주문 Task에서 구현 |
| 작성일 | 2026.11.26, 확정 2026.11.27 |
| 대상 | 모집글 생성, 목록·상세 조회, 수정, 취소, 수동·시간 마감, 상태 관리 |
| 관련 문서 | [요구사항 정의서](../spec/REQUIREMENTS.md), [상태별 역할 및 행위 허용표](../spec/PERMISSION_MATRIX.md), [DB 논리 설계](../design/database/logical-model.md), [모집 DB 설계](../design/database/recruitment-schema.md), [카페·메뉴 정책](cafe-menu-policy.md), [회원 정책](member-policy.md) |

2026.11.27 팀 회의에 따라 방문 카페를 자유 입력에서 등록된 카페 지점 선택으로 바꿨다([카페·메뉴 정책](cafe-menu-policy.md) 7장). Task 4-2에서 구현했다. 후속 Task에서 연결할 정책은 16장에 모았다.

이 문서는 기존 명세의 확정 사항을 모집 구현에 맞게 구체화한다. 표시는 다음과 같다.

| 표시 | 의미 |
|---|---|
| **(기존)** | 요구사항, 권한표, 논리 설계에서 이미 확정된 내용 |
| **(신규)** | 이 문서에서 제안하고 사용자가 승인한 내용 |
| **(확정 Rn)** | 14장의 결정 항목. 2026.11.27 승인 |

## 1. 범위

| 구분 | 내용 |
|---|---|
| Task 4-2 (구현 완료) | 생성, 목록, 상세, 수정, 수동 마감, 시간 마감(지연 반영), OPEN·CLOSED에서의 취소 |
| 참여·주문 Task에서 구현 | 다른 참여자 존재 시 수정 제한, 참여자의 취소 사유 조회, 주문 수량 변경 |
| 구매 Task에서 구현 | 구매 시작, PURCHASING에서의 취소, 구매 확정, 픽업 완료 |
| 공지·내 활동 Task(7-2)에서 구현 | 마감 이후 예상 복귀 시각 변경(D-13, Q3), 담당자 공지, 내 활동. [공지·내 활동 정책](activity-policy.md) |
| MVP 제외 | 비공개 모집과 공개 여부(REC-12, P1), 모집글 삭제, 관리자 기능 |

- 모집글 삭제 API는 제공하지 않는다. 취소로 종료한다. **(신규)**
- 참여 테이블이 없는 Task 4-2에서는 다른 참여자가 존재할 수 없다. 참여자 관련 제한은 참여 Task에서 테스트와 함께 추가한다.

## 2. 입력 항목과 검증

| 항목 | 필수 | 규칙 | 근거 |
|---|---|---|---|
| 제목 | O | 앞뒤 공백 제거 후 1~40자 | **(확정 R1)** |
| 방문 카페 | O | 활성 카페 지점의 ID(`cafeId`) | **(회의 확정)** 카페·메뉴 DB 사용. 없거나 비활성이면 400 `INVALID_CAFE` |
| 픽업 장소 | O | 앞뒤 공백 제거 후 1~60자 | **(확정 R1)** |
| 모집 마감 시각 | O | 현재 시각 < 마감 시각 ≤ 현재 시각 + 24시간 | 이후 조건은 **(기존)** BP-06. 상한은 **(확정 R2)** |
| 예상 복귀 시각 | O | 마감 시각 < 복귀 시각 ≤ 마감 시각 + 24시간 | 이후 조건은 **(기존)** BP-06. 상한은 **(확정 R2)** |
| 최대 주문 가능 수량 | O | 정수 1~30. 전체 메뉴 주문 수량 합계이며 옵션 수량은 포함하지 않는다 | 1 이상은 **(기존)** BP-04. 30과 정의는 **(확정 R3)** |
| 공개 여부 | – | MVP에서 받지 않는다. 모든 모집은 공개다 | REC-12가 P1 **(확정 R5)** |

**문자열 (신규)**

- 앞뒤 공백을 제거한 뒤 검증하고 제거한 값을 저장한다. 중간 공백은 그대로 둔다.
- 제어 문자(U+0000~U+001F, U+007F~U+009F)와 유니코드 줄 구분자(U+2028, U+2029)가 있으면 거부한다. 취소 사유만 줄바꿈(LF)을 허용하고, CRLF는 LF로 바꿔 저장한다. 줄 구분자는 앞뒤 공백 제거에서 지워지므로 제거 전에 검사한다(Task 7-2, [공지·내 활동 정책](activity-policy.md) K4).
- 길이는 코드 포인트 수로 센다. MySQL `VARCHAR(n)`의 문자 수와 같은 기준이다. Java의 `String.length()`는 이모지를 2자로 센다.
- 픽업 장소는 자유 입력이다 **(기존, BP-01)**. 카페는 등록된 지점 중에서 고른다 **(회의 확정)**.

**시각 (신규)**

- 요청은 오프셋이 있는 ISO-8601 문자열(`2026-12-01T14:20:00+09:00`, `2026-12-01T05:20:00Z`)만 받는다. 오프셋이 없으면 시간대를 알 수 없으므로 거부한다. 숫자 타임스탬프도 거부한다.
- `cafeId`와 `maxQuantity`는 JSON 정수만 받는다. `30.9`, `30.0`, `"30"`, `true`처럼 형식이 다른 값은 변환하지 않고 400 `INVALID_INPUT`이다(Task 4-3).
- 서버는 UTC `Instant`로 저장하고 응답은 UTC(`...Z`)로 보낸다. 표시 시간대(KST)는 프론트엔드가 변환한다.
- "현재 시각"은 서버의 `Clock`(UTC) 값이다 **(기존, BP-05, 논리 설계 5.2)**. 수정·마감·취소는 모집글 행을 잠근 뒤 읽는다.
- 마감 시각이 현재 시각과 같으면 이미 마감된 것이다(`현재 시각 >= 마감 시각`이면 CLOSED).
- 마감·복귀 시각은 초 단위로 자른 뒤 검사하고 저장한다. `closed_at`, `cancelled_at`은 잠금 뒤의 현재 시각을 마이크로초로 자른 값이다.

## 3. 조회 범위

| 구분 | GUEST | MEMBER | HOST | 근거 |
|---|---|---|---|---|
| 공개 목록 | O | O | O | **(기존)** 권한표 5장 |
| 상세 기본 정보 | O, 모든 상태 | O, 모든 상태 | O | **(기존)** 권한표 6장 |
| 담당자 닉네임, 상태, 카페, 장소, 시각, 수량 | O | O | O | **(기존)** |
| 취소 사유 | X | X | O | **(기존)** 권한표 5장. 참여자는 참여 Task에서 추가 |
| 담당자 이메일, 회원 ID | X | X | X | 다른 회원 이메일 비공개 **(기존)**. 회원 ID도 응답하지 않는다 **(신규)** |

**목록 범위 (확정 R4, R12)**

| 목록 | 조건 | 정렬 |
|---|---|---|
| `open` (기본) | 논리 상태 OPEN이며 카페가 판매 중(`cafe.is_active`) | 마감 시각 오름차순, ID 오름차순 |
| `ongoing` | 논리 상태 CLOSED, PURCHASING, PURCHASE_CONFIRMED | 마감 시각 오름차순, ID 오름차순 |

- 프로토타입 게시판의 "지금 모집 중"과 "마감 후 진행 중"을 따른다. COMPLETED와 CANCELLED는 목록에 노출하지 않고 상세 직접 접근만 허용한다.
- 판매 중단 카페의 모집은 주문할 수 없으므로 `open`에서 뺀다(R12). 상세 조회와 진행·취소는 막지 않고, `ongoing`은 카페 판매 여부와 무관하다.
- 작성한 모집과 참여한 모집의 조회는 내 활동 API(`GET /api/members/me/recruitments`)다([공지·내 활동 정책](activity-policy.md) 4장).

## 4. 모집 상태

### 4.1 상태와 전이 (기존)

[권한표](../spec/PERMISSION_MATRIX.md) 2~3장의 6개 상태와 전이표를 따른다. 정의되지 않은 전이와 역방향 전이는 허용하지 않는다. 정원 도달은 상태가 아니다.

| 현재 논리 상태 | 행위 | 다음 상태 | 주체 | 구현 Task |
|---|---|---|---|---|
| 없음 | 작성 | OPEN | 회원 | 4-2 |
| OPEN | 수동 마감 | CLOSED | HOST | 4-2 |
| OPEN | 시간 마감 | CLOSED | 시스템(지연 반영) | 4-2 |
| OPEN | 취소 | CANCELLED | HOST | 4-2 |
| CLOSED | 취소 | CANCELLED | HOST | 4-2 |
| CLOSED | 구매 시작 | PURCHASING | HOST | 6-2a |
| PURCHASING | 취소 | CANCELLED | HOST | 6-2a |
| PURCHASING | 구매 확정 | PURCHASE_CONFIRMED | HOST | 6-2b |
| PURCHASE_CONFIRMED | 픽업 완료 | COMPLETED | HOST | 6-2b |

### 4.2 저장 상태와 논리 상태 (기존, 논리 설계 5.2)

- 저장 상태가 OPEN이고 `현재 시각 >= 마감 시각`이면 논리 상태는 CLOSED다. 나머지는 저장 상태와 같다.
- 모든 권한·상태 검사와 API 응답은 논리 상태를 사용한다. 판정은 `Recruitment`의 한 메서드에서만 한다.
- 조회는 상태를 저장하지 않는다. 거부된 요청도 상태를 바꾸지 않는다.
- 성공하는 전이(취소, 구매 시작)에서 시간 마감을 함께 기록한다. 이때 `closed_at`은 `deadline_at`이다.
- 응답의 마감 시각(`closedAt`)은 저장된 `closed_at`이 있으면 그 값, 시간 마감이면 `deadline_at`, 마감되지 않았으면 null이다. **(신규)**
- 스케줄러를 두지 않는다 **(기존, 논리 설계 8장)**.

### 4.3 상태별 허용 행위 (모집 구현 범위)

| 행위 | OPEN | CLOSED | PURCHASING | PURCHASE_CONFIRMED | COMPLETED | CANCELLED |
|---|---|---|---|---|---|---|
| 목록 노출(`open`) | O (판매 중 카페) | X | X | X | X | X |
| 목록 노출(`ongoing`) | X | O | O | O | X | X |
| 상세 조회 | O | O | O | O | O | O |
| 일반 정보 수정 | △ | X | X | X | X | X |
| 수동 마감 | O | X | X | X | X | X |
| 취소 | O | O | △([구매 정책](purchase-policy.md) 9장) | X | X | X |

## 5. 담당자 권한

- 모집글 작성자가 담당자(HOST)다. 담당자는 바뀌지 않는다 **(기존, BP-02)**.
- 담당자 여부는 세션의 `MemberPrincipal.memberId`와 `recruitment.host_id`를 비교해 판단한다. 요청 본문의 회원 ID를 사용하지 않는다 **(기존, 회원 정책 13장)**.
- 수정, 마감, 취소는 담당자만 할 수 있다. 다른 회원은 403 `ACCESS_DENIED`, 비로그인은 401 `UNAUTHENTICATED`다. **(기존 응답 형식)**
- 회원은 다른 모집글의 상태와 관계없이 새 모집을 작성할 수 있다. 작성 개수 제한은 두지 않는다 **(기존, 권한표 7장)**.

## 6. 수정

- 논리 상태가 OPEN일 때만 담당자가 수정할 수 있다 **(기존)**. 그 밖의 상태는 409 `RECRUITMENT_NOT_OPEN`이다.
- 요청은 수정 화면의 전체 값을 보낸다(전체 교체). 서버는 현재 값과 비교해 **바뀐 항목에만** 수정 제한을 적용한다. 같은 값을 다시 보내는 것은 허용한다. **(신규)**

| 항목 | 다른 참여자 없음 | 다른 참여자 있음 |
|---|---|---|
| 제목 | O | O |
| 방문 카페 | 모집 중이며 주문이 없을 때만 (409 `CAFE_CANNOT_BE_CHANGED`) **(확정 M7)** | X (409 `CAFE_CANNOT_BE_CHANGED`) |
| 픽업 장소 | O | X (409 `RECRUITMENT_HAS_PARTICIPANTS`) |
| 마감 시각 | 현재 시각 이후 | 연장만 가능 (409 `DEADLINE_CANNOT_BE_SHORTENED`) |
| 예상 복귀 시각 | 마감 시각 이후 | 마감 시각 이후 |
| 최대 주문 가능 수량 | 현재 주문 수량 이상 | 현재 주문 수량 이상 (409 `MAX_QUANTITY_BELOW_ORDERED`) |

- **(기존)** 권한표 11장과 BP-06이다. 담당자 본인 주문만 있으면 다른 참여자가 없는 것으로 본다.
- 방문 카페만 예외다. 담당자 본인 주문이 이전 카페의 메뉴를 가리키게 되므로 `ordered_quantity = 0`일 때만 바꿀 수 있다. 바꿀 카페도 활성이어야 한다. 2026.11.27 확정되어 BP-06에 반영했다([카페·메뉴 정책](cafe-menu-policy.md) M7). 주문 등록과의 경합은 모집글 행 잠금으로 직렬화한다.
- 다른 참여자 여부는 잠근 모집글의 `host_id`를 제외한 참여 행이 있는지로 판단한다. 참여 Task에서 구현한다.
- 카페를 바꾸지 않으면 카페 판매 여부를 검사하지 않는다. 판매 중단 카페의 OPEN 모집도 다른 항목은 수정할 수 있다 **(확정 R11)**.
- Task 4-2의 카페 변경 조건은 `ordered_quantity = 0`으로 검사한다. 실제 주문 행과의 일치(I3)는 참여·주문 Task가 완성해야 한다(16장).
- 마감 연장도 "현재 시각보다 이후" 조건을 적용한다. 잠금 후 읽은 현재 시각이 기존 마감 시각 이상이면 이미 CLOSED이므로 수정 자체가 거부된다. 지난 마감은 연장으로 다시 열 수 없다 **(기존, BP-05)**.
- 마감을 연장하면서 복귀 시각을 넘기면, 같은 요청의 복귀 시각이 새 마감 시각보다 이후여야 하므로 거부된다(400 `INVALID_EXPECTED_RETURN`). 담당자는 두 값을 함께 바꿔 보내면 된다. 논리 설계 Q4의 권장안과 같다.
- 최대 수량은 잠근 행의 `ordered_quantity`와 비교한다 **(기존, I2)**.

## 7. 마감

**수동 마감**

- 담당자가 논리 상태 OPEN에서 수행한다. `status = CLOSED`, `closed_at = 현재 시각`을 저장하고 `deadline_at`은 바꾸지 않는다. **(신규)**
- 참여자가 없어도 마감할 수 있다 **(기존, BP-08)**.
- 이미 시간 마감된 모집에 마감을 요청하면 409 `RECRUITMENT_NOT_OPEN`이다. 상태는 저장하지 않는다 **(확정 R6)**.

**시간 마감 (기존)**

- 4.2의 논리 상태로 처리한다. 마감 시각 이후 주문·수정·마감 요청은 논리 상태 CLOSED로 거부된다.

## 8. 취소

- 담당자가 논리 상태 OPEN 또는 CLOSED에서 사유를 입력해 취소한다 **(기존, BP-07)**. 참여자가 있어도 취소할 수 있다.
- 취소 사유는 앞뒤 공백 제거 후 1~200자이며 줄바꿈을 허용한다 **(확정 R7)**.
- `status = CANCELLED`, `cancel_reason`, `cancelled_at = 현재 시각`을 저장한다. 시간 마감 이후의 취소이면 `closed_at = deadline_at`도 함께 저장한다. OPEN에서 취소하면 `closed_at`은 NULL이다.
- 결제 필수 모집은 결제 승인 처리 중(CONFIRMING)인 시도가 있으면 409 `PAYMENT_CONFIRMATION_IN_PROGRESS`로 일시 제한하고, 취소되면 유효 결제의 남은 금액을 전액 환불한다([결제 정책](payment-policy.md) 4·5장, D21, Task 9).
- PURCHASING의 취소는 [구매 정책](purchase-policy.md) 9장을 따른다(Task 6-2a). 기록된 실제 구매가 없고 `confirmNoPurchase: true`를 보내야 한다. PURCHASE_CONFIRMED 이후와 CANCELLED의 취소 요청은 409 `RECRUITMENT_CANNOT_BE_CANCELLED`다.
- 취소된 모집은 다시 열 수 없다 **(기존)**. 참여 행은 삭제하지 않는다. 참여자가 취소 사유를 보고 내 활동에서 다시 찾기 위해서다.

## 9. 주문 수량

- 정원은 전체 메뉴 주문 수량의 합계이며 담당자 본인 주문을 포함한다 **(기존, BP-04)**. 음료뿐 아니라 디저트 등 모든 메뉴의 수량을 더하고, 옵션 수량(샷 추가 등)은 포함하지 않는다 **(확정 R3)**.
- `ordered_quantity`는 주문 품목 수량의 합을 저장한 통제된 중복이다. 생성 시 0이고, 주문 변경과 같은 트랜잭션에서만 갱신한다 **(기존, 논리 설계 3장·I3)**.
- 범위는 DB CHECK(`0 <= ordered_quantity <= max_quantity`)가 최종 방어선이다. 서비스는 잠근 행의 값으로 먼저 검사하고 409를 반환한다.
- 남은 수량(`remainingQuantity`)은 `max_quantity - ordered_quantity`로 계산하며 저장하지 않는다. 정원 도달 여부도 계산한다.
- 모집 Task는 `ordered_quantity`를 바꾸지 않는다. 참여 Task가 `Recruitment`의 수량 변경 메서드를 사용한다.

## 10. 참여·주문 도메인과의 연계

| 연계 | 방식 |
|---|---|
| 주문 가능 여부 | 모집글 행을 잠근 뒤 논리 상태가 OPEN인지 확인한다 |
| 정원 | 잠근 행의 `ordered_quantity`와 `max_quantity`로 검사하고 같은 트랜잭션에서 갱신한다 |
| 다른 참여자 여부 | 참여 행 중 `member_id != host_id`가 있는지 |
| 역할 | HOST는 `host_id`, PARTICIPANT는 참여 행 존재로 계산한다 **(기존, 논리 설계 3장)** |
| 취소 사유 공개 | CANCELLED 상태에서 HOST와 참여 행이 있는 회원 |
| 판매 중단 카페 | 신규 모집과 이 카페로의 변경은 400 `INVALID_CAFE`. 기존 모집의 조회·취소는 가능하고, 신규 주문과 수량 증가만 막는다 **(확정, [카페·메뉴 정책](cafe-menu-policy.md) 4.5)** |
| 삭제 | 참여·주문 FK는 `ON DELETE RESTRICT`. 모집글을 삭제하지 않으므로 연쇄 삭제가 필요 없다 |

## 11. 동시성과 트랜잭션

- 수정, 마감, 취소, (이후) 주문과 구매는 **트랜잭션의 첫 DB 작업으로 모집글 행을 쓰기 잠금**한다 **(기존, 논리 설계 5.3)**.
- 현재 시각은 잠금을 얻은 뒤 읽는다. 대기 중에 마감 시각이 지나면 대기 후의 시각으로 판정한다.
- 생성은 기존 행을 바꾸지 않으므로 잠그지 않는다. 조회는 잠그지 않는다.
- 같은 모집글에 대한 요청은 잠금 순서대로 처리되고, 뒤의 요청은 앞의 결과를 보고 검사한다.

| 동시 요청 | 결과 |
|---|---|
| 마감 ↔ 주문 | 먼저 잠근 쪽이 처리된다. 마감이 먼저면 주문은 409 |
| 최대 수량 축소 ↔ 주문 | 어느 순서든 최종 `ordered_quantity <= max_quantity` |
| 마감 연장 ↔ 시간 마감 | 잠금 후 시각이 마감 이후면 연장 거부. 재활성화 없음 |
| 마감 → 취소 (마감이 먼저 잠금) | 둘 다 성공한다. CLOSED에서도 취소할 수 있으므로 최종 상태는 CANCELLED이고 `closed_at`이 남는다 |
| 취소 → 마감 (취소가 먼저 잠금) | 마감은 409 `RECRUITMENT_NOT_OPEN`이다. 최종 상태는 CANCELLED이고 `closed_at`은 NULL이다 |
| 취소 ↔ 취소 | 뒤의 요청은 409 `RECRUITMENT_CANNOT_BE_CANCELLED` |
| 수정 ↔ 수정 | 순서대로 적용. 뒤의 요청이 최종값 |

- 격리 수준은 기본값 REPEATABLE READ, `@Version`은 사용하지 않는다 **(기존)**.
- 잠금 대기 초과나 교착은 재시도하지 않고 503 `SERVICE_UNAVAILABLE`로 응답한다. 행 우선 잠금이므로 교착은 예상하지 않는다. **(신규)**
- MySQL 8.4의 잠금 대기 초과(오류 1205)는 Spring에서 `CannotAcquireLockException`(`PessimisticLockingFailureException`의 하위)으로 변환된다 [실측]. `GlobalExceptionHandler`는 `PessimisticLockingFailureException`만 503으로 바꾸고 다른 DB 예외는 500으로 둔다.

## 12. API

변경 요청에는 CSRF 헤더가 필요하다. 인증은 세션과 `MemberPrincipal`, 오류는 `{"code","message"}`를 사용한다 **(기존, 회원 정책 21장)**.

| API | 접근 | 요청 | 성공 |
|---|---|---|---|
| `POST /api/recruitments` | `ROLE_USER` | 12.1 | 201 상세 응답, `Location` 헤더 |
| `GET /api/recruitments` | 모두 | `scope`, `page`, `size` | 200 목록 응답 |
| `GET /api/recruitments/{id}` | 모두 | | 200 상세 응답 |
| `PUT /api/recruitments/{id}` | HOST | 12.1과 같음 | 200 상세 응답 |
| `POST /api/recruitments/{id}/close` | HOST | 본문 없음 | 200 상세 응답 |
| `POST /api/recruitments/{id}/cancel` | HOST | `{"reason", "confirmNoPurchase"}`. `confirmNoPurchase`는 PURCHASING 취소에만 필요(Task 6-2a) | 200 상세 응답 |
| `PUT /api/recruitments/{id}/notice` | HOST | `{"body"}`. OPEN~PURCHASE_CONFIRMED (Task 7-2) | 200 상세 응답 |
| `PATCH /api/recruitments/{id}/expected-return` | HOST | `{"expectedReturnAt"}`. OPEN~PURCHASE_CONFIRMED (Task 7-2) | 200 상세 응답 |

- 목록·상세 GET은 비로그인에게도 허용한다. `SecurityConfig`의 `/api/**` 인증 규칙 앞에 `GET /api/recruitments`, `GET /api/recruitments/*`만 허용했다.
- 마감과 취소는 상태 전이이므로 `PATCH status` 대신 행위별 POST를 사용한다. 행위마다 조건과 오류가 다르기 때문이다. **(신규)**

### 12.1 요청

```json
{
  "title": "세미나 끝나고 커피 사러 가요",
  "cafeId": 1,
  "pickupPlace": "AI공학관 2층 세미나실 앞",
  "deadlineAt": "2026-12-01T14:20:00+09:00",
  "expectedReturnAt": "2026-12-01T14:50:00+09:00",
  "maxQuantity": 6
}
```

### 12.2 상세 응답

```json
{
  "recruitmentId": 1,
  "title": "세미나 끝나고 커피 사러 가요",
  "cafe": { "cafeId": 1, "name": "테스트커피 가천대점", "active": true },
  "pickupPlace": "AI공학관 2층 세미나실 앞",
  "deadlineAt": "2026-12-01T05:20:00Z",
  "expectedReturnAt": "2026-12-01T05:50:00Z",
  "maxQuantity": 6,
  "orderedQuantity": 0,
  "remainingQuantity": 6,
  "status": "OPEN",
  "hostNickname": "kim",
  "viewerRole": "HOST",
  "createdAt": "2026-12-01T04:50:00Z",
  "closedAt": null,
  "purchaseStartedAt": null,
  "confirmedAt": null,
  "completedAt": null,
  "cancelledAt": null,
  "cancelReason": null,
  "notice": null
}
```

- `status`는 논리 상태다.
- `viewerRole`은 `GUEST`, `MEMBER`, `PARTICIPANT`, `HOST` 중 하나다. 담당자는 본인 주문이 있어도 `HOST`다. 프론트엔드의 버튼 표시용이며 서버는 매 요청에서 권한을 다시 검사한다. **(신규, `PARTICIPANT`는 Task 5-2a)**
- `cancelReason`은 볼 수 없는 사용자에게 null이다.
- `purchaseStartedAt`, `confirmedAt`, `completedAt`은 구매 시작·확정·완료 시각이며 해당 전이 전에는 null이다(Task 6-2a, [구매 정책](purchase-policy.md)).
- `notice`는 담당자 공지(`{body, updatedAt}`)다. HOST와 PARTICIPANT에게만 값이 있고, 공지가 없거나 볼 수 없는 사용자에게는 null이다(Task 7-2, [공지·내 활동 정책](activity-policy.md) 2.2).
- `cafe.active`는 카페의 판매 여부다. 모집 참여 가능 여부 전체를 뜻하지 않는다. 상태, 정원, 참여 여부는 따로 판단한다 **(확정 R13)**.

### 12.3 목록

`GET /api/recruitments?scope=open&page=0&size=20`

| 파라미터 | 기본값 | 규칙 |
|---|---|---|
| `scope` | `open` | `open`, `ongoing` **(확정 R4)** |
| `page` | 0 | 0 이상 |
| `size` | 20 | 1~50. `page × size`가 int 범위를 넘으면 400 |

```json
{
  "items": [
    {
      "recruitmentId": 1,
      "title": "세미나 끝나고 커피 사러 가요",
      "cafe": { "cafeId": 1, "name": "테스트커피 가천대점", "active": true },
      "pickupPlace": "AI공학관 2층 세미나실 앞",
      "deadlineAt": "2026-12-01T05:20:00Z",
      "expectedReturnAt": "2026-12-01T05:50:00Z",
      "maxQuantity": 6,
      "orderedQuantity": 4,
      "remainingQuantity": 2,
      "status": "OPEN",
      "hostNickname": "kim"
    }
  ],
  "page": 0,
  "size": 20,
  "hasNext": false
}
```

- 전체 개수 대신 `hasNext`만 준다. 다음 페이지 확인을 위해 `size + 1`건을 조회한다. 게시판은 "더 보기" 방식으로 충분하고 COUNT 쿼리가 필요 없다. **(신규)**
- 페이지 사이에 마감 시각이 지나면 항목이 다음 페이지에서 빠지거나 중복될 수 있다. 게시판 용도에서 허용한다.

### 12.4 검증 순서

1. 인증(401), CSRF(403)
2. 요청 형식과 필수값(400 `INVALID_INPUT`)
3. 현재 시각과 무관한 입력 규칙(400): 제목, 장소, 복귀 시각(마감 이후, 마감부터 24시간 이내), 최대 수량 범위 순
4. 모집글 잠금, 존재(404), 담당자(403). 생성은 해당 없음
5. 논리 상태(409)
6. 현재 시각이 필요한 규칙: 마감 시각(400 `INVALID_DEADLINE`)
7. 카페 존재와 활성(400 `INVALID_CAFE`). 수정에서는 카페가 바뀐 경우만
8. 수정 제한(409): 카페(주문 존재), 장소, 마감 단축, 최대 수량과 현재 주문 수량

여러 값이 잘못되면 이 순서로 첫 오류만 반환한다. 회원가입과 같은 방식이다. 현재 시각이 필요한 검사를 잠금 뒤에 두는 이유는 11장과 같다.

## 13. 오류 코드

| 상태 | code | 상황 |
|---|---|---|
| 400 | `INVALID_INPUT` | 필수값 누락, 잘못된 JSON, 정수가 아닌 숫자 필드, 오프셋 없는 시각이나 숫자 타임스탬프, 잘못된 `scope`·`page`·`size` |
| 400 | `INVALID_RECRUITMENT_TITLE` | 제목 규칙 위반 |
| 400 | `INVALID_CAFE` | 없거나 비활성인 카페 지점 |
| 400 | `INVALID_PICKUP_PLACE` | 장소 규칙 위반 |
| 400 | `INVALID_DEADLINE` | 마감 시각이 현재 이전이거나 24시간 초과 |
| 400 | `INVALID_EXPECTED_RETURN` | 복귀 시각이 마감 이전이거나 범위 초과 |
| 400 | `INVALID_MAX_QUANTITY` | 1~30 범위 밖 |
| 400 | `INVALID_CANCEL_REASON` | 취소 사유 규칙 위반 |
| 401 | `UNAUTHENTICATED` | 로그인 필요 |
| 403 | `ACCESS_DENIED` | 담당자가 아님. 서비스가 반환하며 보안 필터의 403과 같은 코드·문구 |
| 404 | `RECRUITMENT_NOT_FOUND` | 없는 모집글 |
| 409 | `RECRUITMENT_NOT_OPEN` | OPEN이 아닌 모집의 수정·마감 |
| 409 | `RECRUITMENT_CANNOT_BE_CANCELLED` | 취소할 수 없는 상태 |
| 409 | `CAFE_CANNOT_BE_CHANGED` | 주문이 있어 카페 변경 불가 (M7) |
| 409 | `RECRUITMENT_HAS_PARTICIPANTS` | 담당자 외 참여자가 있어 장소 변경 불가 (Task 5-2a) |
| 409 | `DEADLINE_CANNOT_BE_SHORTENED` | 담당자 외 참여자가 있어 마감 단축 불가 (Task 5-2a) |
| 409 | `MAX_QUANTITY_BELOW_ORDERED` | 현재 주문 수량보다 작은 최대 수량 |
| 400 | `INVALID_NOTICE` | 공지 규칙 위반 (Task 7-2) |
| 409 | `RECRUITMENT_ENDED` | 종료된 모집의 공지·복귀 시각 변경 (Task 7-2) |
| 503 | `SERVICE_UNAVAILABLE` | 잠금 대기 초과, 교착 |

- 메시지는 `ErrorCode`에 있다. 권한표 18장의 안내 문구를 기준으로 했다.

## 14. 결정 항목 (2026.11.27 사용자 승인)

Task 4-1의 권장안을 R1~R13 모두 승인했다. 승인 시 다음을 명확히 했다.

- R2: 현재 시각 < 마감 시각 ≤ 현재 시각 + 24시간, 마감 시각 < 복귀 시각 ≤ 마감 시각 + 24시간
- R3: 최대 수량은 음료 잔 수가 아니라 전체 메뉴 주문 수량 합계 30개. 옵션 수량은 포함하지 않는다
- R12: `open`에서만 제외한다. 상세 조회와 진행·취소는 막지 않고 `ongoing` 범위는 그대로다
- R13: `cafe.active`는 모집 참여 가능 여부 전체를 뜻하지 않는다

아래 표의 "권장안"이 승인된 결정이다.

### 14.1 R1~R10

| # | 결정할 사항 | 선택지 | 권장안 | 권장 이유 | 구현 영향 |
|---|---|---|---|---|---|
| R1 | 제목·픽업 장소 길이 (D-03, Q5) | ① 40·60자 ② 다른 길이 | ① | 프로토타입 입력 제한과 같다. 카페는 선택 항목이 되어 제외됐다 | `VARCHAR(40)`·`VARCHAR(60)`, 입력 정책 클래스 |
| R2 | 마감·복귀 시각 상한 | ① 현재+24시간, 마감+24시간 ② 상한 없음 | ① | 커피 공동 주문은 당일 거래다. 잘못된 날짜 입력으로 몇 달짜리 모집이 생기는 것을 막는다 | 검증 2개와 `INVALID_DEADLINE`·`INVALID_EXPECTED_RETURN`의 경계 테스트 |
| R3 | 최대 주문 수량 상한 | ① 30개 ② 상한 없음 ③ 다른 값 | ① 전체 메뉴 주문 수량 합계 30개, 옵션 수량 제외 | 프로토타입 상한이며 한 사람이 들고 올 수 있는 양의 현실적 한도다 | 서버 검증만. DB CHECK는 하한(1)만 |
| R4 | 목록 범위 (D-04, Q6) | ① `open` + `ongoing` ② `open`만 | ① | 프로토타입 게시판이 "마감 후 진행 중"을 보여 준다. 참여자가 아닌 사용자도 진행 상황을 볼 수 있다 | ②면 `scope` 파라미터와 `ongoing` 쿼리가 빠져 구현이 줄어든다 |
| R5 | 공개 여부 (BP-06 입력 항목, REC-12는 P1) | ① 지금 받지 않고 모두 공개 ② 컬럼만 미리 추가 | ① | P1(비공개 모집)은 초대 코드(D-10)와 함께 설계해야 한다. 지금 컬럼만 만들면 의미 없는 값이 저장된다 | P1 착수 시 `ALTER TABLE`로 추가 |
| R6 | 시간 마감 뒤 수동 마감 요청 | ① 409 `RECRUITMENT_NOT_OPEN` ② 200(이미 마감) | ① | 다른 상태 전이와 같은 규칙이고, 상태를 저장하지 않는다는 원칙(논리 설계 5.2)을 지킨다 | 테스트 1개. 화면은 마감 버튼을 숨기면 된다 |
| R7 | 취소 사유 길이 | ① 1~200자, 줄바꿈 허용 ② 다른 길이 | ① | 짧은 안내로 충분하다. 공지(NTC)와 길이를 맞출 필요는 없다 | `VARCHAR(200)`, 줄바꿈만 허용하는 제어 문자 검사 |
| R8 | 수정 방식 | ① `PUT` 전체 교체, 바뀐 항목만 제한 검사 ② `PATCH` 부분 수정 | ① | 수정 화면이 전체 값을 보낸다. null과 "변경 없음"을 구분할 필요가 없어 검증이 단순하다 | 요청 DTO 하나로 작성·수정 공용 |
| R9 | 마감 이후 예상 복귀 시각 변경 (D-13, Q3) | ① 공지·픽업 Task에서 결정 ② 모집 구현 Task에 포함 | ① | 지연 표시 방식이 정해지지 않았다. 마감 전 수정은 R8로 이미 가능하다 | 모집 구현 Task는 OPEN에서만 수정 허용 |
| R10 | V4의 컬럼 범위 ([모집 DB 설계](../design/database/recruitment-schema.md) S1) | ① 이번 Task 컬럼만 ② 논리 모델 전체 | ① | 공지·구매 컬럼의 값과 타입(Q7, Q8, M8)이 미정이다. 영수증 컬럼(`confirm_path`, `analysis_usage`)은 2차 마일스톤이다 | 공지·구매 Task에서 `ALTER TABLE ... ADD COLUMN`. `ck_recruitment_closed_at`은 그대로 유효 |

### 14.2 R11~R13 (Task 4-1에서 추가)

판매 중단 카페 정책([카페·메뉴 정책](cafe-menu-policy.md) 4.5, CAT-06)이 정하지 않은 부분이다.

| # | 결정할 사항 | 선택지 | 권장안 | 권장 이유 | 구현 영향 |
|---|---|---|---|---|---|
| R11 | 판매 중단 카페의 OPEN 모집에서 카페 외 항목(제목, 장소, 시각, 최대 수량) 수정 | ① 허용(카페를 바꾸는 경우만 활성 검사) ② 수정 전체 금지 | ① | 4.5는 신규 주문 증가만 막는다. 수정을 막으면 담당자가 활성 카페로 옮기는 것도 막힌다. 최대 수량을 늘려도 신규 주문이 막혀 있어 영향이 없다 | 검증 순서 7번(카페가 바뀐 경우만 검사) 그대로 |
| R12 | 판매 중단 카페의 모집을 `open` 목록에 보여 줄지 | ① `open` 목록에서 제외 ② 그대로 노출 | ① | 주문할 수 없는 모집이 "모집 중"에 보이면 사용자가 참여를 시도했다가 실패한다. 상세와 `ongoing`, 내 활동에서는 볼 수 있다 | `open` 목록 쿼리에 `cafe.is_active` 조건 추가. 카페는 이미 `JOIN FETCH`하므로 쿼리 수는 같다 |
| R13 | 상세·목록 응답에 주문 가능 여부를 알릴지 | ① `cafe.active` 필드 추가 ② 추가하지 않음 | ① | 화면이 참여 버튼을 숨기고 안내할 근거가 필요하다. 서버는 주문 요청마다 다시 검사한다 | 응답 `cafe: {cafeId, name, active}` |

### 14.3 해결된 사항 (참고)

| 항목 | 결과 | 근거 |
|---|---|---|
| 방문 카페 입력 방식 | 활성 카페 지점 선택(`cafeId`) | 회의 확정, CAT, BP-01 |
| 카페 변경 조건 | 모집 중이며 주문이 없을 때만(`ordered_quantity = 0`), 바꿀 카페는 활성 | M7, BP-06 |
| 판매 중단 카페에 신규 모집 생성 | 불가(400 `INVALID_CAFE`) | 4.5, CAT-06 |
| 판매 중단 카페의 기존 모집 조회·취소 | 가능 | 4.5, CAT-06 |
| R1의 카페명 길이 | 제외(선택 항목) | Task 3-1 |
| 영수증 관련 컬럼 | 1차 MVP에서 만들지 않음 | MVP §6.4 |

## 15. 변경 이력

| 일자 | 변경 |
|---|---|
| 2026.11.26 | Task 3-1 설계 초안 작성 (잠정) |
| 2026.11.27 | 팀 회의 반영: 방문 카페를 카페 지점 선택(`cafeId`)으로 변경, 카페 변경 조건(M7), `INVALID_CAFE`·`CAFE_CANNOT_BE_CHANGED`. 구현 Task를 카페·메뉴 다음으로 조정, 마이그레이션 번호 V4 (잠정) |
| 2026.11.27 | Task 4-1 검토: 14장을 결정 항목 형식(선택지·권장 이유·구현 영향)으로 재정리, 판매 중단 카페 관련 R11~R13 추가, 해결된 사항 분리 (잠정) |
| 2026.11.27 | Task 4-3: 동시성 표를 잠금 획득 순서별로 수정(마감 → 취소는 둘 다 성공), JSON 입력 형식 검증 추가(17장) |
| 2026.11.27 | R1~R13 승인으로 확정. R2·R3·R12·R13 정의 명확화, Task 4-2 구현 결과(잠금 예외 변환, 목록 범위, `cafe.active`) 반영, 16장 후속 연결 사항 추가 |
| 2026.11.28 | Task 6-2a: PURCHASING 취소(`confirmNoPurchase`), 상세 응답의 구매 시각 3개, 구매 관련 오류 코드는 [구매 정책](purchase-policy.md)으로 연결 |
| 2026.11.28 | Task 6-2b: 구매 확정과 픽업 완료 구현으로 16장 구매 항목 완료 |
| 2026.11.28 | Task 7-2: R9 해소(마감 이후 복귀 시각 변경), 공지·복귀 시각 API와 오류 코드 연결, 문자열의 유니코드 줄 구분자 거부(2장), 상세 응답의 `notice` |
| 2026.12.08 | Task 9: 8장에 결제 필수 모집의 승인 처리 중 취소 제한과 취소 시 전액 환불 연결([결제 정책](payment-policy.md)). 상세 응답의 `paymentRequired` |

## 16. 후속 Task에서 연결할 정책

| 대상 Task | 연결할 내용 | 현재 상태 |
|---|---|---|
| 참여·주문 | 주문 트랜잭션도 모집글 행을 먼저 잠그고(`findByIdForUpdate`) 잠금 뒤의 시각으로 논리 상태 OPEN을 확인 | 완료 (Task 5-2a) |
| 참여·주문 | `ordered_quantity`를 품목 수량의 합으로 같은 트랜잭션에서 갱신하는 `Recruitment` 메서드 추가. 정원 초과는 409, CHECK는 최종 방어선 | 완료: `Recruitment.changeOrderedQuantity` (Task 5-2a) |
| 참여·주문 | 카페 변경 조건(M7)을 실제 주문 존재로 완성. 주문 등록과 카페 변경은 모집글 행 잠금으로 직렬화 | 완료: 참여에는 품목이 항상 있고 수량을 같은 트랜잭션에서 갱신하므로 `ordered_quantity = 0`이 "주문 없음"과 같다 (Task 5-2a) |
| 참여·주문 | 다른 참여자가 있으면 장소 변경 금지, 마감 단축 금지(`RECRUITMENT_HAS_PARTICIPANTS`, `DEADLINE_CANNOT_BE_SHORTENED`) | 완료 (Task 5-2a) |
| 참여·주문 | 판매 중단 카페의 기존 모집에서 신규 주문·수량 증가 금지, 철회·감소 허용([카페·메뉴 정책](cafe-menu-policy.md) 4.5) | 완료: [참여·주문 정책](order-policy.md) 5장 (Task 5-2a) |
| 참여·주문 | `viewerRole`에 `PARTICIPANT` 추가, 참여자에게 취소 사유 공개 | 완료 (Task 5-2a). 로그인한 비담당자의 상세 조회는 참여 여부 확인 쿼리가 1개 늘어난다 |
| 구매 | 구매 시작(CLOSED → PURCHASING, 시간 마감이면 `closed_at = deadline_at` 기록), PURCHASING 취소, 구매 확정, 픽업 완료. 구매 시각 컬럼은 `ALTER TABLE`로 추가 | 완료: 구매 시작, PURCHASING 취소, 구매 시각 컬럼(V6)은 Task 6-2a, 구매 확정과 픽업 완료(`POST /api/recruitments/{id}/complete`)는 Task 6-2b. [구매 정책](purchase-policy.md) |
| 공지·픽업 | 마감 이후 예상 복귀 시각 변경(R9, Q3), 담당자 공지 컬럼 | 완료 (Task 7-2, V7). [공지·내 활동 정책](activity-policy.md) 2·3장 |
| 내 활동 | 작성한 모집 조회(`idx_recruitment_host` 사용) | 완료 (Task 7-2). 참여한 모집은 `idx_participation_member`. [공지·내 활동 정책](activity-policy.md) 4장 |

## 17. JSON 입력 형식 검증 (Task 4-3)

Jackson의 기본 설정은 형식이 다른 값을 조용히 바꾼다. `maxQuantity: 30.9`는 30이 되고, `"30"`은 30이 되며, 숫자 타임스탬프는 시각이 된다. 정책 검증(1~30, 시각 범위)은 바뀐 값으로 통과하므로 형식 자체를 막아야 한다.

| 필드 | 허용 | 거부 (400 `INVALID_INPUT`) |
|---|---|---|
| `cafeId`, `maxQuantity` | JSON 정수 토큰 | 실수(`30.9`, `30.0`), 숫자 문자열(`"30"`), boolean, 범위 초과 |
| `deadlineAt`, `expectedReturnAt` | 오프셋이 있는 ISO-8601 문자열 | 숫자 타임스탬프, 오프셋 없는 문자열, 날짜만 있는 문자열 |

**구현:** 전역 Jackson 설정을 바꾸지 않고 `RecruitmentRequest`의 해당 필드에만 `@JsonDeserialize(using = ...)`를 붙였다. 역직렬화기는 `recruitment.dto.StrictJsonDeserializers`에 있다. 토큰 종류(`VALUE_NUMBER_INT`, `VALUE_STRING`)를 먼저 확인하고, 맞지 않으면 `DeserializationContext.handleUnexpectedToken`으로 Jackson 예외를 낸다. 이 예외는 `HttpMessageNotReadableException`이 되어 기존 공통 오류 처리에서 400 `INVALID_INPUT`이 된다. null은 역직렬화기를 거치지 않으므로 필수 여부는 `@NotNull`이 검사한다.

**Task 5에서 적용:** 참여·주문 요청의 `menuId`, `optionIds`의 각 원소, `quantity`도 같은 문제가 있다. 이 클래스를 공통 패키지로 옮기지 말고, 주문 DTO에 필요한 역직렬화기를 같은 방식(토큰 확인 → `handleUnexpectedToken`)으로 두고 위와 같은 회귀 테스트(`30.9`, `30.0`, `"30"`, `true`)를 함께 작성한다. 두 도메인에서 같은 코드가 반복되어 관리 비용이 생기면 그때 공통화를 검토한다.
