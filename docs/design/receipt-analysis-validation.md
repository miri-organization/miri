# 영수증 분석 응답 검증 설계 (Task 8-4a)

| 항목 | 내용 |
|---|---|
| 상태 | Task 8-2 계약서 §3 기준 구현. 독립 검증 전 |
| 코드 | `backend/src/main/java/com/miri/backend/receipt/analysis` |
| 스키마 | [`receipt-extraction-v1.schema.json`](../../backend/src/main/resources/receipt/analysis/receipt-extraction-v1.schema.json) (계약서 §3 원문과 동일) |
| 범위 밖 | 메뉴·옵션 매칭, 주문 비교(8-4b), 영속화·API(8-5), Worker(8-6), 실제 공급자(8-7) |

## 구성

| 클래스 | 책임 |
|---|---|
| `ReceiptImageAnalyzer` | `analyze(ReceiptImageInput) → AnalysisOutcome` 동기 계약. 공급자 SDK에 의존하지 않는다 |
| `ReceiptImageInput` | 검증된 크롭본, `image/jpeg`·`image/png`, `schemaVersion=1`, 지시문 버전(1~32자) |
| `AnalysisOutcome` | `Success(jsonUtf8, deliveryEvidence)`와 `Failure(failureCode, deliveryEvidence)`. `Success`는 응답을 받았다는 뜻이며 검증 통과가 아니다 |
| `DeliveryEvidence`, `AnalysisFailureCode` | 계약서의 전송 증거 3종, 내부 실패 코드 7종 |
| `ReceiptExtractionParser` | 구조 검증(선행 검사, 스키마 동등 검사, 스키마 밖 엄격 검사) |
| `ReceiptExtractionValidator` | 공개 진입점. 구조 검증 후 의미 검증 |
| `ReceiptExtractionV1`, `ExtractedLineV1` | 모델이 보고한 원본 값. `ExtractedLineV1.usable*()`이 매칭·합산에 쓸 수 있는 값 |
| `ExtractionViolation`, `ExtractionValidationResult` | 거절 이유(응답 내용 없음)와 실패 코드 매핑. `Valid` 또는 `Invalid` |
| `FakeReceiptImageAnalyzer`, `ReceiptAnalysisConfiguration` | 고정 fixture 분석기와 명시적 등록 조건 |

## 검증 순서

첫 위반에서 멈추고 하나의 `ExtractionViolation`을 돌려준다. `UNREADABLE`만 `IMAGE_UNREADABLE`이고 나머지는 모두 `INVALID_RESPONSE`다. 구조 검사를 먼저 통과해야 의미 검사를 하므로, 미지 필드가 있는 `UNREADABLE` 응답은 판독 불가가 아니라 잘못된 응답이다.

1. **선행 검사.** 256 KiB(262,144B) 초과 → UTF-8 엄격 해석(잘린 시퀀스, 과잉 길이, 서로게이트 인코딩, U+10FFFF 초과 거절) → BOM 거절 → 토큰 단위 검사(깊이 16 초과, 같은 객체의 중복 키, 첫 값 뒤의 추가 문서·내용). 깊이는 루트 값을 1로 센다. 정상 응답의 최대 깊이는 4다.
2. **스키마 동등 검사.** 필수 필드 누락(값이 `null`이면 누락 아님), 미지 필드, 타입, enum·상수(대소문자 구분), 정수 범위 1~999, 문자열 길이(코드 포인트 기준), `lines` 100개·`options` 16개, `issues` 중복, `UNREADABLE`↔빈 목록.
3. **스키마 밖 엄격 검사.** 정수 필드의 소수·지수 토큰(`2.0`, `1e2`), 공백뿐인 문자열, 짝 없는 서로게이트 이스케이프.
4. **의미 검사.** `UNREADABLE`은 `IMAGE_UNREADABLE`. `rawText`가 `null`인 줄은 품목명·정규화 이름·온도·사이즈·옵션(`[]` 포함)·수량을 보고할 수 없다(`MISSING_EVIDENCE`).

## 주요 결정과 근거

- **스키마 검증기를 운영 의존성으로 넣지 않았다.** 정수 토큰, 공백 문자열, 근거 원문처럼 스키마로 표현할 수 없는 검사를 어차피 직접 구현해야 하고, 응답 하나의 구조가 작다. 테스트 전용 의존성인 `com.networknt:json-schema-validator`로 리소스 스키마와 같은 판정을 내리는지 대조한다(`ReceiptExtractionSchemaParityTests`). 이 테스트는 스키마 검증기가 `2.0`과 `"schemaVersion":1.0`을 통과시킨다는 점도 보여 준다.
- **전용 `JsonMapper`를 쓴다.** Spring 전역 Jackson 설정을 바꾸지 않는다. 중복 키·깊이·추가 문서는 Jackson 기능 대신 토큰을 직접 읽어 검사해 위반 종류를 정확히 구분한다. Jackson 예외 메시지에는 응답 일부가 들어 있으므로 보관하지 않는다.
- **공백뿐인 문자열**은 `String.isBlank()`보다 넓게 본다. NBSP, 전각 공백, 제로폭 공백·BOM 같은 서식 문자, 제어 문자만으로 된 값도 판독 근거가 될 수 없어 거절한다. 앞뒤 공백이 있는 정상 문자열은 원문 그대로 보존한다.
- **불확실 이슈는 거절하지 않고 사용만 제한한다.** 원본은 최초본 저장과 담당자 검토에 쓰고, `usable*()`은 같은 필드의 이슈가 있으면 `null`이다. `NAME_UNCLEAR`→정규화 이름, `TEMPERATURE_UNCLEAR`→온도, `SIZE_UNCLEAR`→사이즈, `OPTIONS_UNCLEAR`·`OPTION_ATTACHMENT_UNCLEAR`→옵션, `QUANTITY_UNCLEAR`→수량이다. `CROPPED_OR_BLURRED`는 특정 필드가 없어 값을 지우지 않는다. `UNASSIGNED_OPTION`·`UNREADABLE_REGION`의 사용 가능 수량은 항상 `null`이다. 기본 수량 1이나 필수 옵션 기본값을 채우지 않는다.
- **검증 완료 보장은 `Valid` 타입이 진다.** `ReceiptExtractionV1`·`ExtractedLineV1`은 누구나 만들 수 있는 원본 값 레코드다. record의 표준 생성자는 record와 같은 접근 범위를 가져야 해서(JLS §8.10.4) public record인 `Valid`는 검증하지 않은 값을 감쌀 수 있었다(독립 검증 P2). 그래서 `Valid`를 final 클래스로 바꾸고 생성자가 `ReceiptExtractionValidator.ValidationProof`를 요구하게 했다. `ValidationProof`의 생성자는 private이고 유일한 인스턴스는 검증기의 private 필드이므로, 같은 패키지에서도 `validate(byte[])`를 거치지 않고는 `Valid`를 만들 수 없다. 검증 규칙은 다른 클래스에 다시 구현하지 않는다. 8-4b는 `Valid`를 입력으로 받는다.
- **로그에 내용을 남기지 않는다.** 새 클래스는 로깅하지 않고, 이미지·응답 본문·영수증 원문을 담는 타입의 `toString()`은 크기나 종류만 출력한다.

## Fake 분석기

`FakeReceiptImageAnalyzer`는 이미지를 읽지 않고 인스턴스에 고정한 시나리오의 결과를 돌려준다. 전송 증거는 항상 `NOT_SENT`다. 시나리오는 계약서 §3의 8-4 fixture다.

| 시나리오 | 결과 | 검증 결과 |
|---|---|---|
| `NORMAL`, `SAME_COMBINATION_LINES`, `HOT_ICE_SPLIT`, `REQUIRED_OPTION_MISSING`, `UNREGISTERED_OPTION`, `QUANTITY_NULL`, `PARTIAL` | `Success` | `Valid` |
| `QUANTITY_STRING`, `QUANTITY_DECIMAL`, `DUPLICATE_KEY`, `UNKNOWN_FIELD` | `Success` | `INVALID_RESPONSE`(`WRONG_TYPE`, `NON_INTEGER_NUMBER`, `DUPLICATE_KEY`, `UNKNOWN_FIELD`) |
| `UNREADABLE` | `Success` | `IMAGE_UNREADABLE` |
| `TIMEOUT` | `Failure(TIMEOUT)` | 해당 없음 |

필수 옵션 누락과 미등록 옵션은 카탈로그가 있어야 판단할 수 있으므로 8-4a에서는 정상 구조의 입력만 제공하고 판정은 8-4b가 한다.

**활성화.** `miri.receipt.analysis.analyzer=fake`를 명시할 때만 빈을 등록하고, `miri.receipt.analysis.fake-scenario`(기본 `NORMAL`)로 시나리오를 고른다. `application.yaml`과 `local` 프로필에는 이 값이 없으므로 기본·운영 실행에서는 분석기 빈이 생기지 않는다. 실제 분석기가 없을 때 Fake로 대체하는 경로를 두지 않는다.

## 해석과 후속 확인 사항

- 계약서의 "`UNREADABLE`과 빈 목록은 `IMAGE_UNREADABLE`"은 `UNREADABLE`(스키마상 빈 목록)을 뜻하는 것으로 해석했다. `COMPLETE`·`PARTIAL`에 빈 목록은 스키마의 `else: minItems 1` 위반이므로 `INVALID_RESPONSE`(`COVERAGE_LINES_MISMATCH`)다. 둘 다 실패이며 실패 코드만 다르다.
- 근거 원문 검사는 `rawText`의 존재만 확인한다. `rawItemName`이 `rawText`의 부분 문자열인지는 OCR 표기 차이 때문에 강제하지 않았다. 수량·옵션이 원문 단서와 맞는지는 계약서대로 매칭·검토 단계(8-4b, 8-5)에서 다룬다.
- `AnalysisOutcome.Failure`는 7개 코드를 모두 받는다. `WORKER_LOST`처럼 Worker만 쓰는 코드를 분석기가 반환하지 못하게 할지는 8-6에서 정한다.
- 문자열 안의 이스케이프된 제어 문자(예: `\u0000`이 섞인 값)는 계약서에 금지 규정이 없어 허용한다. 제어 문자만으로 된 값은 공백뿐인 문자열로 거절한다.
