# MIRI 백엔드

Spring Boot 기반 API 서버입니다. 현재 회원 기능(회원가입, 세션 로그인·로그아웃, 내 정보 조회, 닉네임 변경)을 구현했습니다.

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

## 테스트

```bash
./gradlew test          # PowerShell: .\gradlew.bat test
```

Docker가 실행 중이어야 합니다. 로컬 MySQL(Compose)은 켜지 않아도 됩니다. 결과 리포트는 `build/reports/tests/test/index.html`입니다.

### Testcontainers

- DB가 필요한 테스트는 `@Import(TestcontainersConfiguration.class)`를 붙입니다. 테스트 컨텍스트가 `mysql:8.4.13` 컨테이너를 띄우고 `@ServiceConnection`이 접속 정보를 주입합니다.
- 처음 실행할 때 이미지를 내려받으므로 시간이 걸립니다.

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
| [DB 논리 설계](../docs/design/database/logical-model.md), [ERD](../docs/design/database/erd.md) | 전체 도메인 모델 |

모든 API는 `/api` 아래에 있고, 변경 요청에는 CSRF 토큰이 필요합니다. 프론트엔드 연동 시 주의사항은 [frontend/README.md](../frontend/README.md#백엔드-연동-예정)에 있습니다.

## 패키지 구조

```text
com.miri.backend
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
