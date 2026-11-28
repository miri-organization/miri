# 모집 DB 상세 설계

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (사용자 승인 2026.11.27). Task 4-2에서 V4로 구현 |
| 대상 | `recruitment` |
| 관련 문서 | [모집 정책](../../policies/recruitment-policy.md), [카페·메뉴 DB 설계](cafe-menu-schema.md), [DB 논리 설계](logical-model.md), [ERD](erd.md), [회원 DB 설계](member-schema.md) |

2026.11.27 팀 회의에 따라 `cafe_name`을 `cafe_id`(FK)로 바꿨다. `cafe` 테이블이 먼저 필요하므로 마이그레이션은 카페·메뉴의 V3 다음인 V4다.

V4는 [V4__create_recruitment.sql](../../../backend/src/main/resources/db/migration/V4__create_recruitment.sql)로 구현했다. **[실측]** 은 Task 4-2의 Testcontainers 테스트(MySQL 8.4)로 확인한 내용이다(11장). 회원 설계의 **[실측]** 결과는 같은 환경(MySQL 8.4, Hibernate 7.4)이므로 그대로 적용한다.

## 1. 책임과 범위

`recruitment`는 모집 정보, 상태, 정원, 상태별 시각을 가진다 **(기존, 논리 설계 1장)**.

| 구분 | 컬럼 |
|---|---|
| V4에서 생성 | 모집 정보, 정원, 상태, 마감·취소 기록 (2장) |
| 이후 Task에서 추가 | 구매(`purchase_started_at`, `confirmed_at`, `completed_at`)는 V6([구매 DB 설계](purchase-schema.md)), 공지(`notice_body`, `notice_updated_at`)는 V7(12장) |
| 2차 마일스톤 | 영수증·AI 관련(`confirm_path`, `analysis_usage`). 1차 MVP는 수동 확인만 있다 |

**확정 (S1, 모집 정책 R10):** 이번 Task에 필요한 컬럼만 만든다. 공지와 구매 컬럼의 타입과 값(Q7, Q8)이 아직 정해지지 않았기 때문이다. 논리 모델의 컬럼 구성은 바꾸지 않고 해당 Task에서 `ALTER TABLE ... ADD COLUMN`으로 추가한다. 대안은 논리 모델의 컬럼을 지금 모두 만드는 것이다. 마이그레이션이 하나로 끝나지만 미정인 타입을 지금 정해야 한다.

## 2. 컬럼 명세

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | 회원과 같은 방식 |
| `host_id` | BIGINT | X | 없음 | 작성자. `member.id` FK |
| `title` | VARCHAR(40) | X | 없음 | 정책 R1 |
| `cafe_id` | BIGINT | X | 없음 | 방문 카페 지점. `cafe.id` FK. 카페명은 스냅샷하지 않는다([카페·메뉴 DB 설계](cafe-menu-schema.md) 5.1) |
| `pickup_place` | VARCHAR(60) | X | 없음 | 정책 R1 |
| `deadline_at` | DATETIME(6) | X | 없음 | 담당자가 정한 마감 시각. 수동 마감해도 바꾸지 않는다 |
| `expected_return_at` | DATETIME(6) | X | 없음 | 예상 복귀 시각 |
| `max_quantity` | INT | X | 없음 | 최대 주문 가능 수량. 전체 메뉴 주문 수량 합계 기준(R3) |
| `ordered_quantity` | INT | X | 0 | 전체 메뉴 주문 수량의 합. 옵션 수량 제외(R3). 통제된 중복 **(기존)** |
| `status` | VARCHAR(20) | X | 없음 | 저장 상태. 가장 긴 값 `PURCHASE_CONFIRMED`가 18자 |
| `cancel_reason` | VARCHAR(200) | O | NULL | 정책 R7 |
| `closed_at` | DATETIME(6) | O | NULL | 실제 마감 시각. 시간 마감이면 `deadline_at` |
| `cancelled_at` | DATETIME(6) | O | NULL | 취소 시각 |
| `created_at`, `updated_at` | DATETIME(6) | X | 없음 | `BaseTimeEntity` **(기존)** |

- `ordered_quantity`의 DB 기본값 0은 직접 SQL로 입력할 때를 위한 것이다. 엔티티도 생성 시 0을 넣는다.
- `status`에 DB 기본값을 두지 않는다. 엔티티의 정적 팩토리가 항상 `OPEN`을 넣는다.
- `VARCHAR(n)`의 n은 문자 수다 [실측, 회원]. 서버는 코드 포인트 수로 검사하므로 길이 초과 오류(500)가 발생하지 않는다.

## 3. PK, FK와 연관관계

- `id`는 `AUTO_INCREMENT`와 `GenerationType.IDENTITY`다.
- `host_id`는 `member(id)`를 참조하며 `ON DELETE RESTRICT ON UPDATE RESTRICT`다. 회원 탈퇴가 MVP에서 제외되어 회원 행이 삭제되지 않는다 **(기존, 회원 설계 3장)**.
- 관계는 `member` 1 : 0..N `recruitment`이고, Recruitment → Member 단방향 `@ManyToOne`이다. Member에 모집 목록을 두지 않는다.
- `cafe_id`는 `cafe(id)`를 참조하며 `ON DELETE RESTRICT ON UPDATE RESTRICT`다. 카페 행은 삭제하지 않고 비활성으로 바꾼다. Recruitment → Cafe 단방향 `@ManyToOne(fetch = LAZY)`이다.

**후속 테이블 (기존, 논리 설계 2장)**

| 테이블 | 관계 | FK |
|---|---|---|
| `participation` | `recruitment` 1 : 0..N | `recruitment_id`, `ON DELETE RESTRICT`, UNIQUE(`recruitment_id`, `member_id`) |
| `order_item` | `participation` 1 : 1..N | `participation_id` |

- `order_item`은 `recruitment`를 직접 참조하지 않는다. 정원 합계는 `recruitment.ordered_quantity`에 모은다.
- 담당자 본인의 주문도 `participation` 행이다. 담당자 여부는 `host_id`와 비교한다.
- 참여 행을 INSERT하면 FK 때문에 모집글 행에 공유 잠금이 걸린다. 그래서 주문 트랜잭션은 모집글을 먼저 쓰기 잠금한다(7장) [실측, 논리 설계 5.3].

## 4. 제약조건과 인덱스

| 이름 | 내용 | 보장하는 것 |
|---|---|---|
| `fk_recruitment_host` | FK(`host_id`) → `member(id)` | 담당자가 실제 회원 |
| `fk_recruitment_cafe` | FK(`cafe_id`) → `cafe(id)` | 등록된 카페 지점 |
| `ck_recruitment_status` | `status IN ('OPEN','CLOSED','PURCHASING','PURCHASE_CONFIRMED','COMPLETED','CANCELLED')` | 정의된 6개 상태 |
| `ck_recruitment_max_quantity` | `max_quantity >= 1` | 정원 하한 **(기존)** |
| `ck_recruitment_ordered_quantity` | `ordered_quantity >= 0 AND ordered_quantity <= max_quantity` | 정원 초과 방지 I2 **(기존)** |
| `ck_recruitment_closed_at` | OPEN이면 `closed_at`이 NULL. CLOSED, PURCHASING, PURCHASE_CONFIRMED, COMPLETED이면 NOT NULL | 마감 기록 누락 방지 |
| `ck_recruitment_cancellation` | CANCELLED이면 `cancelled_at`, `cancel_reason`이 모두 NOT NULL, 아니면 모두 NULL | 취소 기록의 일관성 |
| `idx_recruitment_status_deadline` | (`status`, `deadline_at`) | 목록 조회 |
| `idx_recruitment_host` | (`host_id`) | FK 인덱스. 이후 내 활동의 작성 목록 |
| `idx_recruitment_cafe` | (`cafe_id`) | FK 인덱스 |

- 최대 수량 상한(30), 문자열 길이 하한, 시각 사이의 순서는 입력 규칙이므로 CHECK에 넣지 않고 서버에서 검증한다. 회원 설계에서 닉네임 형식을 CHECK에 넣지 않은 것과 같은 기준이다 **(기존, 논리 설계 4장)**.
- CANCELLED의 `closed_at`은 제약하지 않는다. OPEN에서 취소하면 NULL, CLOSED에서 취소하면 값이 있다.
- 상태 CHECK의 목록은 Java enum과 함께 바꿔야 한다. enum에 값을 추가하면서 마이그레이션을 빠뜨리면 INSERT가 CHECK에서 실패한다.
- InnoDB의 보조 인덱스에는 PK가 포함되므로 (`status`, `deadline_at`)으로 `ORDER BY deadline_at, id`를 처리할 수 있다. `EXPLAIN`은 확인하지 않았다. `open` 목록은 카페 판매 여부(R12)를 위해 `cafe`와 조인하므로 실행 계획은 데이터 규모가 커질 때 확인한다. **(미확인)**
- `ongoing` 목록은 `status IN (...) OR (status = 'OPEN' AND deadline_at <= ?)`라 정렬에 filesort가 생길 수 있다. MVP의 데이터 규모에서 허용한다.

## 5. Character Set과 Collation

| 대상 | Collation | 근거 |
|---|---|---|
| 테이블 기본 | `utf8mb4_0900_ai_ci` | 회원과 같다 |
| `title`, `pickup_place`, `cancel_reason` | 테이블 기본 | 표시용이며 비교·UNIQUE가 없다 |
| `status` | `utf8mb4_0900_bin` | 정확한 값 비교. `ascii_bin`은 비ASCII 입력 조회에서 오류가 난다 [실측, 회원] |

## 6. 시각

- 모든 시각은 UTC `DATETIME(6)`, Java `Instant`다 **(기존, 회원 설계 6장)**.
- `deadline_at`, `expected_return_at`은 요청 값을 초 단위로 절삭해 저장한다. 화면은 분 단위이고, 소수 초가 DB에서 반올림되어 메모리 값과 달라지는 것을 막는다. **(신규)**
- `closed_at`, `cancelled_at`은 잠금 후 읽은 `Clock` 값을 마이크로초로 절삭한다. Auditing의 `DateTimeProvider`와 같은 정밀도다.
- `Clock`은 `JpaConfig`에 등록된 `Clock.systemUTC()` Bean을 주입받는다. 테스트는 `MutableClock`을 사용한다.
- DB의 `NOW()`를 사용하지 않는다. 로컬 MySQL은 `Asia/Seoul`로 동작한다 [실측, 회원].

**상태별 시각**

| 상태 | `closed_at` | `cancelled_at` |
|---|---|---|
| OPEN | NULL | NULL |
| CLOSED(수동) | 수동 마감 시각 | NULL |
| OPEN이지만 논리상 CLOSED | NULL (응답은 `deadline_at`) | NULL |
| CANCELLED(OPEN에서) | NULL | 취소 시각 |
| CANCELLED(시간 마감 후) | `deadline_at` | 취소 시각 |
| CANCELLED(수동 마감 후) | 수동 마감 시각 | 취소 시각 |

구매 이후 상태의 시각 컬럼은 구매 Task에서 추가한다.

## 7. 수량 정합성과 트랜잭션

- 쓰기는 **트랜잭션의 첫 DB 작업으로 `SELECT ... FOR UPDATE`** 를 실행한다 **(기존, 논리 설계 5.3)**.
- 잠금 조회에서 `member`와 `cafe`를 `JOIN FETCH`하지 않는다. MySQL의 `FOR UPDATE`는 조인된 `member` 행까지 잠가 닉네임 변경과 경합한다. 담당자 닉네임과 카페는 잠금 뒤 별도로 읽는다. 잠금 SQL이 `select ... from recruitment ... for update`이며 조인이 없고 트랜잭션의 첫 SQL임을 확인했다 **[실측]**.
- `ordered_quantity`는 잠근 행의 값으로 검사하고 같은 트랜잭션에서 갱신한다. CHECK는 서비스 검사가 누락되었을 때의 최종 방어선이며, CHECK 위반은 500이다.
- `max_quantity` 축소도 같은 행 잠금 안에서 검사한다. 축소와 주문이 동시에 와도 CHECK와 잠금으로 초과하지 않는다 [실측, 논리 설계 5.3].
- 격리 수준 REPEATABLE READ, `@Version` 미사용 **(기존)**.
- 잠금 대기 초과(`innodb_lock_wait_timeout`, 기본 50초)와 교착은 재시도하지 않고 503으로 변환한다. 대기 시간은 기본값을 유지한다. MySQL에는 `FOR UPDATE WAIT n` 구문이 없어 잠금 시간 힌트는 쓰지 않는다. 잠금 대기 초과는 `CannotAcquireLockException`으로 변환되고 API는 503이다 **[실측, 대기 시간을 1초로 줄인 테스트 전용 연결]**.

## 8. JPA 매핑 방향

| 항목 | 방향 |
|---|---|
| 상속 | `BaseTimeEntity` |
| 담당자 | `@ManyToOne(fetch = LAZY, optional = false)`, `@JoinColumn(name = "host_id")` |
| 카페 | `@ManyToOne(fetch = LAZY, optional = false)`, `@JoinColumn(name = "cafe_id")` |
| 상태 | `@Enumerated(EnumType.STRING)`와 `@JdbcTypeCode(SqlTypes.VARCHAR)`. Hibernate는 MySQL에서 문자열 enum을 `ENUM` 타입으로 매핑하므로 V4의 VARCHAR에 맞춘다 |
| 시각 | `Instant` |
| 생성 | `protected` 기본 생성자와 정적 팩토리 `Recruitment.create(host, cafe, content)`. 입력값은 `RecruitmentPolicy`로 정규화한 `RecruitmentContent`. 공개 setter 미사용 |
| 상태 변경 | `close(now)`, `cancel(reason, now)`는 논리 상태를 검사한다. `update(cafe, content)`는 서비스가 `requireOpen(now)`와 수정 제한을 먼저 검사한다 |
| 논리 상태 | `statusAt(Instant now)` 한 곳에서만 계산. 응답의 마감 시각은 `closedAtView(now)` |
| 수량 | 참여 Task에서 `changeOrderedQuantity(...)`를 추가. 정원 초과면 예외 |

**Repository**

| 메서드 | 용도 |
|---|---|
| `findByIdForUpdate(id)` | `@Lock(PESSIMISTIC_WRITE)`. 조인 없음 |
| `findDetail(id)` | 상세. 담당자와 카페 `JOIN FETCH`, 쿼리 1개 **[실측]** |
| `findOpen`, `findOngoing` | `scope`별 JPQL. 담당자와 카페 `JOIN FETCH`. 반환형 `Slice`로 `size + 1`건을 읽고 COUNT 쿼리 없음. 쿼리 1개 **[실측]** |

- `ManyToOne`의 `JOIN FETCH`와 페이지 제한은 SQL `LIMIT`으로 처리된다. 컬렉션 조인이 아니므로 메모리 페이징이 생기지 않는다. 페이지 경계와 다음 페이지 여부를 API 테스트로 확인했다.

## 9. Flyway DDL 설계

`V4__create_recruitment.sql`

```sql
CREATE TABLE recruitment (
  id                 BIGINT       NOT NULL AUTO_INCREMENT,
  host_id            BIGINT       NOT NULL,
  cafe_id            BIGINT       NOT NULL,
  title              VARCHAR(40)  NOT NULL,
  pickup_place       VARCHAR(60)  NOT NULL,
  deadline_at        DATETIME(6)  NOT NULL,
  expected_return_at DATETIME(6)  NOT NULL,
  max_quantity       INT          NOT NULL,
  ordered_quantity   INT          NOT NULL DEFAULT 0,
  status             VARCHAR(20)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
  cancel_reason      VARCHAR(200) NULL,
  closed_at          DATETIME(6)  NULL,
  cancelled_at       DATETIME(6)  NULL,
  created_at         DATETIME(6)  NOT NULL,
  updated_at         DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_recruitment_status_deadline (status, deadline_at),
  KEY idx_recruitment_host (host_id),
  KEY idx_recruitment_cafe (cafe_id),
  CONSTRAINT fk_recruitment_host
    FOREIGN KEY (host_id) REFERENCES member (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_recruitment_cafe
    FOREIGN KEY (cafe_id) REFERENCES cafe (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_recruitment_status
    CHECK (status IN ('OPEN', 'CLOSED', 'PURCHASING', 'PURCHASE_CONFIRMED', 'COMPLETED', 'CANCELLED')),
  CONSTRAINT ck_recruitment_max_quantity
    CHECK (max_quantity >= 1),
  CONSTRAINT ck_recruitment_ordered_quantity
    CHECK (ordered_quantity >= 0 AND ordered_quantity <= max_quantity),
  CONSTRAINT ck_recruitment_closed_at
    CHECK ((status = 'OPEN' AND closed_at IS NULL)
        OR (status IN ('CLOSED', 'PURCHASING', 'PURCHASE_CONFIRMED', 'COMPLETED') AND closed_at IS NOT NULL)
        OR status = 'CANCELLED'),
  CONSTRAINT ck_recruitment_cancellation
    CHECK ((status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancel_reason IS NOT NULL)
        OR (status <> 'CANCELLED' AND cancelled_at IS NULL AND cancel_reason IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

- V1~V3은 변경하지 않는다. V3은 [카페·메뉴](cafe-menu-schema.md) 9장이다.
- CHECK 5개의 위반·통과 경계, 소문자 상태값 거부, FK와 RESTRICT, 인덱스 4개(PRIMARY 포함)를 확인했다 **[실측]**.
- 정의되지 않은 상태값은 `ck_recruitment_status`와 `ck_recruitment_closed_at`을 함께 위반한다. 마감 기록 CHECK가 상태값을 나열하기 때문이며, MySQL은 둘 중 하나만 보고한다 **[실측]**.

## 10. 대안과 트레이드오프

| 결정 | 선택 | 대안 | 대안을 택하지 않은 이유 |
|---|---|---|---|
| 컬럼 범위 | 이번 Task 컬럼만 (S1) | 논리 모델 전체 | 미정인 공지·구매 컬럼 타입을 지금 정해야 함 |
| 상태 저장 | VARCHAR + CHECK | MySQL `ENUM`, 별도 테이블 | `ENUM`은 값 추가 시 테이블 변경 방식이 다르고 JPA와의 매핑이 덜 명확함 |
| 상태별 시각 | 시각 컬럼 | 상태 이력 테이블 | 이력 조회 요구가 없음 **(기존)** |
| 시간 마감 | 논리 상태 | 스케줄러 | **(기존)** |
| 마감 기록 CHECK | 사용 | 서비스만 검사 | 상태와 시각이 어긋나는 버그를 DB에서 차단. CHECK 수가 늘어남 |
| 수량 | 저장 + CHECK + 행 잠금 | 매번 SUM | **(기존)** |

## 11. Task 4-2 확인 결과 [실측]

| 항목 | 결과 | 테스트 |
|---|---|---|
| V4 적용과 `ddl-auto: validate` 통과 | Flyway 이력 1~4 성공, 컨텍스트 기동 | `RecruitmentSchemaTests` |
| CHECK 5개 | 위반 행 거부, 일관된 행 허용 | `RecruitmentSchemaTests` |
| FK와 인덱스 | 없는 회원·카페 거부, 참조 중인 회원·카페 삭제 거부, 설계한 인덱스 4개 | `RecruitmentSchemaTests` |
| 잠금 조회 SQL | 트랜잭션의 첫 SQL이며 조인 없음 | `RecruitmentApiTests` |
| 조회 쿼리 수 | 목록(`open`, `ongoing`) 1개, 상세 1개 | `RecruitmentApiTests` |
| UTC 저장과 초 절삭 | `+09:00` 입력이 UTC로 저장, 마감·복귀 시각은 초 단위 | `RecruitmentApiTests`, `RecruitmentPolicyTests` |
| 수정 ↔ 마감, 취소 ↔ 마감 | 동시 출발한 두 요청이 직렬화되고 어느 순서든 최종 상태가 정책과 일치 | `RecruitmentConcurrencyTests` |
| 잠금 대기 중 마감 시각 경과 | 잠금 뒤의 시각으로 판정해 409, 상태 저장 없음. 시각을 잠금 전에 읽도록 바꾸면 이 테스트가 실패함을 확인 | `RecruitmentConcurrencyTests` |
| 잠금 대기 초과 | `CannotAcquireLockException` → 503 `SERVICE_UNAVAILABLE` | `RecruitmentLockTimeoutTests` |
| `open` 목록의 실행 계획 | 확인하지 않음 | – |

## 12. V7 공지 컬럼과 내 활동 쿼리 (Task 7-2)

[V7__add_recruitment_notice.sql](../../../backend/src/main/resources/db/migration/V7__add_recruitment_notice.sql)에서 공지 컬럼을 `ALTER TABLE`로 추가한다. 정책은 [공지·내 활동 정책](../../policies/activity-policy.md)이다.

| 컬럼 | 타입 | NULL | 근거 |
|---|---|---|---|
| `notice_body` | VARCHAR(500) | O | 현재 공지 하나(NTC-05). 1~500자(H3) |
| `notice_updated_at` | DATETIME(6) | O | 마지막 등록·수정 시각(NTC-06). 잠금 뒤의 현재 시각을 마이크로초로 자른 값 |

| 제약 | 내용 |
|---|---|
| `ck_recruitment_notice` | 공지 본문과 수정 시각이 함께 있거나 함께 없다 |

- 기존 행은 둘 다 NULL이므로 그대로 적용된다. 복귀 시각 변경은 기존 `expected_return_at`을 갱신한다.
- 일찍 마감한 모집 때문에 "복귀 > 마감" CHECK는 계속 두지 않는다(논리 설계 4장, Q3). 복귀 시각 범위는 서버가 검증한다.
- 새 인덱스는 만들지 않는다. 내 활동은 `idx_recruitment_host`와 `idx_participation_member`를 쓴다. 실행 계획은 아래 확인 결과에 둔다.

### 12.1 Task 7-2 확인 결과 [실측]

**실행 계획.** 담당자 20명 × 모집 30개(600개), 회원 40명 × 참여 10개(400개)를 커밋하고 `ANALYZE TABLE`로 통계를 갱신한 뒤 JPQL과 같은 모양의 SQL을 `EXPLAIN`했다(`ActivityQueryPlanTests`). 롤백되는 테스트 안에서는 통계가 빈 테이블 기준이라 카페·회원 인덱스를 거치는 다른 계획이 나왔다.

| 쿼리 | 모집(`r`) | 참여(`p`) | 비고 |
|---|---|---|---|
| 작성한 모집 목록 | `ref` `idx_recruitment_host`, 30행 | – | 담당자 행 안에서 정렬(filesort). 회원은 `const`, 카페는 PK |
| 작성한 모집 개수 | `ref` `idx_recruitment_host`, 30행 | – | 상태별 그룹은 임시 테이블 |
| 참여한 모집 목록 | `eq_ref` `PRIMARY` | `ref` `idx_participation_member`, 10행 | 내 참여 → 모집 PK → 회원 PK |
| 참여한 모집 개수 | `eq_ref` `PRIMARY` | `ref` `idx_participation_member`, 10행 | 같음 |

- 모집·참여 테이블 모두 전체 스캔(`ALL`)이 없다. 정렬은 회원 한 명의 행(수십 개) 안에서만 일어나므로 새 인덱스를 만들지 않았다.

| 항목 | 결과 | 테스트 |
|---|---|---|
| V7 적용과 스키마 검증 | Flyway 이력 1~7, `ddl-auto: validate` 통과, 인덱스 변화 없음 | `ActivitySchemaTests` |
| 공지 CHECK와 길이 | 본문·시각 중 하나만 있으면 거부, 코드 포인트 500자 허용, 501자 거부 | `ActivitySchemaTests` |
| 잠금 순서 | 공지·복귀 시각 변경의 첫 SQL이 조인 없는 `for update`, 참여·품목은 읽지 않음 | `NoticeAndReturnApiTests` |
| 내 활동 쿼리 수 | 4개(목록, 개수, 내 주문 수량, 전달할 음료 없음). 확정·완료 모집이 없으면 3개 | `MyActivityApiTests` |
| 동시 요청 | 공지 ↔ 픽업 완료, 복귀 시각 변경 ↔ 취소, 복귀 시각 변경 ↔ OPEN 전체 수정(마감 연장으로 후행 변경이 400인 경우 포함, Task 7-3)을 양쪽 잠금 순서로 재현. 잠금 대기 중 마감·변경 기한 경과는 잠금 뒤의 시각으로 판정 | `NoticeAndReturnConcurrencyTests` |
| 세션·CSRF를 거친 흐름 | 작성 → 주문 → 공지 → 마감 → 복귀 시각 변경 → 내 활동 → 취소 후 내 활동 | `ActivityFlowIntegrationTests` |
| 전체 빌드 | `./gradlew clean build` 성공, 57개 클래스 870개 테스트 통과. 테스트 컨텍스트 캐시 상한 8로 MySQL 컨테이너 최대 8개, 메모리 최대 약 3.6GiB | 전체 |
