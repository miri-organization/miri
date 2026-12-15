# 영수증 분석 접수·Worker·무효화 설계 (Task 8-6)

기준 문서는 `output/miri-task-8-2-receipt-contract.md`(이하 계약서) §1·§4·§5와 [receipt-analysis-persistence.md](receipt-analysis-persistence.md)다. 분석기는 기존 Fake만 사용하고 실제 LLM은 Task 8-7에서 연결한다. DB 변경은 없다(V14 그대로).

## 1. 구성

| 클래스 | 역할 |
|---|---|
| `ReceiptAnalysisRequests` | 접수(`POST /receipt/analyses`), 멱등 재전송, 활성 작업·호출 상한·서비스 대기량 검사, `remainingCalls` |
| `ReceiptAnalysisJobs` | 잠금 없는 후보 조회, 선점(`claim`), 대기 만료·실행 만료·이미지 만료 재확인 |
| `ReceiptAnalysisTransactions` | 결과 반영(8-5a)에 전송 증거 기록, 외부 전송 예약(`reserveDispatch`) 추가 |
| `ReceiptAnalysisWorker` | 주기 실행, 전용 실행 스레드, 작업 1건 실행(`process`) |
| `ReceiptAnalysisInvalidator` | 교체·구매 확정·구매 중 취소 트랜잭션 안의 진행 중 분석 무효화 |
| `ReceiptAnalysisProperties` | `miri.receipt.analysis.*` 설정 |

## 2. 접수

`POST /api/recruitments/{id}/receipt/analyses`, 본문 `{"receiptRevision": n}`, `Idempotency-Key` UUID 헤더 필수.

검사 순서는 다음과 같다. 모두 모집 잠금 안에서 한다.

1. 모집 잠금(404) → 담당자(403) → 조회 가능 상태
2. 같은 영수증의 같은 요청 키가 있으면 재전송이다. 리비전이 다르면 `RECEIPT_IDEMPOTENCY_CONFLICT`, 같으면 기존 시도를 돌려준다(진행 중 202, 끝남 200). 구매 상태보다 먼저 보므로 구매가 끝난 뒤의 재전송도 원래 결과를 받는다.
3. 구매 진행 중(`PURCHASE_NOT_IN_PROGRESS`) → 영수증·현재 이미지(`RECEIPT_NOT_FOUND`) → 리비전(`RECEIPT_REVISION_CONFLICT`) → 파일 기한(`RECEIPT_IMAGE_EXPIRED`)
4. 같은 영수증의 활성 시도(`RECEIPT_ANALYSIS_IN_PROGRESS`). DB의 활성 작업 유일 인덱스가 최종 방어선이다.
5. 분석기 빈 없음 → `RECEIPT_ANALYSIS_BUSY`(503)
6. 외부 분석기이고 모집의 과금 대상 외부 시도 수가 `max-external-attempts` 이상 → `RECEIPT_ANALYSIS_LIMIT_REACHED`(429)
7. 대기 기한 안의 서비스 전체 `PENDING`이 `max-pending` 이상 → `RECEIPT_ANALYSIS_BUSY`(503)
8. `PENDING` 저장. 분석기 종류(`EXTERNAL`/`FAKE`), 스키마 버전, [지점별로 고정한 지시문 키](receipt-analysis-anthropic.md)와 매칭 버전을 기록한다.

본문은 전용 엄격 JSON 읽기(`StrictJson`)로 읽는다. 키 중복, 알 수 없는 필드, 빠진 필드, 문자열·실수 변환, 뒤따르는 토큰을 모두 400 `INVALID_INPUT`으로 거절한다. 전역 Jackson 설정은 바꾸지 않는다.

**호출 회계.** 과금 대상은 `EXTERNAL`이면서 `dispatch_state <> NOT_SENT`이거나 아직 활성(`PENDING`/`RUNNING`)인 시도다. 활성 `NOT_SENT`는 예약이고, 미전송이 확정되어 끝나면 예약이 풀린다. Fake는 세지 않는다. `GET /receipt`의 `remainingCalls`는 `max(0, 상한 - 과금 대상)`이다. 리비전이 바뀌어도 모집 단위로 센다.

## 3. Worker

- **실행 스레드.** `worker-threads`(기본 2)개 고정, 대기열 0인 `ThreadPoolTaskExecutor`를 Worker가 직접 소유한다. 빈으로 등록하면 Spring Boot의 기본 `applicationTaskExecutor` 자동 구성이 꺼지므로 빈으로 두지 않았다.
- **주기.** `@Scheduled(fixedDelay = poll-delay)`(기본 1초). 기존 영수증 스케줄링 설정(`miri.receipt.cleanup-enabled`)이 켜져 있을 때만 돈다. 종료 중이면 아무것도 하지 않는다. **분석기 빈이 없어도 만료·복구 정리(`sweep`)는 하고 새 실행만 넘기지 않는다**(독립 검증 P2-2 수정). 분석기를 끈 배포로 바꿔도 남은 `PENDING`·`RUNNING`이 `WORKER_LOST`로 끝나 영수증의 진행 중 슬롯이 풀린다.
- **한 주기.** 정리(대기 만료 → 실행 만료 → 이미지 만료) 후, 빈 스레드 수만큼 `PENDING`을 요청 순서로 넘긴다. 넘기기가 거절되면 멈추고 다음 주기에 DB에서 다시 발견한다. 같은 작업이 두 번 넘어가도 선점은 한 번만 성공한다.
- **작업 1건(`process`).**
  1. 선점: 모집 잠금 → `PENDING` 재확인 → 대기 기한 초과면 `WORKER_LOST` → 구매 종료·교체·파일 만료면 `INVALIDATED` → 분석기 종류·버전이 현재 설정과 다르면 `WORKER_LOST` → `claim(token, now, now + lease)`
  2. 저장 파일 읽기 — **트랜잭션·잠금 밖**. 실패하면 `IMAGE_UNAVAILABLE`, 미전송.
  3. 외부 분석기만: 전송 예약 트랜잭션에서 `RUNNING`·토큰·현재 리비전·구매 진행 중·파일 기한을 다시 확인하고 `DISPATCHING`으로 바꾼다. 실패하면 보내지 않고 끝낸다.
  4. 분석기 호출 — **트랜잭션·잠금 밖**. 예외는 `PROVIDER_UNAVAILABLE`(외부는 전송 불명, Fake는 미전송).
  5. `ReceiptAnalysisRecorder.complete`로 반영(8-5a). 반영 전에 토큰이 맞으면 전송 증거를 시도의 회계에 기록한다.
- **재기동.** 남은 `PENDING`은 다음 주기에 다시 넘겨진다. 실행 기한이 지난 `RUNNING`은 다시 보내지 않고 `WORKER_LOST`로 끝낸다. 그때 `DISPATCHING`이면 `UNCERTAIN`으로 바꾼다.
- **끝난 시도의 전송 예약.** 실행 중 무효화된 외부 시도는 상태가 `INVALIDATED`라 위 실행 기한 정리의 대상이 아니다. Worker가 결과를 반영하지 못하고 사라지면 `DISPATCHING`이 영구히 남으므로, 정리 주기가 끝난 시도 중 `DISPATCHING`이고 `lease_until`이 지난 것을 모집 잠금 아래 `UNCERTAIN`으로 바꾼다(독립 검증 P2-1 수정, `(dispatch_state, lease_until, id)` 인덱스). 무효화 상태·코드는 그대로이고, `DISPATCHING`과 `UNCERTAIN` 모두 호출 차감이라 한도 계산이 바뀌지 않으며, 토큰이 맞는 늦은 전송 증거는 계속 회계에 반영된다.

## 4. 무효화와 늦은 결과

| 시점 | 처리 |
|---|---|
| 이미지 교체 | 교체 트랜잭션(이전 현재 행 내림 직후)에서 활성 시도 `INVALIDATED(REPLACED)` |
| 구매 확정 | `PurchaseService.confirm`의 `confirmPurchase` 직후 `INVALIDATED(PURCHASE_ENDED)` |
| 구매 중 취소 | `RecruitmentService`의 `cancelPurchasing` 직후 `INVALIDATED(PURCHASE_ENDED)` |
| 파일 기한 경과 | Worker 정리가 잠금 후 재확인해 `INVALIDATED(IMAGE_EXPIRED)` |

무효화된 시도에 뒤늦게 결과가 오면 `NOT_OWNER`(이미 끝남)로 상태와 상세를 바꾸지 않는다. 토큰이 맞는 늦은 전송 증거는 `dispatch_state`만 갱신한다. 실행 기한이 지나 `WORKER_LOST`가 된 시도도 같다. 같은 이미지의 재분석이 실패해도 기존 성공본은 최신 유효 성공본으로 남는다(8-5a 규칙 그대로).

## 5. 설정

| 키 | 기본값 | 설명 |
|---|---|---|
| `miri.receipt.analysis.analyzer` | 없음 | `fake`면 Fake, `anthropic`이면 Claude 분석기 등록([receipt-analysis-anthropic.md](receipt-analysis-anthropic.md)). 기본 설정 파일에는 두지 않는다 |
| `worker-threads` | 2 | 동시 실행 수 |
| `poll-delay` | 1s | 주기 |
| `lease` | 60s | 실행 기한 |
| `pending-timeout` | 5m | 대기 기한 |
| `max-pending` | 50 | 서비스 전체 대기량 상한 |
| `prompt-version` / `matcher-version` | receipt-v4 / matcher-v4 | receipt-v4는 접수 시 카페 규칙까지 고정하고 선점 시 해당 버전의 허용 키인지 확인한다. v1은 버전명 그대로 비교한다. 접수 시 고정한 매칭 버전과 실행 설정이 다른 대기 작업은 외부 전송 없이 WORKER_LOST로 종료한다. |

## 6. 설계와 다른 점·결정 사항

- **분석기 미설정 시 503.** 계약서에 별도 규정이 없어 `RECEIPT_ANALYSIS_BUSY`로 거절한다. 운영에서 분석기를 켜기 전까지 분석 요청은 503이다. Task 8-7의 Claude 분석기는 `analyzer=anthropic`과 키·모델명을 넣어야 켜진다.
- **설정 변경 후 남은 시도.** 분석기 종류나 버전이 바뀐 뒤 남은 `PENDING`은 실행하지 않고 `WORKER_LOST`로 끝낸다. 다른 버전으로 결과를 만들지 않기 위해서다.
- **주기 실행 스위치.** 별도 스위치를 만들지 않고 기존 `cleanup-enabled`(스케줄링 활성화)를 따른다.
- **보관 만료 정리**는 독립 검증 수정 단계에서 구현했다([receipt-analysis-review.md](receipt-analysis-review.md) §9).

## 7. 테스트

`ReceiptAnalysisWorkerTests`(19개, Testcontainers MySQL). 주기 실행을 끄고 접수·선점·정리·실행을 직접 부른다. 분석기는 결과·지연·외부 여부를 조절하는 테스트 분석기로 바꾼다.

- 접수·재전송(202/200, `Location`), 엄격 JSON 400, 담당자·리비전·영수증 없음·파일 만료·구매 종료, 같은 키의 다른 리비전
- 동시 접수(다른 키 → 202+409, 같은 키 → 시도 1개), 서비스 대기량 503
- 동시 선점 1건만 성공, 대기 만료·실행 만료 `WORKER_LOST`, 만료 후 늦은 결과 `NOT_OWNER`, `RUNNING` 재전송 없음
- 실행 스레드 사용, 포화 시 나머지는 `PENDING`으로 남았다가 다음 주기 처리
- 분석 중 교체·구매 확정·구매 중 취소·파일 만료 → `INVALIDATED`, 상세 행 없음
- 재분석 실패 시 기존 성공본 유지, 분석기 예외·파일 없음 실패, 설정 변경 후 남은 시도 미실행
- 외부 회계: 예약·과금·`NOT_SENT` 해제·`UNCERTAIN` 과금·429, 늦은 전송 증거는 회계만 갱신, 교체 후 전송 예약 거절
- 분석기 호출 중 트랜잭션이 없음을 분석기 안에서 확인
- 실행 중 교체로 무효화된 외부 시도의 전송 예약이 실행 기한 뒤 `UNCERTAIN`이 되고, 차감이 유지되며, 늦은 `SENT` 증거가 회계에만 반영됨(P2-1)
- `ReceiptAnalysisRetentionTests`: 분석기 빈이 없는 컨텍스트에서 주기 실행이 만료된 `PENDING`·`RUNNING`을 `WORKER_LOST`로 끝내고 기한 안의 대기 작업은 실행하지 않음(P2-2)

교체·확정 무효화 훅과 전송 증거 기록을 지운 변형으로 돌리면 5개가 실패함을 확인했다. P2-1·P2-2 재현 테스트는 수정 전 코드에서 각각 `DISPATCHING` 잔존, `PENDING` 잔존으로 실패함을 확인했다.
