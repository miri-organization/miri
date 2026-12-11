# 영수증 분석 수정·검토·AI 활용 구매 확정 설계 (Task 8-5b)

기준 문서는 `output/miri-task-8-2-receipt-contract.md`(이하 계약서) §1·§3·§4와 [receipt-analysis-persistence.md](receipt-analysis-persistence.md), [receipt-analysis-worker.md](receipt-analysis-worker.md)다. 구매·결제·포인트 처리는 [purchase-policy.md](../policies/purchase-policy.md)와 기존 `PurchaseService.confirm`을 그대로 따른다.

## 1. 구성

| 클래스 | 역할 |
|---|---|
| `ReceiptComparator.recompare` | 저장된 최신본 줄과 담당자 수정으로 최신본을 다시 비교한다. 집계 규칙은 최초 비교와 같다 |
| `LineEdit` | 재비교 입력 줄(출처, 값, 매칭 방식) |
| `ReceiptAnalysisEdits` | `PATCH …/lines`, `PATCH …/reviews`, AI 활용 확정 조건, 수동 확정의 분석 활용 여부 |
| `ReceiptReviewRules` | 검토 대상·증거·검토 JSON 규칙 |
| `ReceiptAnalysisRetention`, `ReceiptAnalysisDetailCleanup` | 분석 상세 보관 만료 정리(§9) |
| `AnalysisDetailStore` | 최신본 통째 다시 쓰기(`replaceCurrent`), 검토 갱신 |
| `PurchaseConfirmRequest` | 구매 확정 모드(본문 없음·`MANUAL`·`AI_ASSISTED`) |
| V15 | `recruitment.confirm_path`, `analysis_usage`와 짝 CHECK, 기존 확정 건 채우기 |

## 2. 수정·검토 공통 조건

모집 잠금 → 담당자(403) → 조회 가능 상태 → 구매 진행 중(`PURCHASE_NOT_IN_PROGRESS`) → 영수증·분석 소속(`RECEIPT_ANALYSIS_NOT_FOUND`) → 요청 리비전이 현재 리비전(`RECEIPT_REVISION_CONFLICT`) → 상세 기한(`RECEIPT_ANALYSIS_EXPIRED`) → 최신 유효 성공본(`RECEIPT_ANALYSIS_NOT_EFFECTIVE`) → 같은 리비전의 재분석 없음(`RECEIPT_ANALYSIS_IN_PROGRESS`) → `expectedEditVersion`(`RECEIPT_EDIT_CONFLICT`) 순이다. 형식 오류는 잠금 전에 400 `INVALID_INPUT`, 소속·근거 위반은 400 `INVALID_RECEIPT_TARGET`이다. 본문은 영수증 엄격 JSON 읽기(키 중복·미지 필드·빠진 필드·타입 변환·숫자 열거값 거절)로 읽는다.

## 3. 줄 수정과 재비교

`PATCH /receipt/analyses/{id}/lines` `{receiptRevision, expectedEditVersion, lines:[{lineNo, normalizedMenuName, temperature, sizeLabel, options, quantity, match}]}`. `match`는 `{mode:"AUTO"}`, `{mode:"SELECT", menuId, optionIds}`, `{mode:"UNRESOLVED"}`, `{mode:"EXCLUDE"}`다.

- 요청에 없는 줄은 그대로 둔다. 모델 줄은 저장된 원문·이슈·할당 가능 수량으로 **최초 비교와 같은 규칙**을 다시 실행해 같은 결과를 재현한다. 담당자 줄은 저장된 판단(연결·후보·제외)을 쓴다.
- 요청한 줄의 값과 `AUTO`가 저장값과 같고 모델 줄이면 모델 줄로 남는다. 그 밖에는 `source=HOST`가 된다. 원문(`rawText`, `rawItemName`)과 이슈는 보존한다.
- **담당자 줄의 매칭.**
  - `AUTO`: 담당자 메뉴명·온도·사이즈·옵션을 근거로 최초 비교와 같은 확정 조건(후보 하나, 옵션 확인, 근거 또는 유일 선택지, 주문 조합 또는 판매 중)을 적용한다. 원문 대조 대신 담당자 값을 근거로 쓴다.
  - `SELECT`: 주문 조합이거나 같은 지점의 현재 판매 중인 조합(옵션 소속·그룹 선택 개수)이어야 한다. 아니면 `INVALID_RECEIPT_TARGET`.
  - `UNRESOLVED`: 연결하지 않는다. 담당자 메뉴명이 카페 메뉴를 가리키면 그 메뉴의 주문 조합(`SUBSET`, 없으면 `NONE`), 못 가리키면 `ALL`이다.
  - `EXCLUDE`: `EXCLUDED`로 집계에서 뺀다.
  - 담당자 수량은 확인된 수량으로 센다. 비품목 줄(`UNASSIGNED_OPTION`, `UNREADABLE_REGION`)도 담당자가 수량을 정정할 수 있다(계약서 §3).
- 101번 `SYSTEM` 줄은 수정할 수 없다(`INVALID_RECEIPT_TARGET`). 검토만 가능하다.
- 재비교 결과가 저장된 최신본과 같으면 아무것도 쓰지 않고 버전도 그대로다.
- 다르면 줄 삭제 → 비교 삭제 → 비교 INSERT → 줄 INSERT 후 비교·편집 버전을 함께 올린다. 모두 한 트랜잭션이며 실패하면 이전 최신본으로 돌아간다. `INITIAL`은 바꾸지 않는다.
- **검토 유지.** 비교 항목은 항목 값과 기여 줄(연결 줄, 후보로 가진 미연결 줄, `ALL` 줄, 추가 조합이면 미연결 줄 전체)이 같고 여전히 검토 대상일 때만 검토를 유지한다. 줄은 그 줄의 저장 값이 같고 여전히 미연결일 때만 유지한다. 공통 설명 그룹의 일부만 바뀌면 그 대상만 해제된다.

## 4. 검토

`PATCH /receipt/analyses/{id}/reviews` `{receiptRevision, expectedEditVersion, targets, resolution}`.

| 해결 | 대상 | 저장 JSON |
|---|---|---|
| `NOTE` | 대상 1개 | `{type, note}` |
| `GROUP_NOTE` | 확인 불가 대상 2개 이상(`UNKNOWN` 항목, 미연결 줄) | `{type, note, groupId}` 서버 UUID |
| `SHORTAGE` | `ORDERED`·`MISMATCH`이고 확정 수량 < 주문 수량인 항목 1개 | `{type, shortageQuantity, orderItemIds, items:[{orderItemId, orderedQuantity, actualQuantity, shortageReason}], targets:[{orderItemId, orderedQuantity, actualQuantity}]}` |
| `null` | 1개 이상 | 검토 삭제 |

- 검토 대상은 미연결 줄(101번 포함)과 `MISMATCH`·`UNKNOWN` 비교 항목이다. 메모는 앞뒤 공백 제거 후 1~500자다.
- **부족분 설명.** 고른 주문 품목이 모두 같은 모집·같은 조합의 구매 대상(결제 필수 모집은 결제 대상만, `ComparisonTargets`와 같은 기준)이고, 각각 실제 구매 수량이 주문보다 적고 미구매 사유가 있으며, 미구매 수량 합이 확정 부족분(주문 − 영수증)과 **정확히 같을 때만** 저장한다. 실제 수량과 사유는 기존 구매 API로 기록한 값이다.
  - **조합 전체 확인(독립 검증 P1 수정).** 고른 품목만이 아니라 같은 조합의 구매 대상 전체가 실제 구매 수량을 기록했어야 하고, 전체의 미구매 수량 합도 부족분과 같아야 한다. 즉 고르지 않은 품목은 주문대로 샀어야 한다. 전체의 주문·실제 수량을 `targets`에 남긴다. 확정 때 같은 방법으로 다시 만든 JSON과 비교하므로, 검토 뒤 다른 참여자의 실제 수량이 바뀌면 `RECEIPT_REVIEW_REQUIRED`가 된다.
- 바뀐 대상만 다시 쓰고(기록 시각 갱신) 편집 버전만 올린다. 바뀐 것이 없으면 버전이 그대로다.
- 검토 JSON은 저장 후 다시 읽은 형태(작은 정수는 int 노드)로 맞춰 만든다. 그래야 "같은 검토" 판단과 확정 때 부족분 재확인이 노드 비교로 정확하다.

## 5. 구매 확정

`POST /purchase/confirm`.

- 본문 없음 또는 `{mode:"MANUAL"}`: 기존 수동 확정. `{}`, 지원하지 않는 모드, 알 수 없는 필드, 범위 밖 값은 400 `INVALID_INPUT`.
- `{mode:"AI_ASSISTED", receiptRevision, analysisId, comparisonVersion, editVersion}`: 기존 확정 조건(G11 순서)과 결제 공급자 확인을 **먼저** 검사한 뒤 다음을 검사한다.
  1. 영수증·현재 이미지(`RECEIPT_NOT_FOUND`), 리비전(`RECEIPT_REVISION_CONFLICT`), 분석 소속(`RECEIPT_ANALYSIS_NOT_FOUND`)
  2. 상세 기한(`RECEIPT_ANALYSIS_EXPIRED`), 최신 유효 성공본(`RECEIPT_ANALYSIS_NOT_EFFECTIVE`), 같은 리비전 재분석 없음(`RECEIPT_ANALYSIS_IN_PROGRESS`)
  3. 두 버전 일치(`RECEIPT_EDIT_CONFLICT`)
  4. 검토 대상이 모두 검토됨, 부족분 검토는 같은 조합 구매 대상 전체의 현재 실제 수량과 고른 품목의 사유로 다시 만든 JSON과 같음(`RECEIPT_REVIEW_REQUIRED`). 모두 확정 트랜잭션의 모집 잠금 안에서 읽는다.
- 통과하면 기존 순서대로 요청 금액 확정 → `confirmPurchase` → **확정 요약 기록** → 진행 중 분석 무효화 → 환불 예약 → 포인트 반환 → 커밋 후 환불 실행이다. 요청 금액 자동 계산·수동 수정, 결제 금액 상한, 환불·정산·포인트 규칙은 바꾸지 않았다.
- 확정 요약: AI 활용은 `AI_ASSISTED + USED`이며 분석의 `used_at`을 같은 트랜잭션에서 한 번 기록한다. 수동은 영수증 슬롯이 없으면 `MANUAL + NO_RECEIPT`, 있으면 `MANUAL + NOT_USED`다. 분석이 실패했거나 진행 중이어도 수동 확정은 된다. 수동을 고르면 유효 분석이 있어도 쓰지 않는다.
- AI 결과로 자동 확정하지 않는다. 확정은 언제나 담당자의 명시적 요청이다.

**노출.** 담당자 구매 시트(`PurchaseSheetResponse`)에 `confirmPath`, `analysisUsage`를 더했다(확정 전 null). 참여자의 내 주문 `purchase`(확정 후에만 존재)에 `analysisUsage`만 더했다(OCR-14, 권한표 5장). 참여자에게 다른 분석 정보는 주지 않는다.

## 6. V15

`recruitment.confirm_path VARCHAR(12) NULL`, `analysis_usage VARCHAR(12) NULL`(ascii_bin). CHECK `ck_recruitment_confirm_summary`: 둘 다 NULL, 또는 `MANUAL` + (`NO_RECEIPT`|`NOT_USED`), 또는 `AI_ASSISTED` + `USED`. 한쪽만 NULL이면 비교가 UNKNOWN이 되어 MySQL CHECK를 통과하므로 두 값의 `IS NOT NULL`을 명시했다(마이그레이션 시험이 발견). 기존 `PURCHASE_CONFIRMED`·`COMPLETED` 행은 `MANUAL`과, 영수증 슬롯이 없으면 `NO_RECEIPT`, 있으면 `NOT_USED`로 채운다. 기존 적용 이력은 V1~V9, V12~V14이며 V15는 V14 다음에 하나만 적용된다.

## 7. 설계와 다른 점·결정 사항

- **기존 확정 건 채우기.** `purchase-schema.md`와 계약서 문구는 "MANUAL, NO_RECEIPT"이지만 같은 계약서의 정의(`NO_RECEIPT`는 슬롯 미등록)와 V8 이후 영수증이 있는 확정 건이 있을 수 있어, 영수증 슬롯이 있으면 `NOT_USED`로 채웠다.
- **상태와 묶은 CHECK 없음.** 확정 상태와 요약의 동시 존재는 확정 트랜잭션이 보장한다. 기존 테스트·데이터가 SQL로 상태를 바꾸는 경우를 깨지 않기 위해 짝 CHECK만 두었다.
- **실제 구매 수량 반영.** 분석 결과로 실제 구매 수량을 자동으로 쓰지 않는다. 실제 수량·미구매 사유는 기존 구매 API(수량 저장·일괄 반영)로만 바뀌고, 분석은 부족분 검토의 근거로 그 값을 저장·재확인한다. "영수증 수량을 실제 수량으로 일괄 반영" 같은 쓰기 기능은 확정 정책이 없어 구현하지 않았다(결정 필요).
- **담당자 `AUTO`의 근거.** 계약서는 담당자 정정값의 매칭 방법을 정하지 않았다. 원문 대조 대신 담당자 값을 근거로 쓰되 조합 확정 조건은 최초 비교와 같게 했다.
- **`UNRESOLVED`의 후보.** 담당자 메뉴명의 주문 조합으로 정했다(계약서 미정).
- **부족분 설명의 일치 조건.** 미구매 수량 합이 부족분과 정확히 같아야 한다(계약서는 "설명할 때만"으로 표현).
- **검토 대상 자동 해제 범위.** 부족분 검토는 실제 수량·사유가 바뀌어도 즉시 해제하지 않고 확정 때 다시 확인한다(계약서 "확정 시 다시 검사").
- **부족분 근거의 조합 전체 확인**은 독립 검증 P1로 추가된 조건이다. 같은 조합에 실제 수량이 비어 있는 품목이 있으면 부족분 검토를 받지 않는다.

## 8. 테스트

- `ReceiptAnalysisReviewTests`(Testcontainers MySQL): 최신본만 재비교·`INITIAL` 불변·두 번 수정 후 최신본 한 벌, 같은 값 버전 유지, 제외·미연결, 대상·형식 오류, 리비전·버전·유효성·재분석·구매 종료·권한, 실패 시 전체 롤백, 같은 버전 동시 수정, 검토 대상·메모·형식·버전, 공통 설명 서버 UUID와 일부 무효화, AI 확정의 검토·버전·리비전 조건과 요약·`used_at`·참여자 공개, 기존 구매 조건 우선, 부족분 검토 근거와 확정 시 재확인, 수동 확정(영수증 없음·분석 실패·명시 모드·유효 분석 미사용), 수정과 확정의 잠금 경합.
- `RecruitmentConfirmSummaryMigrationTests`: V14 데이터 위 V15 적용, 채우기, 짝 CHECK.
- **기존 테스트 기대값 변경(필요·문서화).**
  - `ReceiptAnalysisSchemaTests`: 적용 이력 목록에 15를 더하고, V13→V14 업그레이드 시험의 목표를 V14로 고정했다(기존 의도 유지).
  - `PurchaseConfirmationApiTests.disclosesOwnPurchaseResultOnlyAfterConfirmation`: 참여자 `purchase` 필드 수 3 → 4(`analysisUsage`, OCR-14)와 값 `NO_RECEIPT` 검사를 더했다.
  - `ComparisonModelTests.comparatorOnlyAcceptsValidatedResults`: 공개 진입점을 `compare(Valid, …)` 하나에서 `compare`와 `recompare(Coverage, List<LineEdit>, ComparisonInput)` 둘로 바꿨다. 재비교의 모델 줄은 성공 때 검증을 통과해 저장된 줄만, 담당자 줄은 서비스가 형식 검사한 값만 들어온다.
  - `OpenApiDocsTests`: 새 POST·PATCH 3개를 행위자 바인딩 목록에 더하고, 분석 접수의 200·202 응답과 `Idempotency-Key` 헤더를 허용했다.
- **변형 확인.** 미검토 대상 검사, 재비교 시 검토 증거 비교, `used_at` 기록을 지운 변형에서 테스트가 실패함을 확인했다.
- **독립 검증 P1 재현.** `shortageReviewsAreRecheckedAgainstEveryTargetOfTheCombination`은 수정 전 코드에서 다른 품목의 실제 수량이 바뀐 뒤 AI 활용 확정이 200으로 통과해 실패한다(기대 409).

## 9. 분석 상세 보관 만료 정리 (NFR-17)

계약서 §1·§7의 기존 보관 정책을 그대로 구현했다. 새 설정이나 기한은 없다.

- **대상.** 이미지 행의 `detail_expires_at`이 지났고 `detail_purged_at IS NULL`인 `SUCCEEDED` 시도. 상세 조회·수정·확정은 같은 기한부터 이미 410·409로 막혀 있다.
- **처리.** 시도마다 모집 잠금 트랜잭션 하나에서 `analysis_line`(두 슬롯) 삭제 → `comparison_item`(두 슬롯) 삭제 → 시도의 `coverage`·`comparison_version`·`edit_version` NULL, `detail_purged_at = now` 순이다(V14 CHECK `SUCCEEDED AND detail_purged_at IS NULL`일 때만 세 값 존재). 원문, 비교 결과, 검토(메모·부족분 사유 포함)가 함께 지워진다. 실패하면 모두 롤백된다.
- **보존.** 시도의 상태·분석기 모드·전송 상태·선점 정보·요청 키·`used_at`·종료 시각(호출 회계와 요청 중복 판정), 실패·무효화 시도, `recruitment.confirm_path`·`analysis_usage`, 참여자에게 보이는 분석 활용 여부.
- **멱등성.** 후보 조회는 잠그지 않고, 처리 트랜잭션이 잠금 뒤 상태·삭제 여부·기한을 다시 본다. 같은 후보를 여러 번 또는 동시에 처리해도 한 번만 지우고 삭제 시각은 처음 값으로 남는다.
- **실행.** `ReceiptAnalysisDetailCleanup`이 기존 파일 정리와 같은 주기(`miri.receipt.cleanup-delay`)와 스케줄링 설정(`miri.receipt.cleanup-enabled`)으로 묶음(`cleanup-batch-size`)마다 처리한다. 반복 호출이 같은 객체 안에서 일어나 트랜잭션이 빠지지 않도록 주기 실행과 트랜잭션 서비스(`ReceiptAnalysisRetention`)를 나눴다.
- **실패 격리(독립 검증 P2 수정).** 한 대상의 예외는 그 대상의 트랜잭션만 롤백하고 다음 대상으로 넘어간다. 후보는 `(detail_expires_at, id)` 커서로 넘기며 읽으므로, 실패 대상이 묶음 크기만큼 앞에 계속 남아도 뒤의 대상을 매 주기 처리한다. 한 주기는 묶음 크기만큼 지우거나 후보가 끝나면 멈추고, 실패 대상은 상세가 그대로라 다음 주기에 처음부터 다시 읽힌다. DB 연결을 얻지 못하는 예외(`CannotCreateTransactionException`)는 주기를 멈춘다. 실패 로그에는 분석 ID와 예외 유형만 남기고 예외 메시지·스택·원문·검토 사유는 남기지 않는다.
- **이미지 정리와의 관계.** 이미지 파일 삭제(`file_expires_at`)와 업로드 요청 키 정리(`detail_expires_at`)는 기존 `ReceiptImageCleanup`이 그대로 한다. 같은 상세 기한을 쓰지만 다른 행을 바꾸므로 순서와 관계없이 함께 돌아도 이미지 행과 시도 메타데이터가 남는다.
- **테스트.** `ReceiptAnalysisRetentionTests`: 기한 전 미삭제, 기한 후 두 슬롯 물리 삭제와 표시, 회계·확정 요약·실패 시도·다른 모집 상세 보존, 재실행·직접 재호출 멱등, 이미지 정리와 함께 실행, 삭제 뒤 예외 주입 시 전체 롤백, 동시 정리 1건만 삭제, 한 대상 실패 시 나머지 삭제와 다음 주기 재시도·로그에 예외 메시지 미기록, 묶음 크기(테스트 2)만큼의 실패 대상이 맨 앞에 있어도 뒤 대상 처리. 마지막 두 테스트는 수정 전 코드에서 예외가 주기 밖으로 전파되어 실패함을 확인했다.

## 10. 발표용 프로토타입의 알려진 제한 사항

- **동시 편집(P1, 발표용 수용).** 다른 탭의 저장으로 충돌한 뒤 편집을 다시 열면, 지연된 최신 조회가 버전만 갱신하고 편집 초안은 이전 조회 값으로 남는 경우가 있다. 이 초안을 저장하면 다른 탭의 변경을 덮어쓸 수 있다. 후속 작업에서 초안을 시작한 분석 ID·비교 버전·편집 버전을 저장 요청에 함께 묶고, 최신 조회가 돌아오면 최신 값으로 다시 편집하거나 재확인하도록 한다.
- **AUTO 매칭 방식 영구 저장(P2).** 현재 세션에서는 같은 매칭 결과에 연결된 방식을 유지한다. 백엔드는 매칭 결과를 보존하며, 새 세션이나 새로고침에서 AUTO 선택 방식 자체를 복원할 수 없다. 후속 작업에서 분석 품목의 매칭 결정 방식을 저장하고 조회 API로 반환하며, 새로고침 뒤에도 기존 매칭 결과와 방식이 유지되는지 검증한다.
