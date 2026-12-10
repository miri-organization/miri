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
