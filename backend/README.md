# MIRI 백엔드

Spring Boot 기반 API 서버입니다. 현재 회원 기능(회원가입, 세션 로그인·로그아웃, 내 정보 조회, 닉네임 변경), 카페·메뉴 조회 API, 모집 API(작성, 목록, 상세, 수정, 마감, 취소), 참여·주문 API(내 주문 저장·철회·조회, 담당자 주문 취합), 구매 API(구매 시작, 실제 구매 수량·사유 저장, 정상 구매 일괄 반영, 요청 금액 저장, 수동 구매 확정, 픽업 완료, PURCHASING 취소, 담당자 구매 시트, 확정 이후 참여자 구매 결과 공개), 담당자 공지, 마감 이후 예상 복귀 시각 변경, 내 활동(작성·참여한 모집)을 구현했습니다.

## 기술 스택

| 항목 | 버전 |
|---|---|
| Java | 21 (Gradle toolchain) |
| Spring Boot | 4.1.3 (Web MVC, Security, Data JPA, Validation, Flyway) |
| Gradle | 9.9.2 (Wrapper 포함, 별도 설치 불필요) |
| MySQL | 8.4 |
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

모든 API는 `/api` 아래에 있고, 변경 요청에는 CSRF 토큰이 필요합니다. 프론트엔드 연동 시 주의사항은 [frontend/README.md](../frontend/README.md#백엔드-연동-예정)에 있습니다.

## 패키지 구조

```text
com.miri.backend
├── activity        내 활동 조회 (controller, domain, dto, service)
├── cafe            카페·메뉴 조회 (controller, domain, dto, repository, service)
├── participation   참여와 주문 저장·철회·조회 (controller, domain, dto, repository, service)
├── purchase        구매 시작, 실제 구매 수량, 일괄 반영, 요청 금액, 확정, 픽업 완료, 구매 시트 (controller, domain, dto, service)
├── recruitment     모집 작성·조회·수정·마감·취소 (controller, domain, dto, repository, service)
├── global
│   ├── config      JPA, Security 설정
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
