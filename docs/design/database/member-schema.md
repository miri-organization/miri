# 회원 DB 상세 설계 (Task 2-2)

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (GPT 검토 및 사용자 최종 승인, 2026.11.25) |
| 대상 | `member`, `local_credential` |
| 제외 | `social_account` (Task 3에서 확정) |
| 관련 문서 | [회원 정책](../../policies/member-policy.md), [DB 논리 설계](logical-model.md), [ERD](erd.md) |

이 문서의 DDL은 설계이며 Flyway 파일은 Task 2-3에서 작성한다.

**[실측]** 은 1회용 MySQL 8.4.13, Flyway 12.4.0, Hibernate 7.4.15, Connector/J 26.10.0에서 확인한 내용이다. 프로젝트 DB에서 확인한 것은 아니다.

## 1. 테이블별 책임

| 테이블 | 책임 | 포함하지 않는 것 |
|---|---|---|
| `member` | 회원의 정체성. 다른 도메인이 참조하는 유일한 대상 | 비밀번호, 외부 식별자 |
| `local_credential` | 비밀번호 로그인 수단 | 이메일(`member`가 유일한 원본) |

`member`에 NULL 허용 비밀번호를 두지 않고 분리한 근거:

- 행의 존재 여부가 일반 로그인 가능 여부를 나타낸다.
- 회원을 조회할 때 비밀번호 해시를 읽지 않는다.
- 소셜 로그인을 추가해도 `member`를 바꾸지 않는다.

## 2. 컬럼 명세

### member

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | Java `Long`과 범위가 같다 |
| `email` | VARCHAR(254) | X | 없음 | 정책상 최대 254자 |
| `email_verified` | BOOLEAN | X | FALSE | 일반 가입의 초기값 |
| `nickname` | VARCHAR(20) | X | 없음 | 정책상 2~20자. 길이는 문자 수 기준 [실측] |
| `created_at` | DATETIME(6) | X | 없음 | 6장 |
| `updated_at` | DATETIME(6) | X | 없음 | 6장 |

### local_credential

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `member_id` | BIGINT | X | 없음 | PK 겸 FK |
| `password_hash` | VARCHAR(255) | X | 없음 | `{bcrypt}` 접두사를 포함하면 약 68자. 알고리즘 교체 여유를 둔다 |
| `created_at`, `updated_at` | DATETIME(6) | X | 없음 | 6장 |

`BOOLEAN`은 `tinyint(1)`로 생성되며 Java `boolean`과 함께 `ddl-auto: validate`를 통과한다 [실측].

## 3. PK, FK와 연관관계

- `member`는 `AUTO_INCREMENT`와 `GenerationType.IDENTITY`를 사용한다. IDENTITY는 `persist()` 시점에 INSERT를 실행한다 [실측].
- `local_credential`은 `member_id`를 PK로 공유한다. 별도 ID와 UNIQUE FK보다 컬럼과 인덱스가 하나씩 적다.
- 관계는 `member` 1 : 0..1 `local_credential`이다.
- FK는 `ON DELETE RESTRICT`다. 탈퇴와 주문 기록 보존 정책이 정해지지 않은 상태에서 연쇄 삭제를 허용하지 않는다.

## 4. 제약조건과 인덱스

| 이름 | 내용 | 보장하는 것 |
|---|---|---|
| `uk_member_email` | UNIQUE(email) | 이메일 유일성 |
| `uk_member_nickname` | UNIQUE(nickname) | 대소문자를 무시한 닉네임 유일성 |
| `ck_member_email_normalized` | 소문자, 앞뒤 공백 없음, ASCII | 정규화 누락 방어 |
| `local_credential` PK | `member_id` | 회원당 자격 증명 최대 1개 |
| `fk_local_credential_member` | FK | 회원 없는 자격 증명 방지 |

- **CHECK는 이메일 형식 전체를 검증하지 않는다.** 빈 문자열과 제어 문자는 통과한다. 서버에서 공백 제거 → 빈 값·길이 → 출력 가능한 ASCII → `Locale.ROOT` 소문자화 → 형식 순으로 검증한다.
- 닉네임 형식과 최소 길이는 변경될 수 있는 입력 규칙이므로 CHECK에 넣지 않고 서버에서 검증한다.
- PK와 UNIQUE 외의 인덱스는 두지 않는다. 로그인 조회는 UNIQUE와 PK로 한 행을 찾는다 [실측].
- 닉네임을 `LOWER(nickname) = ?`로 조회하면 전체 스캔한다 [실측]. Spring Data의 `IgnoreCase` 조회를 사용하지 않는다.

## 5. Character Set과 Collation

| 대상 | Collation | 근거 |
|---|---|---|
| 테이블 기본 | `utf8mb4_0900_ai_ci` | MySQL 8.4 기본값을 명시 |
| `email` | `utf8mb4_0900_bin` | 정규화된 값을 정확히 비교 |
| `nickname` | `utf8mb4_0900_as_ci` | 대소문자만 무시하고 악센트는 구분 |
| `password_hash` | `utf8mb4_0900_bin` | 대소문자를 구분하는 값 |

`email`에 `ascii_bin`을 채택하지 않은 근거 [실측]:

| 확인 항목 | `ascii_bin` | `utf8mb4_0900_bin` |
|---|---|---|
| 비ASCII 이메일 조회 | 오류 1267 | 0건, 정상 |
| 끝 공백이 있는 이메일 조회 | 일치 | 불일치 |

## 6. 생성·수정 시각

- DB는 UTC 기준 `DATETIME(6)`, Java는 `Instant`, 값은 JPA Auditing이 채운다.
- 두 엔티티는 `BaseTimeEntity`를 상속한다. `created_at`은 수정하지 않는다.
- DB 기본값을 두지 않는다. 로컬 MySQL은 `Asia/Seoul`로 동작해 `NOW()`가 UTC보다 9시간 빠르다 [실측]. 직접 SQL로 입력할 때는 `UTC_TIMESTAMP(6)`을 사용한다.
- `Instant`의 표현 정밀도는 나노초이고 `DATETIME(6)`은 마이크로초다. `DateTimeProvider`를 등록해 `Instant`를 마이크로초로 잘라 사용한다.
- JPQL 벌크 UPDATE와 Native SQL에는 Auditing이 적용되지 않아 `updated_at`이 갱신되지 않는다. 회원 변경은 변경 감지를 사용하고, 벌크가 필요하면 `updated_at`을 명시한다.

## 7. 정합성과 트랜잭션

가입 흐름:

1. 입력 검증과 정규화
2. 중복 사전 확인(안내용)
3. 트랜잭션 밖에서 비밀번호 해싱
4. 하나의 트랜잭션에서 `member`, `local_credential` 저장
5. 트랜잭션 밖에서 예외 변환

자격 증명 저장이 실패하면 회원도 롤백된다 [실측].

| 상황 | Hibernate 예외 [실측] | Spring 예외 | 응답 |
|---|---|---|---|
| 이메일·닉네임 중복 | `ConstraintViolationException`, kind=UNIQUE | `DataIntegrityViolationException` | 409 |
| CHECK 위반 | 같은 예외, kind=CHECK | `DataIntegrityViolationException` | 500 |
| 교착(1213) | `LockAcquisitionException` | `CannotAcquireLockException` | 1회 재시도, 다시 실패하면 503 |
| 값 길이 초과 | `DataException` | `DataIntegrityViolationException` | 500 |

- 표의 Spring 예외는 Task 2-7의 테스트에서 실제 변환을 확인했다. 닉네임 변경의 중복은 커밋할 때 같은 예외로 발생한다(Task 2-9).
- UNIQUE와 CHECK가 같은 Spring 예외가 되므로 원인 예외의 `kind`와 제약 이름으로 구분한다.
- UNIQUE의 제약 이름에는 `member.uk_member_email`처럼 테이블 접두사가 붙고 CHECK에는 붙지 않는다 [실측].
- 같은 이메일로 3건이 동시에 가입하고 첫 요청이 롤백되면 교착이 발생할 수 있다 [실측].
- 재시도는 기존 트랜잭션이 끝난 뒤 새 트랜잭션에서 수행한다. `TransactionTemplate` 바깥에서 재시도하며 엔티티는 매번 새로 만든다.
- 바깥 트랜잭션이 있으면 새 트랜잭션이 되지 않으므로 재시도 테스트에 `@Transactional`을 붙이지 않는다.
- 격리 수준은 기본값 REPEATABLE READ를 유지한다. `@Version`은 사용하지 않는다.

## 8. JPA 매핑 방향

| 항목 | 방향 |
|---|---|
| Member ID | `Long`, `IDENTITY` |
| LocalCredential | `@MapsId`, `@OneToOne(fetch = LAZY, optional = false)`, `@JoinColumn(name = "member_id")` |
| 방향 | LocalCredential → Member 단방향 |
| cascade | 사용하지 않음. 서비스에서 두 엔티티를 명시적으로 저장 |
| 생성 | `protected` 기본 생성자와 정적 팩토리. 공개 setter와 `@Data` 미사용 |
| 동등성 | 초기에는 `equals/hashCode`를 재정의하지 않음 |

- `memberId`를 직접 채우지 않는다. `save()`가 `merge`로 동작할 수 있다(실행 미확인).
- 로그인 조회는 `join fetch`로 한 번에 읽는다 [실측].
- `validate`는 UNIQUE, CHECK, Collation을 검사하지 않으므로 DB 테스트가 필요하다.

## 9. Flyway DDL 설계

MySQL의 DDL은 문장마다 자동 커밋된다. 실패 지점이 분명하도록 V1과 V2를 테이블별로 나눈다. 이 방식을 프로젝트 전체에 강제하지 않는다.

`V1__create_member.sql`

```sql
CREATE TABLE member (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  email          VARCHAR(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin   NOT NULL,
  email_verified BOOLEAN      NOT NULL DEFAULT FALSE,
  nickname       VARCHAR(20)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
  created_at     DATETIME(6)  NOT NULL,
  updated_at     DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_member_email    UNIQUE (email),
  CONSTRAINT uk_member_nickname UNIQUE (nickname),
  CONSTRAINT ck_member_email_normalized
    CHECK (email = LOWER(TRIM(email)) AND LENGTH(email) = CHAR_LENGTH(email))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

`V2__create_local_credential.sql`

```sql
CREATE TABLE local_credential (
  member_id     BIGINT       NOT NULL,
  password_hash VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
  created_at    DATETIME(6)  NOT NULL,
  updated_at    DATETIME(6)  NOT NULL,
  PRIMARY KEY (member_id),
  CONSTRAINT fk_local_credential_member
    FOREIGN KEY (member_id) REFERENCES member (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

`LENGTH = CHAR_LENGTH`는 바이트 수와 문자 수가 같다는 뜻이며 utf8mb4에서는 ASCII만 있을 때 성립한다.

## 10. 대안과 트레이드오프

| 결정 | 선택 | 대안 | 대안을 택하지 않은 이유 |
|---|---|---|---|
| 자격 증명 | 별도 테이블 | `member.password_hash` NULL 허용 | 인증 수단이 회원에 섞임 |
| 1:1 | 공유 PK | 별도 ID + UNIQUE FK | 컬럼과 인덱스 증가 |
| 이메일 | `0900_bin` + CHECK | `ascii_bin`, `ai_ci` | 조회 오류, 악센트 무시 |
| 닉네임 | `as_ci` | 정규화 컬럼 | 두 값의 동기화 필요 |
| 시각 | JPA Auditing | DB `CURRENT_TIMESTAMP` | 시간대 설정과 충돌 |
| 삭제 | RESTRICT | CASCADE | 탈퇴 정책 확정 전 데이터 유실 위험 |

## 11. SocialAccount (물리 설계는 Task 3에서 확정)

| 컬럼 | 방향 |
|---|---|
| `id`, `member_id` | BIGINT |
| `provider` | VARCHAR(20), `utf8mb4_0900_bin` |
| `provider_id` | VARCHAR(255), `utf8mb4_0900_bin` |
| `created_at` | DATETIME(6) |

- `utf8mb4_0900_bin`은 채택 방향이며 Task 3에서 확정한다.
- `UNIQUE(provider, provider_id)`와 `UNIQUE(member_id, provider)`를 채택한다([회원 정책](../../policies/member-policy.md) 2장·15장).
- 기존 두 테이블을 변경하지 않고 추가할 수 있다 [실측].

## 12. 구현 단계에서 검증할 사항

| 항목 | 결과 |
|---|---|
| 프로젝트 DB에 적용된 제약조건과 Collation | Task 2-3에서 완료 |
| 실제 프로젝트 환경의 `Instant` UTC 저장·조회. JVM과 DB를 모두 `Asia/Seoul`로 두고 문자열로 변환한 DB 값과 비교 | Task 2-4에서 완료 |
| Hibernate 예외의 Spring 예외 변환 경로 | Task 2-7에서 완료 |
| 3건 이상 동시 가입과 교착 재시도 | Task 2-7에서 완료 |
