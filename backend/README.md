# MIRI 백엔드

Spring Boot 기반 API 서버입니다. 현재 회원 기능(회원가입, 세션 로그인·로그아웃, 내 정보 조회, 닉네임 변경), 카페·메뉴 조회 API, 모집 API(작성, 목록, 상세, 수정, 마감, 취소), 참여·주문 API(내 주문 저장·철회·조회, 담당자 주문 취합), 구매 API(구매 시작, 실제 구매 수량·사유 저장, 정상 구매 일괄 반영, 요청 금액 저장, 수동 구매 확정, 픽업 완료, PURCHASING 취소, 담당자 구매 시트, 확정 이후 참여자 구매 결과 공개), 담당자 공지, 마감 이후 예상 복귀 시각 변경, 내 활동(작성·참여한 모집)을 구현했습니다.

## 기술 스택

| 항목 | 버전 |
|---|---|
| Java | 21 (Gradle toolchain) |
| Spring Boot | 4.1.3 (Web MVC, Security, Data JPA, Validation, Flyway) |
| Gradle | 9.9.2 (Wrapper 포함, 별도 설치 불필요) |
| MySQL | 8.4 |
| API 문서 | springdoc-openapi 3.2.0 (OpenAPI 3.1, Swagger UI). 로컬 개발에서만 사용 |
| 테스트 | JUnit 5, Spring Boot Test, Testcontainers |

## 실행 환경

- **JDK 21**: Gradle 실행에 JDK 21을 사용합니다. `java -version`이나 `JAVA_HOME`이 21을 가리키는지 확인합니다.
- **Docker Desktop**: 로컬 MySQL(Docker Compose)과 테스트(Testcontainers)에 모두 필요합니다.
- MySQL을 PC에 직접 설치할 필요는 없습니다.

## 환경변수

`.env.example`을 복사해 `.env`를 만들고 값을 바꿉니다. `.env`는 Git에서 제외됩니다.

```bash
cd backend
cp .env.example .env
```

| 이름 | 용도 |
|---|---|
| `MYSQL_ROOT_PASSWORD` | Docker MySQL root 비밀번호 (Compose만 사용) |
| `MYSQL_PASSWORD` | `miri` 계정 비밀번호 (Compose와 Spring Boot가 함께 사용) |
| `SESSION_COOKIE_SECURE` | 세션 쿠키 Secure 속성. 기본 `false`, HTTPS 배포에서는 `true` |

Docker Compose는 `.env`를 자동으로 읽지만 **Spring Boot는 읽지 않습니다.** 애플리케이션을 실행하는 셸이나 IDE 실행 설정에 `MYSQL_PASSWORD`를 따로 지정합니다.

## 실행

```bash
cd backend
docker compose up -d          # MySQL 8.4 (127.0.0.1:3306, DB miri, 계정 miri)
```

PowerShell

```powershell
$env:MYSQL_PASSWORD = "<.env의 MYSQL_PASSWORD>"
.\gradlew.bat bootRun
```

Git Bash, macOS, Linux

```bash
export MYSQL_PASSWORD='<.env의 MYSQL_PASSWORD>'
./gradlew bootRun
```

서버는 `http://localhost:8080`에서 시작하고, 시작할 때 Flyway가 마이그레이션을 적용합니다. IntelliJ에서는 `BackendApplication` 실행 설정의 Environment variables에 `MYSQL_PASSWORD`를 넣습니다.

MySQL 중지는 `docker compose stop`입니다. `docker compose down -v`는 로컬 DB 데이터까지 삭제하므로 주의합니다.

## Swagger UI (로컬 API 테스트)

프론트엔드 없이 API를 직접 호출하고 명세를 확인합니다. **`local` 프로필로 실행할 때만 열립니다.** 기본 설정(`application.yaml`)에서는 꺼져 있으므로 운영 환경에서 프로필을 지정하지 않으면 문서 경로가 없고, 다른 정의되지 않은 경로처럼 거부됩니다(비로그인 401, 로그인 403).

### 실행

위의 [실행](#실행)과 같고 `SPRING_PROFILES_ACTIVE=local`만 추가합니다.

PowerShell

```powershell
$env:MYSQL_PASSWORD = "<.env의 MYSQL_PASSWORD>"
$env:SPRING_PROFILES_ACTIVE = "local"
.\gradlew.bat bootRun
```

Git Bash, macOS, Linux

```bash
export MYSQL_PASSWORD='<.env의 MYSQL_PASSWORD>'
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun
```

IntelliJ에서는 `BackendApplication` 실행 설정의 Active profiles에 `local`을 넣습니다. 시작 로그에 `The following 1 profile is active: "local"`이 보이면 됩니다.

| 주소 | 내용 |
|---|---|
| http://localhost:8080/swagger-ui.html | Swagger UI |
| http://localhost:8080/v3/api-docs | OpenAPI 명세(JSON) |
| http://localhost:8080/v3/api-docs.yaml | OpenAPI 명세(YAML) |

두 형식 모두 프론트엔드 코드 생성이나 Postman 가져오기에 사용할 수 있습니다. 서버를 `local` 프로필로 실행한 뒤 브라우저에서 위 주소를 열거나 `curl.exe http://localhost:8080/v3/api-docs.yaml -o openapi.yaml`로 YAML 파일을 저장할 수 있습니다.

모집·주문을 시험하려면 [개발용 카페·메뉴 샘플 데이터](#개발용-카페메뉴-샘플-데이터)를 먼저 적재합니다. 요청 예시의 카페·메뉴·옵션 ID(900001, 902001 등)는 샘플 데이터 기준입니다.

### 인증과 CSRF

인증은 세션 쿠키(`JSESSIONID`), 변경 요청(POST, PUT, PATCH, DELETE)은 `X-CSRF-TOKEN` 헤더가 필요합니다. Swagger UI도 이 규칙을 그대로 따릅니다. 세션 쿠키는 같은 주소라 브라우저가 자동으로 보내고, CSRF 토큰만 직접 넣습니다.

1. **인증** > `GET /api/auth/csrf`를 Execute하고 응답의 `token`을 복사합니다.
2. 오른쪽 위 **Authorize** > `csrf` 칸에 토큰을 넣고 Authorize를 누릅니다. `session` 칸은 비워 둡니다.
3. `POST /api/auth/signup`으로 가입합니다. 비로그인 상태에서만 가능하고, 가입해도 로그인되지 않습니다.
4. `POST /api/auth/login`에 `email`, `password`를 넣고 Execute합니다. 폼 본문(`application/x-www-form-urlencoded`)만 받습니다.
5. **로그인하면 세션 ID와 CSRF 토큰이 바뀝니다.** `GET /api/auth/csrf`를 다시 실행하고, Authorize에서 `csrf`를 Logout한 뒤 새 토큰을 넣습니다. 바꾸지 않으면 변경 요청이 403 `INVALID_CSRF_TOKEN`입니다.
6. 자물쇠 표시가 있는 API를 호출합니다. 담당자 전용 API를 다른 회원으로 호출하면 403 `ACCESS_DENIED`입니다.
7. `POST /api/auth/logout`으로 로그아웃합니다. 세션이 없어지므로 다시 시작할 때는 1번부터 합니다.

두 회원(담당자와 참여자)으로 시험하려면 다른 브라우저나 시크릿 창을 하나 더 씁니다. 같은 브라우저의 탭은 세션 쿠키를 함께 씁니다.

### 예: 모집부터 픽업 완료까지

| 순서 | 회원 | API |
|---|---|---|
| 1 | 담당자 | `POST /api/recruitments`. 예시의 `deadlineAt`, `expectedReturnAt`을 현재부터 24시간 이내로 바꿉니다 |
| 2 | 참여자 | `PUT /api/recruitments/{id}/participations/me` |
| 3 | 담당자 | `POST .../close` → `POST .../purchase/start` → `POST .../purchase/apply-all` |
| 4 | 담당자 | `GET .../purchase`에서 참여자의 `participationId`를 보고 `PATCH .../purchase/amounts` |
| 5 | 담당자 | `POST .../purchase/confirm` → `POST .../complete` |
| 6 | 참여자 | `GET .../participations/me`(구매 결과), `GET /api/members/me/recruitments?bucket=done` |

### 문서 구성

- API는 인증, 회원, 카페·메뉴, 모집, 참여·주문, 구매, 영수증, 내 활동으로 나눴습니다. 오류 응답은 모두 `{"code","message"}`입니다.
- 명세에는 `/api` 아래의 API만 넣습니다. 로그인·로그아웃은 Spring Security 필터가 처리하므로 `OpenApiConfig`에서 직접 추가했습니다.
- 설정은 `global/config/OpenApiConfig`와 `application.yaml`의 `local` 프로필 문서에 있습니다. `application-local.yaml`은 개인 인증 정보용으로 Git에서 제외되므로 공용 설정을 넣지 않습니다. 문서 경로(`/swagger-ui/**`, `/v3/api-docs/**`)의 GET만 별도 보안 체인에서 공개하며, API의 인증·CSRF 규칙은 바꾸지 않았습니다.
- `OpenApiDocsTests`가 명세와 구현이 같은지 확인합니다(API 목록, 보안 표시와 실제 401·403, 요청 예시의 유효성). `OpenApiDisabledTests`는 기본 설정에서 문서가 꺼지는지 확인합니다. API를 추가하거나 바꾸면 컨트롤러의 `@Operation`, `@ApiResponse`를 함께 고칩니다.

## Flyway 마이그레이션

- 스키마는 Flyway로만 바꿉니다. JPA는 `ddl-auto: validate`로 엔티티와 스키마가 일치하는지만 검사합니다.
- 파일 위치는 `src/main/resources/db/migration/`이며 이름은 `V{번호}__{설명}.sql`입니다.
- **이미 커밋된 마이그레이션 파일은 수정하지 않습니다.** 변경이 필요하면 새 버전 파일을 추가합니다. 수정하면 팀원의 로컬 DB에서 체크섬 오류가 납니다.
- 여러 사람이 동시에 마이그레이션을 추가하면 번호가 겹칠 수 있으므로 새 파일을 만들기 전에 다른 담당자와 번호를 공유합니다.

| 버전 | 내용 |
|---|---|
| V1 | `member` |
| V2 | `local_credential` |
| V3 | `cafe`, `menu_category`, `menu`, `menu_option_group`, `menu_option` |
| V4 | `recruitment` |
| V5 | `participation`, `order_item`, `order_item_option` |
| V6 | 구매 컬럼 추가: `recruitment`의 구매 시각 3개, `participation`의 요청 금액·재확인, `order_item`의 실제 수량·사유 |
| V7 | 공지 컬럼 추가: `recruitment.notice_body`, `notice_updated_at` |
| V8 | 영수증 슬롯과 이미지 리비전 `receipt`, `receipt_image` |

## 영수증 이미지 API

기본 경로는 `/api/recruitments/{recruitmentId}/receipt`입니다. 현재 구매 담당자만 접근할 수 있습니다. 세 엔드포인트 모두 `X-Miri-Expected-Actor`에 로그인한 회원 ID를 한 번 보내며, 성공 응답의 `X-Miri-Actor`에서 처리한 회원을 확인합니다. `PUT`에는 세션 CSRF 토큰을 `X-CSRF-TOKEN`으로 함께 보냅니다.

| 메서드와 경로 | 요청과 응답 |
|---|---|
| `PUT /receipt` | `multipart/form-data` 파트 `image`(JPEG·PNG 바이너리)와 `expectedRevision`(텍스트). UUID `Idempotency-Key` 필수. 최초에는 `expectedRevision=0`, 교체는 `GET /receipt`의 `lastRevision`을 사용합니다. 최초 `201`과 `Location`, 교체 `200`. 본문 `{receiptId, revision, uploadedAt}`. |
| `GET /receipt` | `200`에 `receiptId`, `lastRevision`, `image`를 제공합니다. 등록 전에는 ID·이미지가 `null`, 리비전이 `0`입니다. 이미지 메타데이터에는 `revision`, `availability`, `contentType`, `byteSize`, 해상도, 등록·만료 시각이 포함됩니다. |
| `GET /receipt/image?revision=…` | `200`으로 현재 이미지를 비공개 스트리밍합니다. 실제 저장 MIME과 `private, no-store`가 적용됩니다. |

등록·교체는 `PURCHASING` 동안 가능합니다. 조회는 `PURCHASING`, `PURCHASE_CONFIRMED`, `COMPLETED`, `CANCELLED`에서 담당자에게 허용됩니다. 이전 리비전·버전 충돌은 `409 RECEIPT_REVISION_CONFLICT`, 같은 요청 키로 다른 바이트나 기대 리비전을 보내면 `409 RECEIPT_IDEMPOTENCY_CONFLICT`입니다. 같은 키·같은 요청은 기존 등록 응답을 재사용합니다. 현재 이미지가 만료되면 파일 조회는 `410 RECEIPT_IMAGE_EXPIRED`입니다. 업로드 용량 초과는 `413 RECEIPT_IMAGE_TOO_LARGE`, 지원하지 않는 이미지나 요청 타입은 `415 UNSUPPORTED_RECEIPT_IMAGE_TYPE`, 손상·해상도·애니메이션 문제는 `400 INVALID_RECEIPT_IMAGE`입니다. 미등록은 `404 RECEIPT_NOT_FOUND`, 저장소 I/O 실패는 `503 RECEIPT_STORAGE_UNAVAILABLE`입니다. 이미지 응답에 저장 키나 원본 파일명이 포함되지 않습니다.

`GET /receipt`의 `latestAttempt`, `effectiveAnalysisId`는 분석 연동 전 `null`, `analysisEditable`은 `false`입니다. `remainingCalls`는 초기 설정값 2입니다. 자세한 제약과 후속 연결은 [영수증 이미지 DB 설계](../docs/design/database/receipt-image-schema.md)를 참고하세요.

### 파일 볼륨 설정

백엔드 프로세스의 `MIRI_RECEIPT_STORAGE_ROOT` 기본값은 `./data/receipts`입니다. 컨테이너에서는 전용 영속 볼륨을 예를 들어 `--mount type=volume,source=miri-receipts,target=/var/lib/miri/receipts`로 마운트하고, `MIRI_RECEIPT_STORAGE_ROOT=/var/lib/miri/receipts`를 설정합니다. 컨테이너를 다시 만들 때 같은 볼륨을 연결해야 합니다. 앱 계정에만 읽기·쓰기를 허용하고 공개 정적 파일 경로와 분리합니다. 볼륨은 같은 디렉터리에서 하드 링크 생성이 가능해야 합니다. 앱은 시작할 때 게시·조회·삭제를 확인합니다.

`MIRI_RECEIPT_MAX_FILE_SIZE`와 `MIRI_RECEIPT_MAX_REQUEST_SIZE`의 기본값은 각각 5 MiB, 6 MiB입니다. Tomcat은 거절된 업로드의 본문을 최대 7 MiB까지 소비해 6 MiB 경계에서 클라이언트가 `413`을 받을 수 있게 합니다. 이 버퍼의 상한은 `MIRI_RECEIPT_MAX_SWALLOW_SIZE`로 조정합니다. [Tomcat HTTP Connector 설정](https://tomcat.apache.org/tomcat-11.0-doc/config/http.html#Standard_Implementation)

해상도·보관·정리 주기는 `application.yaml`의 `miri.receipt` 설정과 환경변수로 관리합니다. 파일·해상도 제한을 V8의 DB 저장 범위보다 넓힐 때는 스키마 변경이 필요합니다. 구매 확정·취소의 7일 단축 시계는 설정으로 준비했으며 연결은 후속 Task에서 적용합니다.

`MIRI_RECEIPT_IMAGE_PROCESSING_CONCURRENCY`는 인스턴스별 이미지 처리 동시 허용량입니다. 기본값은 `1`이며 양의 정수로 설정합니다. 한도가 차면 신규 요청은 `503 RECEIPT_IMAGE_PROCESSING_BUSY`를 즉시 반환합니다. 이미 성공한 멱등 재전송은 한도와 관계없이 기존 응답을 반환합니다.

### 분석 응답 검증과 Fake 분석기

`receipt.analysis` 패키지에 공급자 독립 분석 계약, JSON Schema V1 응답 검증, 고정 fixture를 돌려주는 Fake 분석기가 있습니다. 아직 분석 API와 Worker에 연결되지 않았습니다. Fake는 `miri.receipt.analysis.analyzer=fake`를 명시할 때만 등록되며 시나리오는 `miri.receipt.analysis.fake-scenario`(기본 `NORMAL`)로 고릅니다. 기본 설정에는 이 값이 없어 운영 실행에서 Fake가 쓰이지 않습니다. 검증 순서와 결정 근거는 [영수증 분석 응답 검증 설계](../docs/design/receipt-analysis-validation.md)를 참고하세요.

`receipt.comparison` 패키지는 검증 완료 결과(`ExtractionValidationResult.Valid`)를 모집 카페의 카탈로그·마감 주문 스냅샷과 대조해 메뉴·옵션 조합을 식별하고 `MATCH`·`MISMATCH`·`UNKNOWN`을 판정합니다. DB 조회와 결과 저장은 아직 연결되지 않았습니다. 규칙은 [영수증 매칭·비교 설계](../docs/design/receipt-comparison.md)를 참고하세요.

## 개발용 카페·메뉴 샘플 데이터

카페·메뉴 데이터는 Flyway가 넣지 않습니다. 로컬 개발과 프론트 연동에 필요하면 샘플 SQL을 직접 적재합니다. 샘플은 지점 2곳(메가커피 가천대역점, 스타벅스 가천대점)입니다. **지점명만 실제 이름이고 메뉴, 가격, 옵션은 개발용 가상 데이터**이며 주소는 넣지 않았습니다. 실제 메뉴 데이터를 확보하면 별도 SQL로 등록합니다.

| 파일 | 용도 |
|---|---|
| `sql/sample-cafe-menu.sql` | 샘플 데이터 적재. ID 900000 이상 사용 |
| `sql/check-cafe-menu.sql` | 데이터 정합성 점검. 모든 쿼리가 0행이어야 정상 |

**적재 (로컬 개발 DB만)**

1. `bootRun`을 한 번 실행해 V3 마이그레이션을 적용합니다.
2. 파일을 MySQL 컨테이너에 복사하고 컨테이너 안의 `mysql` 클라이언트로 실행합니다. PowerShell과 Git Bash 모두 같은 명령입니다.

```bash
cd backend
docker compose cp sql/sample-cafe-menu.sql mysql:/tmp/sample-cafe-menu.sql
docker compose exec mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u miri miri < /tmp/sample-cafe-menu.sql'
```

3. 점검 SQL을 같은 방식으로 실행합니다. 아무 행도 출력되지 않으면 정상입니다.

```bash
docker compose cp sql/check-cafe-menu.sql mysql:/tmp/check-cafe-menu.sql
docker compose exec mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u miri miri < /tmp/check-cafe-menu.sql'
```

4. `http://localhost:8080/api/cafes`에서 지점 2곳이 보이는지 확인합니다.

**동작과 주의사항**

- 샘플 전체가 하나의 트랜잭션입니다. 중간에 오류가 나면 아무것도 반영되지 않습니다.
- 같은 샘플이 이미 있으면 다시 실행해도 바뀌는 것이 없습니다.
- 같은 ID나 같은 이름을 가진 다른 데이터가 있으면 `Duplicate entry` 오류로 중단하고 기존 데이터를 수정하지 않습니다. 샘플 행을 직접 고쳤다면 로컬 DB를 초기화한 뒤 다시 실행합니다.
- `mysql`의 `--force` 옵션을 쓰지 않습니다. IDE의 DB 도구로 실행할 때는 "오류 시 중단"으로 실행합니다. 오류 뒤에도 계속 실행하면 마지막 `COMMIT`이 실행되어 일부만 반영됩니다.
- 샘플 ID 때문에 `AUTO_INCREMENT`가 900000대로 올라갑니다. 로컬 DB에서만 생기는 일입니다.
- 2026.11.27에 샘플 지점명을 바꿨습니다(`미리커피 샘플역점` → `메가커피 가천대역점`, `테스트다방 샘플관점` → `스타벅스 가천대점`). 이전 샘플을 적재한 로컬 DB에서 새 샘플을 실행하면 충돌로 중단되고 아무것도 바뀌지 않습니다. 다음 중 하나를 직접 선택해 실행합니다.
  - 로컬 DB를 초기화합니다(`docker compose down -v`). 로컬 DB의 모든 데이터가 지워집니다.
  - 아래 SQL로 이전 샘플 지점명만 바꾼 뒤 샘플을 다시 실행합니다. 이전 샘플 이름일 때만 바뀌며 모집 데이터는 그대로 둡니다.

    ```sql
    UPDATE cafe SET name = '메가커피 가천대역점', address = NULL WHERE id = 900001 AND name = '미리커피 샘플역점';
    UPDATE cafe SET name = '스타벅스 가천대점' WHERE id = 900002 AND name = '테스트다방 샘플관점';
    ```
- 실제 메뉴 데이터의 수집 양식과 SQL 작성 방법은 [카페·메뉴 DB 설계](../docs/design/database/cafe-menu-schema.md) 8장에 있습니다.

## 카페·메뉴 실데이터

지점 3곳(빽다방 성남가천대역점, 메가MGC커피 가천대역점, 스타벅스 가천대학교점)의 실제 메뉴 데이터 등록 SQL은 `sql/cafe-menu-data/`에 있습니다. 샘플과 같은 방식(컨테이너 안의 `mysql` 클라이언트, `--force` 없음)으로 실행하며 샘플과 함께 적재할 수 있습니다. 원본, 변환 도구, ID 매핑, 등록·검증·변경 절차는 [sql/cafe-menu-data/README.md](sql/cafe-menu-data/README.md)에 있습니다.

## 테스트

```bash
./gradlew test          # PowerShell: .\gradlew.bat test
```

Docker가 실행 중이어야 합니다. 로컬 MySQL(Compose)은 켜지 않아도 됩니다. 결과 리포트는 `build/reports/tests/test/index.html`입니다.

### Testcontainers

- DB가 필요한 테스트는 `@Import(TestcontainersConfiguration.class)`를 붙입니다. 테스트 컨텍스트가 `mysql:8.4.13` 컨테이너를 띄우고 `@ServiceConnection`이 접속 정보를 주입합니다.
- 처음 실행할 때 이미지를 내려받으므로 시간이 걸립니다.
- 설정이 다른 테스트 컨텍스트마다 컨테이너가 하나씩 뜹니다. `src/test/resources/spring.properties`의 `spring.test.context.cache.maxSize=8`로 캐시하는 컨텍스트 수를 줄여, 오래 쓰지 않은 컨텍스트와 그 컨테이너를 닫습니다. 기본값(32)으로 두면 전체 테스트 중 컨테이너가 20개 넘게 쌓여 Docker 메모리(8GB)가 부족해지고 컨테이너 기동 시간 초과가 납니다.

### 개발 DB와 테스트 DB 분리

- 테스트는 Testcontainers DB만 사용하고 개발 DB(Compose MySQL)에 접속하지 않습니다.
- `src/test/resources/config/application.yaml`은 테스트 기본 접속 주소를 사용할 수 없는 값으로 덮어씁니다.
- `TestDatabaseGuardContextCustomizerFactory`가 Testcontainers 이외의 DataSource, Flyway, JPA 접속 설정을 감지하면 테스트를 실패시킵니다.
- 개발 DB는 설계 실험이나 테스트 데이터 정리 용도로도 사용하지 않습니다.

## API와 정책 문서

| 문서 | 내용 |
|---|---|
| [회원 정책](../docs/policies/member-policy.md) | 회원 정책, 회원 API와 오류 코드(21장) |
| [회원 DB 설계](../docs/design/database/member-schema.md) | 테이블, 제약 조건, 실측 결과 |
| [카페·메뉴 정책](../docs/policies/cafe-menu-policy.md) | 카페·메뉴 정책, 조회 API와 오류 코드(9장) |
| [카페·메뉴 DB 설계](../docs/design/database/cafe-menu-schema.md) | 테이블, 제약 조건, 데이터 적재 방법, 실측 결과 |
| [DB 논리 설계](../docs/design/database/logical-model.md), [ERD](../docs/design/database/erd.md) | 전체 도메인 모델 |

모든 API는 `/api` 아래에 있고, 변경 요청에는 CSRF 토큰이 필요합니다. 로컬에서는 [Swagger UI](#swagger-ui-로컬-api-테스트)에서 전체 API 명세를 보고 직접 호출할 수 있습니다. 프론트엔드 연동 시 주의사항은 [frontend/README.md](../frontend/README.md#백엔드-연동-예정)에 있습니다.

## 패키지 구조

```text
com.miri.backend
├── activity        내 활동 조회 (controller, domain, dto, service)
├── cafe            카페·메뉴 조회 (controller, domain, dto, repository, service)
├── participation   참여와 주문 저장·철회·조회 (controller, domain, dto, repository, service)
├── purchase        구매 시작, 실제 구매 수량, 일괄 반영, 요청 금액, 확정, 픽업 완료, 구매 시트 (controller, domain, dto, service)
├── recruitment     모집 작성·조회·수정·마감·취소 (controller, domain, dto, repository, service)
├── global
│   ├── config      JPA, Security, OpenAPI(Swagger) 설정
│   ├── entity      공통 엔티티 (생성·수정 시각)
│   ├── error       ErrorCode, 공통 오류 응답, 예외 처리
│   └── security    로그인·인증 실패 JSON 응답, CSRF 발급, 로그인 요청 검사
└── member
    ├── controller  회원가입, 내 정보 API
    ├── domain      Member, LocalCredential, 입력 정책
    ├── dto
    ├── repository
    ├── security    인증 처리, 로그인 실패 제한
    └── service
```

새 도메인은 `member`와 같은 구조로 패키지를 추가합니다.
