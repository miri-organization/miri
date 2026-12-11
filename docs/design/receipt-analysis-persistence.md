# 영수증 비교 입력 조립·분석 결과 저장 설계 (Task 8-4c·8-5a)

| 항목 | 내용 |
|---|---|
| 상태 | Task 8-4c·8-5a와 Task 9·10의 통합 구현. 작업 접수·Worker와 AI 활용 확정은 후속 범위 |
| 기준 | 기존 분석 구현 `f0196f1`과 `main`의 결제·피드백·요청 금액 자동 계산 통합 `48543a9` |
| 코드 | `receipt/service/{ComparisonInputAssembler, ComparisonTargets, PaymentComparisonTargets, ReceiptAnalysisRecorder, ReceiptAnalysisTransactions, ReceiptAnalysisQueries}`, `receipt/domain/{ReceiptAnalysis, SnapshotSlot}`, `receipt/repository/{ReceiptAnalysisRepository, AnalysisDetailStore}`, `receipt/dto/ReceiptAnalysisResponse` |
| DB | [V14 영수증 분석](../../backend/src/main/resources/db/migration/V14__create_receipt_analysis.sql). V15 구매 확정 요약은 계획 |
| 선행 | [응답 검증(8-4a)](receipt-analysis-validation.md), [매칭·비교(8-4b)](receipt-comparison.md) |
| 범위 밖 | 분석 접수 API·멱등성·호출 회계·선점 스케줄러·교체 연계 무효화(8-6), 담당자 수정·재비교·검토와 AI 활용 확정(8-5b), 공급자 어댑터(8-7), 상세 보관 만료 정리 |

## 1. 구성

| 구성 요소 | 책임 |
|---|---|
| `ComparisonInputAssembler` | 모집의 마감 주문과 카페 카탈로그로 기존 `ComparisonInput`을 만든다(8-4c) |
| `ComparisonTargets` | Task 9의 구매 대상 판정을 재사용해 비교 대상 참여자 범위를 제공 |
| `ReceiptAnalysis` | `receipt_analysis` 엔티티. 상태 전이 메서드만 V14 CHECK를 지키는 값을 만든다 |
| `ReceiptAnalysisRecorder` | 분석기 결과 반영 진입점. 응답 검증을 트랜잭션 밖에서 하고 DB 단계를 부른다 |
| `ReceiptAnalysisTransactions` | 모집 잠금 아래 결과 반영. 비교 재현, 두 슬롯 저장, 상태 전이를 한 트랜잭션에 묶는다 |
| `AnalysisDetailStore` | `comparison_item`·`analysis_line`의 SQL 저장·조회 |
| `ReceiptAnalysisQueries` | 최신 시도·최신 유효 성공본·편집 가능 여부, 분석 상세 조회 |

## 2. DB 마이그레이션(V14)

`main` `48543a9`에서 결제 V9, 기여 포인트 V12, 거래 신고 V13이 반영됐다. 아직 공개 브랜치에 포함되지 않았던 영수증 분석 V10은 V14로 옮긴다. 빈 DB의 적용 순서는 V1~V9 → V12 → V13 → V14이며, V13까지 적용된 DB에는 V14를 적용한다. 후속 8-5b의 구매 확정 요약은 V15로 계획한다.

2026.12.10에 원격 Git 이력과 실행 중인 로컬 결제·피드백 UAT의 Flyway 메타데이터를 읽기 전용으로 확인했다. 조사한 범위에서 구 V10의 영수증 분석 적용은 확인되지 않았다. 기존 설계 기록상 개발 DB 적용은 없으며, 이번에 중지 상태인 개발 DB를 기동하거나 외부 운영 DB를 조회하지 않았다. 유효한 데이터가 있는 환경에서 구 V10 적용이 발견되면 V14를 실행하기 전에 해당 환경의 별도 전환안을 검토한다. 공유 환경에서 Flyway 이력을 임의 수정하거나 `outOfOrder`를 활성화하지 않는다.

**테이블.** 계약서 §1의 컬럼·타입·제약을 그대로 옮겼다. 아래는 구현에서 정한 세부 사항이다.

| 결정 | 내용과 근거 |
|---|---|
| 상태·코드 문자열 | `ascii_bin`. 대소문자가 다른 값(`pending`)을 CHECK가 거절한다 |
| 실패 코드 허용값 | 존재 여부만 검사하고 값은 서비스 enum이 정한다. 계약서 CHECK 목록에 없고 `VARCHAR(40)`이 확장 여지를 둔다 |
| 무효화 코드 허용값 | `INVALIDATED`일 때는 NULL이 아니면서 `REPLACED`, `PURCHASE_ENDED`, `IMAGE_EXPIRED` 중 하나여야 한다. 그 외 상태의 코드는 NULL이어야 한다. MySQL CHECK가 `UNKNOWN`을 허용하므로 `IS NOT NULL`을 명시한다. |
| `UNKNOWN`의 하한 | 계약서의 "`receipt_quantity IS NULL`"에 더해 `known_quantity <= ordered_quantity`를 검사한다. 판정 규칙 3·4와 `ComparisonItem` 생성자 조건과 같다 |
| 줄의 연결 키와 매칭 상태 | 계약서대로 서비스가 검증한다(`AnalysisLineResult` 생성자). 복합 FK는 연결 키가 NULL이면 검사하지 않으므로 미연결 줄을 넣을 수 있다 |
| JSON 모양 | 계약서대로 서비스가 검증한다. DB는 JSON 문법만 확인한다 |
| `recruitment.confirm_path`·`analysis_usage` | V15에서 8-5b 확정 경로와 함께 반영한다. 기존 확정·완료 이력은 실제 영수증 등록 여부에 따라 `MANUAL`과 `NO_RECEIPT` 또는 `NOT_USED`를 채우는 방안을 구현 전에 검증한다. |

## 3. 비교 입력 조립(8-4c)

결과 반영 트랜잭션이 모집 잠금을 얻은 뒤 호출해 잠금 이후의 최신 커밋을 읽는다.

| 입력 | 조회와 변환 |
|---|---|
| `cafeId` | 모집의 카페 |
| 주문 | `ParticipationRepository.findAllWithMemberAndItems`(참여자·품목 한 번, 옵션 배치 로딩). 품목마다 `OrderItem.combination()`, 주문 시점 메뉴명, 옵션의 `{optionId, groupName, optionName}` 스냅샷, 사전 주문 수량 `quantity` |
| 카탈로그 | 카페의 모든 메뉴(카테고리 조인), 그 메뉴들의 모든 옵션 그룹, 모든 옵션. 판매 중단 메뉴·카테고리·옵션도 넣는다. 메뉴 판매 여부는 메뉴와 카테고리가 모두 판매 중일 때 참이다 |

- **스냅샷 정책.** 주문 이후 메뉴·옵션의 이름, 가격, 판매 여부가 바뀌어도 주문 품목은 주문 시점 값으로 비교한다. 가격은 비교 입력이 아니므로 읽지 않는다. 실제 구매 수량과 미구매 사유도 쓰지 않는다. 영수증과 비교할 기준은 사전 주문이다.
- **쿼리 수.** 주문 1번(옵션 배치), 카탈로그 3번이다. 참여자·메뉴 수와 무관하다.
- **카탈로그 쿼리 위치.** 카페 모듈의 저장소를 바꾸지 않고 조립기 안의 JPQL로 두었다. 결제 브랜치와 병렬로 작업 중이라 공용 파일의 충돌을 줄이기 위해서다.
- **기존 비교기 재사용.** 조립 결과를 그대로 `ReceiptComparator.compare`에 넘긴다. 비교기·검증기는 바꾸지 않았다.

## 4. 결제·구매·피드백 통합

일반 모집은 마감 주문 원본 전체가 비교 대상이다. 결제 필수 모집은 구매 시작 때 확정된 구매 대상만 비교한다. 미결제 등으로 제외된 참여자의 주문은 영수증 부족분이 아니다.

- 통합 지점은 `ComparisonTargets.purchaseTargetMemberIds(Recruitment)` 하나다. 빈 값이면 전체, 값이 있으면 그 회원들의 주문만 비교한다.
- `PaymentComparisonTargets`는 기존 `PurchasePaymentService.load`의 `PurchasePayments`를 사용한다. 이 서비스가 `PurchaseTargets.memberIds`로 계산한 담당자·유효 결제 참여자만 비교에 포함한다. 일반 모집에서만 빈 Optional로 마감 주문 전체를 사용한다. 읽기는 결과 반영의 모집 잠금 안에서 수행한다.
- 구매 시작 전 참여자 직접 취소가 완료되면 제외하고, 취소 확정 실패로 유효 결제가 남으면 포함한다. 구매 확정으로 생긴 차액 환불은 참여자 직접 취소가 아니므로 구매 대상을 바꾸지 않는다. 구매 시작 이후 대상이 안정적이라는 결제 정책을 따른다.
- 요청 금액은 실제 구매 수량 × 주문 당시 가격으로 자동 계산한다. 담당자 수동 수정과 수량 변경 후 재확인은 기존 구매 정책대로 처리한다. 자동 계산으로 복귀할 때는 `requestedAmount: null`을 사용한다. 분석 비교는 사전 주문 수량에서 계산하며, 요청 금액과 실제 구매 수량을 기록하거나 수정하지 않는다.
- 수동과 후속 AI 활용 확정은 같은 구매 검증·저장 경로를 써야 한다. 확정된 적용 금액으로 결제 차액 환불을 예약하고 모의 정산 대기를 만들며, PG 환불 실행은 커밋 이후 기존 흐름을 따른다. 미결제 제외·정산 없음·모집 취소에서의 예약 포인트 반환과 수령 시 포인트 확정·적립은 Task 10의 기존 훅을 재사용한다. 분석 성공·실패·무효화에는 결제·정산·포인트 효과를 연결하지 않는다.

근거 · [구매 정책](../policies/purchase-policy.md) · [결제 설계](payment-design.md) · [기여 포인트 설계](contribution-point-design.md)

## 5. 분석 시도 상태

계약서 §5의 상태 관계를 `ReceiptAnalysis` 메서드로 둔다.

| 메서드 | 전이 | 설정 값 |
|---|---|---|
| `pending` | 생성 → `PENDING` | `dispatch_state=NOT_SENT`, 버전 라벨 1~32자 |
| `claim` | `PENDING → RUNNING` | 선점 토큰, 시작 시각, 실행 만료(시작보다 뒤) |
| `succeed` | `RUNNING → SUCCEEDED` | 판독 범위(`COMPLETE`·`PARTIAL`), 비교·편집 버전 0, 종료 시각 |
| `fail` | `PENDING/RUNNING → FAILED` | 실패 코드, 종료 시각. 대기 만료(`WORKER_LOST`)는 `PENDING`에서 바로 실패한다 |
| `invalidate` | `PENDING/RUNNING → INVALIDATED` | 무효화 코드, 종료 시각 |

접수 검사(담당자, 상태, 리비전, 멱등 키, 활성 작업, 한도), 선점 시점, 전송 상태, 호출 회계는 8-6이 정한다. 8-5a는 이 메서드를 테스트에서만 직접 부른다.

## 6. 결과 반영

Worker(8-6)는 분석기 호출 뒤 `ReceiptAnalysisRecorder.complete(analysisId, claimToken, AnalysisOutcome)`를 부른다.

1. **트랜잭션 밖.** 분석 번호로 모집 ID를 찾는다(별도 읽기 트랜잭션). `Success`이면 기존 `ReceiptExtractionValidator`로 검증한다. 검증 실패는 검증기가 정한 실패 코드(`INVALID_RESPONSE`, `IMAGE_UNREADABLE`)로 기록한다.
2. **트랜잭션 안(첫 조회가 모집 잠금).** 분석이 같은 모집 소속인지, `RUNNING`이고 선점 토큰이 같으며 실행 만료 전인지 확인한다. 아니면 `NOT_OWNER`로 끝내고 아무것도 바꾸지 않는다.
3. 성공과 실패 모두 다음을 확인한다. 하나라도 어기면 `STALE`로 끝내고 아무것도 바꾸지 않는다.
   - 모집이 `PURCHASING`
   - 분석 리비전이 현재 이미지
   - 이미지 파일 기한 전
   - 같은 리비전의 최신 시도
4. 잠금 뒤 `ComparisonInputAssembler`로 입력을 조립하고 비교를 재현한다. `INITIAL`과 `CURRENT`에 같은 결과를 저장하고 `succeed`한다. 중간에 실패하면 두 슬롯과 상태가 모두 롤백된다.
5. 실패이면 유효한 시도에만 `fail`을 적용한다. 추출·비교 상세는 생성하지 않으며 같은 리비전의 이전 성공본은 유지한다. 공급자 실패와 응답 검증 실패에는 같은 조건을 적용한다.

**잠금 순서와 첫 조회.** 계약서 §5대로 모든 쓰기의 첫 잠금은 `RecruitmentRepository.findByIdForUpdate`다. InnoDB의 일관된 읽기는 트랜잭션의 첫 조회 시점에 고정되므로, 분석 번호로 모집을 찾는 조회를 같은 트랜잭션 안에서 잠금보다 먼저 하면 잠금 이후의 커밋을 못 본다. 그래서 그 조회를 별도 트랜잭션으로 뺐다. 분석의 영수증과 영수증의 모집은 바뀌지 않으므로, 미리 찾은 값을 잠금 뒤에 다시 대조하면 충분하다.

**`STALE`에서 상태를 바꾸지 않는 이유.** 계약서는 교체·확정·취소·만료 트랜잭션이 활성 시도를 `INVALIDATED`로 바꾸도록 하고, 그 연계는 8-6의 범위다(계약서 §7). 결과 반영이 대신 무효화하면 8-6의 연계와 책임이 겹친다. 8-6의 무효화·만료 전이가 연결되기 전에는 이런 시도의 상태가 `RUNNING`으로 남을 수 있다.

**같은 리비전의 최신 시도 조건.** 활성 시도는 생성 컬럼 유일 제약으로 영수증당 하나다. 따라서 `RUNNING`인 시도보다 새 시도가 생길 수 없어, 현재 구조에서는 이 조건이 항상 참이다. 8-6이 활성 작업 규칙을 바꿔도 계약서의 조건이 유지되도록 남겨 두었다.

## 7. 상세 저장 방식

`comparison_item`·`analysis_line`은 엔티티로 매핑하지 않고 `JdbcClient`의 SQL로 저장한다(`AnalysisDetailStore`).

- 상세 행은 슬롯 단위로 통째로 쓰고 지우는 값 묶음이다. 행마다 상태가 바뀌지 않아 영속성 컨텍스트의 변경 감지가 필요 없다.
- 기본 키에 `BINARY(32)` 연결 키가 들어간다. JPA 복합 키 클래스에서 `byte[]`는 값 비교가 되지 않아 별도 타입 변환이 필요하다.
- 줄의 복합 FK가 다른 테이블의 복합 키를 가리킨다. 계약서는 슬롯 교체 때 "줄 삭제 → 비교 삭제 → 비교 INSERT → 줄 INSERT"의 SQL 순서를 강제하라고 한다(8-5b). 명시 SQL이 그 순서를 그대로 드러낸다.
- `JdbcClient`는 같은 JPA 트랜잭션의 연결에 참여하므로 시도 상태와 함께 커밋·롤백된다. 롤백은 `rollsBackBothSlotsAndTheStateWhenSavingFails`가 확인한다.
- JSON 컬럼은 저장소 전용 `JsonMapper`로 쓰고 읽는다. 전역 Jackson 설정이 바뀌어도 DB 표현이 바뀌지 않는다. `DATETIME(6)`은 UTC로 해석한다.

| 컬럼 | 저장 값 |
|---|---|
| `option_ids` | 옵션 ID 오름차순 배열 |
| `option_labels` | `{optionId, groupName, optionName}` 배열 |
| `options` | 모델 보고 옵션 문자열 배열. `null`(불명확)과 `[]`(관찰된 추가 옵션 없음)를 구분해 보존 |
| `issues` | 판독 이슈 이름 배열(모델 보고 순서) |
| `candidate_keys` | 소문자 16진수 64자 연결 키 배열(오름차순) |
| `quantity` | 최초 할당 가능 수량(`AnalysisLineResult.quantity`). `QUANTITY_UNCLEAR`, `UNASSIGNED_OPTION`, `UNREADABLE_REGION`, 시스템 줄은 NULL |
| `review`, `reviewed_at` | NULL(8-5b) |

## 8. 조회 API

### 최신 유효 성공본

현재 이미지 리비전의 성공 시도 중 ID가 가장 큰 것이다. 상세 보관 기한(`receipt_image.detail_expires_at`) 전이고 상세가 지워지지 않았을 때만 있다.

| 상황 | 최신 유효 성공본 |
|---|---|
| 같은 리비전 재분석 진행 중 | 이전 성공본 |
| 재분석 실패 | 이전 성공본 |
| 재분석 성공 | 새 시도. 이전 성공본은 `effective=false` |
| 이미지 교체 | 없음(새 리비전에 성공이 생길 때까지). 이전 리비전의 시도는 상태만 조회 |
| 상세 보관 기한 경과 | 없음. 상세 조회는 410 |

### `GET /receipt` 분석 필드

| 필드 | 값 |
|---|---|
| `latestAttempt` | 현재 리비전의 최신 시도 `{analysisId, status, failureCode, invalidationCode}` 또는 NULL. 상세가 만료돼도 시도 메타데이터는 보여 준다 |
| `effectiveAnalysisId` | 최신 유효 성공본 ID 또는 NULL |
| `analysisEditable` | 유효 성공본이 있고, 모집이 `PURCHASING`이고, 같은 리비전의 진행 중 시도가 없을 때 참 |
| `remainingCalls` | 8-3과 같이 설정 상한. 호출 예약·차감 회계는 8-6에서 연결한다 |

### `GET /receipt/analyses/{analysisId}`

계약서 §4의 분석 상세 DTO다.

검사 순서는 다음과 같다. 앞의 검사 셋은 기존 `GET /receipt`와 같다.

1. 모집 존재(404 `RECRUITMENT_NOT_FOUND`)
2. 담당자(403 `ACCESS_DENIED`)
3. 조회 가능 상태 `PURCHASING`·`PURCHASE_CONFIRMED`·`COMPLETED`·`CANCELLED`(409 `PURCHASE_NOT_IN_PROGRESS`)
4. 이 모집의 영수증 분석인지(404 `RECEIPT_ANALYSIS_NOT_FOUND`)
5. 상세 보관 기한(410 `RECEIPT_ANALYSIS_EXPIRED`)

유효 성공본이면 `result`에 `{coverage, comparisonVersion, editVersion, initial, current}`가 들어간다. 그 밖의 경우는 상태만 반환하고 `effective=false`, `result=null`이다.

줄은 `lineNo` 순, 비교 항목은 주문 조합 다음 추가 조합이며 각각 연결 키 순이다. 연결 키와 후보 키는 소문자 16진수 64자로 반환한다. 공급자 정보, 저장 키, 회원 정보는 담지 않는다.

**신규 오류 코드.** `RECEIPT_ANALYSIS_NOT_FOUND`(404), `RECEIPT_ANALYSIS_EXPIRED`(410).

**OpenAPI.** 기존 `GET /receipt`와 같이 기대 계정 헤더(`X-Miri-Expected-Actor`)가 필요한 API다. 중첩 DTO는 다른 응답과 이름이 겹치지 않게 `ReceiptAnalysisResponse{Result, Snapshot, Line, Item}` 스키마 이름을 쓴다. 이에 맞춰 `OpenApiDocsTests`의 기대 계정 API 목록에 새 API를 추가했다.

## 9. 기존 흐름 유지

- **구매.** 구매 시작·수량·금액·수동 확정 코드는 바꾸지 않았다. 분석 결과는 구매 상태를 바꾸지 않는다. AI 결과로 자동 확정하는 경로는 없다.
- **이미지.** `ReceiptImageTransactions`는 두 가지만 바꿨다. `GET /receipt`가 분석 요약을 채우고, 권한 검사 헬퍼를 같은 패키지에서 재사용할 수 있게 했다. 등록·교체·조회·정리 흐름은 같다.
- **통합 테스트 기대값.** `RealCafeMenuDataTests`의 Flyway 적용 순서에 V9·V12·V13·V14를 반영했다. `OpenApiDocsTests`에서 결제·피드백과 영수증 분석 조회의 요청 계정 헤더 경로를 함께 검증한다.

## 10. 테스트

| 테스트 | 확인 내용 |
|---|---|
| `ReceiptAnalysisTests`(6) | 상태 전이와 거절, 선점 토큰·실행 만료 판정. DB 없음 |
| `ReceiptAnalysisSchemaTests` | V14 적용 순서, `INVALIDATED`의 NULL 코드 INSERT·UPDATE 거절, 시도 CHECK 허용·거절, 활성 시도 유일, 요청 키 유일, 없는 리비전 FK, 비교 항목 결과 규칙, 줄 CHECK, 다른 분석·다른 슬롯 참조 거절, 슬롯 중복 거절 |
| `ReceiptAnalysisResultTests`(15) | 아래 표 |

`ReceiptAnalysisResultTests`의 확인 내용은 다음과 같다.

| 구분 | 확인 내용 |
|---|---|
| 입력 조립 | 스냅샷·사전 수량, 판매 중단 포함 카탈로그, 다른 카페 제외 |
| 구매 대상 | 실제 테스트 DB의 담당자·결제 완료자 포함, 미결제 제외. 일반 모집 원본 유지 |
| 저장 | 두 슬롯 동일·비교기 재실행 결과와 일치, `PARTIAL` 시스템 줄, 실패 코드 3종 |
| 반영 거절 | 소유권 없음·중복 결과·실행 만료 거절, 교체·확정·이미지 만료 뒤 성공 및 실패 응답 거절 |
| 원자성 | 저장 실패 롤백 후 재시도 |
| 조회 | 조회 API, 재분석 중·실패·성공 시 유효본, 교체 후 이전 리비전 |
| 권한·상태 | 권한·404·409, 확정 후 조회, 상세 만료 410 |

돌연변이 확인을 했다. 반영 조건 제거, `CURRENT` 저장 누락, 구매 대상 필터 무시를 각각 주입하면 `ReceiptAnalysisResultTests` 15건 중 7건이 실패했다. 확인 후 코드를 되돌렸다.

**통합 검증(2026.12.10).** V14의 빈 DB 적용 순서와 V13에서의 업그레이드를 Testcontainers MySQL에서 확인했다. 영향 범위 872건(영수증 527건 포함)과 카탈로그 스냅샷·OpenAPI 응답 8건이 실패·스킵 없이 통과했다. 전체 clean build와 독립 통합 검증은 최종 통합 단계에 둔다.

## 11. 8-6·8-5b가 이어받을 점

> 8-6 구현 결과는 [receipt-analysis-worker.md](receipt-analysis-worker.md), 8-5b 구현 결과는 [receipt-analysis-review.md](receipt-analysis-review.md)에 정리했다. Task 8-7 Claude 분석기는 [receipt-analysis-anthropic.md](receipt-analysis-anthropic.md)에 정리했다.

- **8-6.** 다음을 같은 잠금 규칙으로 구현한다.
  - 접수(`POST /receipt/analyses`, 멱등 키, 활성 작업, 호출 상한)
  - 선점(`claim`)과 실행 만료
  - 대기 만료(`WORKER_LOST`)
  - 교체·확정·취소·이미지 만료 트랜잭션의 `invalidate`
  - 전송 상태와 `remainingCalls` 회계

  결과 반영은 `ReceiptAnalysisRecorder.complete`를 호출한다. 성공과 실패 모두 현재 리비전·최신 시도·구매 상태·파일 기한·토큰·실행 기한을 검사한다. `STALE`은 결과 무반영이며 교체·종료·만료 트랜잭션의 `INVALIDATED` 기록을 대신하지 않는다. 결과가 무효여도 실제 외부 전송 증거는 해당 시도의 회계에만 반영한다. Worker 만료 처리는 별도 잠금 경로에서 수행하고, 파일 읽기와 네트워크 I/O 중에는 트랜잭션·모집 잠금을 유지하지 않는다. `matcher_version`·`prompt_version` 선택과 일치 검사도 8-6에서 정한다.
- **8-5b.** 수정·재비교는 `CURRENT`만 "줄 삭제 → 비교 삭제 → 비교 INSERT → 줄 INSERT → 버전 증가" 순서로 다시 쓰고 `INITIAL`은 건드리지 않는다. 저장된 줄로 비교를 재현하려면 원문·모델 보고값·이슈가 필요하며 모두 `analysis_line`에 있다. 다만 `QUANTITY_UNCLEAR` 줄의 모델 보고 수량은 계약서대로 저장하지 않는다(최초 할당 가능 수량만 저장).
- **보관 만료 정리.** 계약서 §7은 상세 자식 행 정리를 8-5의 책임으로 둔다. 8-5a·8-5b에서는 구현하지 않았고, 8-6·8-5b 독립 검증 수정 단계에서 구현했다([receipt-analysis-review.md](receipt-analysis-review.md) §9).
- **확정 요약 컬럼.** 8-5b에서 V15로 `recruitment.confirm_path`·`analysis_usage`를 추가할 계획이다. 기존 무본문 수동 확정은 허용하고, AI 경로에서만 최신 유효 분석·버전·검토를 추가 검증한다. 요약·`used_at`과 기존 구매 확정 기록을 같은 트랜잭션에서 저장하고 환불·정산·포인트의 기존 처리 순서를 유지한다.
