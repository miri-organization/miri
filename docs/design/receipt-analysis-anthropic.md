# 영수증 분석 Anthropic Claude 분석기 설계 (Task 8-7)

| 항목 | 내용 |
|---|---|
| 상태 | 잠정 공급자로 구현. HTTP 스텁 테스트만 수행했고 실제 API 호출은 하지 않았다. 독립 검증 전 |
| 공급자 | Anthropic Claude(Messages API). 팀원의 공급자 비교 실험 전, 사용자가 Claude Sonnet 5.5로 먼저 진행하기로 정했다(2026-12-10). 최종 공급자는 비교 결과를 보고 다시 정한다 |
| 코드 | `backend/src/main/java/com/miri/backend/receipt/analysis/AnthropicReceiptImageAnalyzer.java`, `AnthropicAnalyzerProperties.java` |
| 리소스 | 공급자 출력 스키마 `receipt/analysis/anthropic/receipt-extraction-v1.output-schema.json`, 지시문 `receipt/analysis/prompts/receipt-v4/` 및 이전 `receipt-v1.txt` (아래 §8) |
| 의존성 | 공식 Java SDK `com.anthropic:anthropic-java:3.16.0` |
| 범위 밖 | 실제 API 호출과 모델 평가(별도 승인), 공급자 보관·학습 정책 운영 승인(계약서 §8 D-09), 프론트엔드 |

## 1. 구성

`ReceiptImageAnalyzer` 계약(계약서 §3) 뒤에 붙는 외부 분석기다. Worker·호출 회계·검증기·비교기는 바꾸지 않았다. `external()`은 `true`라서 Worker가 호출 전에 전송 예약(`DISPATCHING`)을 하고 결과의 전송 증거로 회계를 마친다.

| 단계 | 내용 |
|---|---|
| 요청 | `POST /v1/messages`. `system`에 지시문, 사용자 메시지에 base64 이미지 블록과 짧은 지시를 넣는다 |
| 형식 | `output_config.format`(`json_schema`)에 공급자 출력 스키마를 넣어 구조화 출력으로 받는다 |
| 사고 | `thinking`을 보내지 않는다. Sonnet 5.5는 사고를 끌 수 없으므로(`disabled`는 400) 기본(적응형)을 두고 `output_config.effort`로 깊이를 조절한다 |
| 응답 | `stop_reason=end_turn`의 텍스트 블록을 이어 붙여 검증 없이 `Success(SENT)`로 돌려준다. 계약 검증은 Worker가 `ReceiptExtractionValidator`로 한다 |

## 2. 설정

`miri.receipt.analysis.analyzer=anthropic`일 때만 빈을 만든다. 기본·로컬 설정에는 `analyzer`를 두지 않는다(기존 규칙 그대로).

| 키(`miri.receipt.analysis.anthropic.`) | 환경변수 | 기본값 | 설명 |
|---|---|---|---|
| `api-key` | `MIRI_RECEIPT_ANALYSIS_ANTHROPIC_API_KEY` | 없음 | 비면 기동 실패. 로그·`toString`에 남기지 않는다 |
| `model` | `MIRI_RECEIPT_ANALYSIS_ANTHROPIC_MODEL` | 없음 | 비면 기동 실패. Sonnet 5.5로 쓸 때 값은 `claude-sonnet-5-5`. 코드에 고정하지 않는다 |
| `base-url` | 없음 | SDK 기본 | 테스트에서 로컬 스텁 주소를 넣는다 |
| `timeout` | `..._TIMEOUT` | 30s | 호출 한 번의 전체 제한(계약서 §5). `lease`(60s)보다 짧아야 기동한다 |
| `max-tokens` | `..._MAX_TOKENS` | 16000 | 사고 토큰 포함. 1~32000 |
| `effort` | `..._EFFORT` | low | `low`~`max`. 비우면 보내지 않는다 |

## 3. 결정 사항

- **SDK 자동 재시도 끔(`maxRetries=0`).** 계약서는 재시도를 Worker 책임으로 둔다. SDK가 다시 보내면 한 시도에서 여러 번 전송되어 모집당 2회 호출 회계가 실제 전송 수와 어긋난다.
- **전송 계층 재전송도 막음(독립 검증 P1).** `maxRetries=0`만으로는 OkHttp가 503 + `Retry-After: 0`에서 같은 요청을 한 번 더 보내고 3xx 리다이렉트를 따라갔다. SDK 인터셉터(`SingleAttemptHttpClient`)로 두 가지를 건다. 본문을 1회용(`isOneShot`)으로 표시하면 OkHttp가 본문이 있는 후속 요청(503 `Retry-After: 0`, 421 HTTP/2 연결 병합, 307·308)을 보내지 않고 받은 응답을 돌려준다. 리다이렉트 추적을 끄면 본문 없이 GET으로 바꿔 보내는 301·302·303도 따라가지 않는다. 그 밖의 경로는 이미 막혀 있다. 연결 실패·408 재시도는 SDK가 OkHttp `retryOnConnectionFailure=false`로 고정하고, 401·407 인증 재시도는 인증기를 등록하지 않아 일어나지 않는다. 받은 3xx는 응답을 받았으므로 `PROVIDER_UNAVAILABLE`(`SENT`)이다.
- **공급자 출력 스키마를 따로 둠.** 구조화 출력은 `minLength`·`maxLength`·`minimum`·`maximum`·`maxItems`·`uniqueItems`·`if/then/else`를 지원하지 않는다(공식 문서 Structured outputs). 계약 스키마에서 이 제약만 빼고 설명(`description`)으로 옮겼다. 필드·필수 목록·열거값은 같다. 빠진 제약은 기존 검증기가 그대로 막는다. 계약서 §3의 "공급자별 표현식 제약과 변환은 8-7 어댑터에서 처리한다"에 해당한다. `AnthropicOutputSchemaTests`가 지원 키워드만 쓰는지, 계약 스키마가 통과시키는 문서를 모두 통과시키는지 확인한다.
- **null 허용은 `anyOf`.** 타입 배열(`["string","null"]`) 지원 여부를 공식 문서에서 확인하지 못해 `anyOf: [{type}, {type: null}]`로 썼다.
- **지시문 버전별 리소스.** Anthropic 기동 시 설정된 버전의 공통·카페별 파일을 모두 확인한다. 지원하지 않는 버전, 누락·읽기 실패·빈 파일·잘못된 UTF-8이면 기동을 막는다. 실행 시 알 수 없는 키는 보내지 않고 `PROVIDER_UNAVAILABLE`(`NOT_SENT`)로 끝낸다.
- **거부 시 다른 모델로 넘기지 않음.** 서버 측 `fallbacks`(베타)는 쓰지 않았다. 다른 모델로 넘기면 승인하지 않은 모델에 이미지가 전송되고 비용도 달라진다. 거부는 `PROVIDER_REFUSED`로 끝낸다.
- **인증 헤더.** SDK 3.16은 설정한 키를 `Authorization: Bearer`로 보낸다. 테스트는 `x-api-key`와 `Authorization` 중 하나에 설정한 키만 실렸는지 확인한다.

## 4. 실패 정규화

공급자 메시지와 응답 원문은 결과에 담지 않는다. 계약서 §5에 따라 공급자 응답을 받았으면 `SENT`, 전송하지 않았음이 확실하면 `NOT_SENT`, 확정할 수 없으면 `UNCERTAIN`이다.

| 상황 | 실패 코드 | 전송 증거 |
|---|---|---|
| `stop_reason=refusal` | `PROVIDER_REFUSED` | `SENT` |
| `max_tokens`·`pause_turn`·`tool_use` 등 그 밖의 종료, 텍스트 없음, 256 KiB 초과, 응답 형식 오류 | `INVALID_RESPONSE` | `SENT` |
| 응답 헤더를 받은 뒤 본문 읽기 중 제한 시간 초과 | `TIMEOUT` | `SENT` |
| 408, 504 | `TIMEOUT` | `SENT` |
| 429, 5xx, 529, 3xx | `PROVIDER_UNAVAILABLE` | `SENT` |
| 그 밖의 4xx(400·401·403·404·413 등) | `PROVIDER_REFUSED` | `SENT` |
| 연결 거부·주소 해석 실패 | `PROVIDER_UNAVAILABLE` | `NOT_SENT` |
| 응답 헤더를 받기 전 제한 시간 초과 | `TIMEOUT` | `UNCERTAIN` |
| 그 밖의 입출력 오류·예상하지 못한 예외 | `PROVIDER_UNAVAILABLE` | `UNCERTAIN` |
| 지시문 없음 | `PROVIDER_UNAVAILABLE` | `NOT_SENT` |

로그에는 실패 코드, 전송 증거, HTTP 상태, 예외 유형, 공급자 요청 ID만 남긴다. API 키, 이미지, 지시문, 응답 본문, 공급자 오류 메시지는 남기지 않는다.

## 5. 테스트

| 테스트 | 내용 |
|---|---|
| `AnthropicReceiptImageAnalyzerTests` | JDK HTTP 서버 스텁. 요청 형식(카페별 지시문, 모델, 이미지 블록, 구조화 출력, effort, `thinking` 미전송), 정상 응답 반환, 거부·잘림·빈 응답·크기 초과·형식 오류, 상태 코드 11종 정규화와 재시도 없음, 전송 계층 재전송 차단(503 `Retry-After: 0`, 408, 301·302·303·307·308에서 실제 요청 1회, 두 번째 시도가 성공할 상황에서도 재전송 없음), 응답 헤더 전 시간 초과(`UNCERTAIN`), 본문 읽기 중 시간 초과(`TIMEOUT`/`SENT`), 연결 거부(`NOT_SENT`), 모르는 지시문 버전, 로그 비노출, 설정 검사 |
| `AnthropicOutputSchemaTests`(4) | 지원 키워드만 사용, 모든 객체 `additionalProperties: false`, 계약 필드·열거값 일치, 계약 유효 문서 통과, 미지 필드·값 거절 |
| `AnthropicAnalyzerConfigurationTests`(3) | 명시 설정과 키·모델이 있을 때만 등록, 기본 설정에서는 꺼짐, 키·모델 없으면 기동 실패 |

## 6. 남은 확인 사항

- **실제 호출 미검증.** 구조화 출력이 이 스키마를 그대로 받아들이는지(복잡도 한도 포함), 이미지 크기·해상도 한도, 응답 지연과 토큰 사용량은 실제 호출에서만 확인할 수 있다. 실제 호출은 키 발급과 별도 승인 후 진행한다.
- **공급자 데이터 정책.** 영수증 이미지를 외부로 보내기 전에 보관·학습 사용·삭제 정책을 운영 승인으로 확인해야 한다(계약서 §8 D-09).
- **429·5xx의 회계.** 계약서대로 응답을 받았으면 `SENT`로 기록하므로 호출 제한·장애 응답도 모집당 2회 한도를 쓴다.
- **지시문 품질.** `receipt-v1`은 계약서 §3의 추출 규칙을 옮긴 초안이다. 새 `receipt-v4`와 이전 버전의 실제 Sonnet 판독 성능은 비교하지 않았다.
- **421 재현 불가.** 421 재전송은 HTTP/2 연결 병합에서만 일어나 HTTP/1.1 스텁으로 재현하지 못했다. 1회용 본문 표시로 막히는 경로이며 503·307·308 테스트가 같은 차단 경로를 확인한다.
- **공급자 교체.** 비교 실험 결과 다른 공급자로 정하면 이 어댑터 대신 새 어댑터를 만든다. Worker·회계·검증·테스트 틀은 그대로 쓴다.

## 7. Task 8 발표용 통합 검증 범위

18826 사용자 테스트 환경은 Fake Provider로 영수증 등록부터 구매 확정까지 검증했다. Anthropic 어댑터의 HTTP 요청·응답 계약은 로컬 스텁으로 검증했다. 실제 LLM API 호출은 미검증 상태다. 실제 공급자의 구조화 출력 수용 여부와 영수증 추출 품질, 이미지 한도, 지연과 토큰 사용량은 별도 검증 과제로 남긴다.

## 8. 카페별 판독 지시문 (receipt-v4)

### 배경과 적용 범위

Task 8 통합 당시(38d4906)에는 모든 지점에 제품 추출 계약을 옮긴 공통 `receipt-v1.txt`를 보냈다. 팀 실험은 상호·금액·할인·후보가 있는 품목 중심 JSON을 사용했고, 서비스는 근거 원문과 불확실성을 포함한 줄 단위 JSON을 사용한다. 실험 지시문을 그대로 붙이면 두 출력 계약이 충돌한다. 이 차이가 당시 미반영 결정의 이유였다는 기록은 확인되지 않았다.

별도 Gemini 작업(ae92b55, 22b3368)의 v2/v3에서 브랜드 규칙 분리, 접수 시 선택 고정, 옵션과 품목 수량 구분을 가져왔다. 두 버전과 본문이 달라 새 이름 `receipt-v4`를 사용한다. 프롬프트 변경 당시에는 `matcher-v1`과 추출 스키마 1을 유지했다. 이후 [matcher-v3](receipt-comparison.md)에서 인쇄 표기와 수량 비교만 개선했다. Gemini 공급자와 공급자별 접미사는 포함하지 않는다.

### 선택과 실행

1. `ReceiptAnalysisRequests`가 모집 잠금 아래 담당자와 영수증 리비전을 확인한다. [카페 정책 M1](../policies/cafe-menu-policy.md)에 따라 지점별 카페 행의 표시명에서 브랜드를 읽는다. 클라이언트가 보낸 브랜드나 사진 속 로고로 선택하지 않는다.
2. `ReceiptPrompts.forCafe`가 표시명 앞뒤 공백을 제거하고 첫 공백 구분 단어를 대소문자 무관하게 비교한다. 아래 키만 기존 `receipt_analysis.prompt_version`에 저장한다. 미지원 지점에는 공통 지시문만 사용한다. 이름이 비슷한 다른 카페에 규칙이 섞이지 않도록 단순 접두어 일치는 사용하지 않는다.
3. `ReceiptAnalysisJobs`는 선점할 때 현재 버전에서 유효한 키인지 확인한다. 지점명이 바뀌어도 다시 선택하지 않는다. 버전이 바뀌어 대기 작업의 키가 맞지 않으면 기존 정책대로 `WORKER_LOST`로 종료한다. `ReceiptAnalysisWorker`는 이미지와 형식, 스키마 버전, 고정된 키를 전달한다.
4. Anthropic 분석기 생성 시 선택한 버전의 리소스를 읽어 불변 맵을 만든다. v4는 `receipt/analysis/prompts/receipt-v4/common.md` 뒤에 빈 줄과 해당 파일 한 개를 붙인다. 맵의 키와 리소스 경로는 코드가 정한다. 지점명·메뉴 목록·주문 내역을 지시문에 넣지 않는다. `POST /v1/messages`의 `system`으로 조립본을 보내고 이미지와 구조화 출력 설정은 §1과 같다.
5. `ReceiptAnalysisRecorder`와 `ReceiptExtractionValidator`가 응답을 검사한다. `ComparisonInputAssembler`가 모집 카페의 카탈로그와 주문 스냅샷을 읽고 `ReceiptComparator`가 매칭·비교한다. 담당자가 수정·재비교한 뒤 실제 수량과 금액을 확인하고 구매를 확정한다. 분석 실패 시 수동 확인 경로도 유지한다.

| 첫 단어 | 고정 키 | 추가 파일 | 실험 규칙의 제품 적용 |
|---|---|---|---|
| 메가MGC커피, 메가커피 | `receipt-v4-mega` | `mega-mgc.md` | 상품명과 숫자 열의 두 줄, 포장·매장과 온도, 옵션 숫자 줄을 구분한다. |
| 빽다방 | `receipt-v4-paik` | `paik-dabang.md` | 키오스크와 옛 POS 순번·열을 구분하고 (ICED)는 온도로, (소프트)는 품목명으로 남긴다. |
| 스타벅스, Starbucks | `receipt-v4-starbucks` | `starbucks.md` | S/T/G/V와 I-를 읽고 온도가 없으면 추측하지 않는다. X-는 불확실로 남기고 개인컵 할인과 0원 옵션을 구분한다. |
| 그 밖의 지점 | `receipt-v4-common` | 없음 | 공통 규칙만 적용한다. |

### 실험과 제품 계약의 차이

- 팀의 공통 규칙에서 인쇄 순서, 개행과 반복 품목 구별, 들여쓰기·0원 옵션, 잘린 값 추측 금지, 단가와 수량 구별을 채택했다. 이미지 문구를 지시로 따르지 않고 근거 원문이 없으면 판독값을 채우지 않는다.
- 팀의 `uncertain`·`notes`는 제품의 `issues`·`coverage`와 소속 불명·판독 불가 줄로 표현한다. v3의 합성 수량 라벨은 원문에 추가하지 않는다. 인쇄된 수량과 옵션의 위치를 보존해 기존 비교기가 근거를 검토하게 한다. 표기 차이 때문에 자동 매칭이 보류될 수 있다.
- 할인·쿠폰·금액을 구별하되 별도 금액 필드로 내보내지 않는다. 상호·사업자 정보와 후보 ID·신뢰도도 추출하지 않는다. 실험의 선택적 카탈로그 블록과 출력 예시를 붙이지 않는다. 금액 계산과 메뉴 대조는 서버의 책임이다.

### 설정·확장·검증

- `miri.receipt.analysis.prompt-version`의 기본값은 `receipt-v4`다. `MIRI_RECEIPT_ANALYSIS_PROMPT_VERSION=receipt-v1`로 이전 공통 방식으로 복귀할 수 있다. 버전 변경 전에는 대기 작업을 확인한다. 분석기 선택 설정은 그대로다. Fake는 지시문을 외부에 보내지 않는다.
- 기존 브랜드의 새 지점은 표시명의 첫 단어가 규칙과 일치하면 같은 파일을 쓴다. 새 브랜드나 규칙 변경 시 기존 버전과 구별되는 새 버전·파일을 준비하고 `ReceiptPrompts`의 고정 키(32자 이내), 브랜드 매핑, 로딩과 선점 허용 목록, 기본 설정을 함께 갱신한다. 미지원 지점이 공통 규칙으로 남는지도 검증한다.
- `ReceiptPromptsTests`가 이름 경계·이전 버전·누락·빈 파일·잘못된 UTF-8을 검사한다. `ReceiptAnalysisWorkerTests`가 Testcontainers MySQL에서 접수 후 카페 이름이 바뀌어도 같은 키가 전달되는지 확인한다. `AnthropicReceiptImageAnalyzerTests`가 로컬 HTTP 스텁으로 네 조합의 전체 system 본문과 이미지 및 스키마를 대조한다. 실제 Sonnet의 판독 품질과 개선율은 측정하지 않았다.
