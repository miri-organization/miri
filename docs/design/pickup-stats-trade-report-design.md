# Task 10-2·10-3 픽업 실적과 거래 신고 구현 기록

승인 설계는 `feedback-improvement-design.md`(§3.2, §3.3, §4의 05–07, §5, §6, §8.5)다. 이 문서는 구현하면서 정한 세부 사항과 근거를 남긴다.

## 1. 픽업 실적(Task 10-2)

### 1.1 집계 기준

정산 몫(`settlement`) 한 건의 최초 수령 시각(`received_at IS NOT NULL`)을 담당자 제공 1회, 그 결제 회원 수령 1회로 센다. 별도 실적 테이블 없이 조회할 때마다 센다.

| 경우 | 집계 | 근거 |
|---|---|---|
| 양수 정산 몫의 A7 | 제공 +1, 수령 +1 | `received_at` 최초 저장 |
| 같은 몫의 A7 재요청 | 변화 없음 | `confirmReceipt`가 409 `PICKUP_ALREADY_CONFIRMED`로 아무것도 바꾸지 않는다 |
| 미결제(구매 시작 시 제외), 전량 미구매, 요청 금액 0원, 결제 없는 모집 | 없음 | 정산 몫이 생기지 않는다 |
| A8 미수령 신고만, 미응답, 담당자 모집 완료만 | 없음 | 수령 시각이 없다 |
| A8 뒤 A7, 환불 실패 보류 중 A7, 포인트 예약 만료 뒤 A7 | 반영 | A7이 수령 시각을 기록한다. 환불·정산·모집 상태와 무관 |

담당자에게는 결제가 없어 정산 몫이 생기지 않는다. 그래도 자기 거래를 세지 않도록 결제 회원과 모집 담당자가 같은 행은 쿼리에서 제외했다.

### 1.2 구현

- `activity/repository/PickupStatsRepository`: `Settlement`에 대한 읽기 전용 Spring Data 리포지토리. 결제 패키지(Task 9 소유) 파일을 바꾸지 않으려고 activity 패키지에 두었다. 쿼리는 기존 인덱스(`idx_recruitment_host`, `idx_payment_recruitment_status`, `idx_payment_member`, `uk_settlement_payment`)를 탄다.
- `activity/service/PickupStatsService`: 읽기 트랜잭션 하나에서 두 건수를 센다. DB에 쓰지 않는다.
- `activity/controller/PickupStatsController`: 태그 `픽업 실적`.

### 1.3 API

| 요청 | 응답 | 권한·오류 |
|---|---|---|
| `GET /api/members/me/pickup-stats` | 200 `{"providedPickupCount": 3, "receivedPickupCount": 2}` | 로그인 본인. `X-Miri-Expected-Actor` 필요(ActorBinding에 추가) |
| `GET /api/recruitments/{id}/pickup-stats/host` | 같은 형식(모집 담당자의 값) | 로그인 회원 누구나. 모집 상세는 존재하는 모든 모집을 공개하므로 모집이 없을 때만 404 `RECRUITMENT_NOT_FOUND`. `/api/recruitments/` 아래라 계정 일치 헤더 대상 |

- 두 값이 모두 0이면 화면은 "확인된 픽업 이력 없음"을 표시한다.
- 응답에는 점수, 완료율, 회원 ID, 닉네임, 이메일이 없다. 담당자 닉네임은 모집 상세가 이미 준다.
- 비로그인은 401이다. `GET /api/recruitments/*`의 비로그인 허용 규칙은 한 단계 경로에만 맞고, 이 경로는 회원 전용 규칙을 따른다. 게스트 화면은 호출하지 않는다.

## 2. 일반 거래 신고(Task 10-3)

### 2.1 신고 정책

- **거래 = 양수 정산 몫 한 건.** 비담당 참여자는 자기 정산 몫으로 담당자를 신고한다. 담당자는 결제 현황(A6)의 `participationId`로 그 참여자를 신고한다.
- **피신고자를 입력으로 받지 않는다.** 서버가 정산 몫에서 상대방을 정한다. 요청에 `reporterId`·`reportedId`를 넣어도 무시하므로 임의 회원은 신고할 수 없다.
- 정산 몫·신고자 방향당 한 건이다. 담당자와 참여자가 서로 신고하면 각각 한 건이다.
- 구매 확정(`PURCHASE_CONFIRMED`)과 완료(`COMPLETED`) 모집에서만 받는다. 별도 접수 기한은 없다.
- 사유는 `NO_SHOW`, `ORDER_MISMATCH`, `INAPPROPRIATE_CONDUCT`, `OTHER`다.
- 설명은 앞뒤 공백을 제거한 뒤 1~300자(코드 포인트)이고, 줄바꿈(LF·CR·U+2028·U+2029)과 제어 문자를 쓸 수 없다. 미수령 사유(A8)·미구매 사유(G7)와 같은 규칙이다. 저장과 표시는 일반 텍스트다.
- 접수는 신고 INSERT뿐이다. 정산 보류·환불·A8·포인트·픽업 실적을 바꾸지 않는다. 신고 목록·수정·취소·심사·자동 제재는 없다.

### 2.2 검증 순서와 오류

| 순서 | 조건 | 응답 |
|---|---|---|
| 1 | 사유·설명 규칙, JSON 형식(숫자 사유, 문자열 ID 등), 필드 누락 | 400 `INVALID_INPUT` |
| 2 | 모집 행 잠금·존재 | 404 `RECRUITMENT_NOT_FOUND` |
| 3 | 역할별 대상 선택(담당자의 `participationId` 누락, 참여자의 `participationId` 지정) | 400 `INVALID_INPUT` |
| 4 | 모집 상태가 PURCHASE_CONFIRMED·COMPLETED가 아님(모집 중·구매 중·취소) | 409 `TRADE_REPORT_NOT_ACTIONABLE` |
| 5 | 거래 근거 없음: 비참여자, 미결제·0원·전량 미구매, 다른 모집이나 담당자 본인의 참여, 없는 참여 | 404 `TRADE_NOT_FOUND` |
| 6 | 같은 방향 중복 | 409 `TRADE_REPORT_ALREADY_EXISTS`(신고 내용 없음) |
| - | 성공 | 201 `{"reportId": 21}` |

- 없는 모집은 다른 모집 API처럼 `RECRUITMENT_NOT_FOUND`로 응답한다. 모집의 존재는 상세가 이미 공개하는 정보이고, 설계의 `TRADE_NOT_FOUND`는 그 모집 안의 거래 근거에 썼다.
- 상태 검사(4)를 거래 근거(5)보다 먼저 한다. A7과 같은 순서다.

### 2.3 동시성

모집 행 잠금(`SELECT … FOR UPDATE`)이 트랜잭션의 첫 DB 동작이다. 그래서 같은 모집의 신고는 직렬화되고, 잠금 뒤의 중복 조회가 먼저 커밋된 같은 방향 신고를 보고 409로 끝난다. 동시 요청과 네트워크 오류 뒤 재전송도 한 건만 남는다. `UNIQUE(settlement_id, reporter_id)`는 최종 방어선이며 서비스는 이 제약 위반을 따로 번역하지 않는다. 모든 신고 쓰기가 같은 잠금을 거치므로 정상 경로에서는 위반이 생기지 않는다. 포인트 계정은 잠그지 않는다.

### 2.4 스키마(V13)

`trade_report(id, settlement_id FK, reporter_id FK, reported_id FK, reason_code, detail VARCHAR(300), created_at)`.

- 제약: `uk_trade_report_settlement_reporter`, `ck_trade_report_parties`(신고자 ≠ 피신고자), `ck_trade_report_reason`, `ck_trade_report_detail`(1~300자).
- FK는 모두 `ON DELETE RESTRICT`다. 피신고자가 그 거래의 상대방인지는 DB로 표현하지 않고 서비스가 검증한다.
- `main` `48543a9`에 V12 다음으로 반영됐다. 영수증 분석은 V14, 구매 확정 요약은 V15로 계획한다. [영수증 분석 DB 설계](receipt-analysis-persistence.md#2-db-마이그레이션v14)

## 3. 프론트엔드 연동

- 내 정보: `GET /api/members/me/pickup-stats`. 두 값이 0이면 "확인된 픽업 이력 없음"을 표시한다.
- 로그인한 모집 상세: `GET /api/recruitments/{id}/pickup-stats/host`로 담당자 닉네임 옆에 제공·수령 요약을 붙인다. 게스트는 호출하지 않는다.
- 신고: 참여자는 자기 정산 몫이 있을 때(내 결제 상태 A4의 `settlement`가 있을 때), 담당자는 A6의 양수 정산 행에서 폼을 연다. 201이면 "접수됨", 409 `TRADE_REPORT_ALREADY_EXISTS`면 "이미 접수됨"을 표시한다. 수령·미수령 버튼(A7·A8)과는 독립이다.
- 세 API 모두 `X-Miri-Expected-Actor` 헤더가 필요하고, 신고 POST에는 CSRF 토큰이 필요하다.
