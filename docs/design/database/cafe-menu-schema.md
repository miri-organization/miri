# 카페·메뉴 DB 상세 설계 (Task 3-1)

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (사용자 승인 2026.11.27). 카페·메뉴 5개 테이블은 Task 3-2에서 구현. 5장의 모집·주문 변경은 해당 Task에서 상세 설계 |
| 대상 | `cafe`, `menu_category`, `menu`, `menu_option_group`, `menu_option`, 그리고 `recruitment`, `order_item`, `order_item_option`의 변경 |
| 관련 문서 | [카페·메뉴 정책](../../policies/cafe-menu-policy.md), [모집 DB 설계](recruitment-schema.md), [DB 논리 설계](logical-model.md), [ERD](erd.md), [회원 DB 설계](member-schema.md) |

V3 마이그레이션은 [V3__create_cafe_menu.sql](../../../backend/src/main/resources/db/migration/V3__create_cafe_menu.sql)로 구현했다. **[실측]** 은 Task 3-2의 Testcontainers 테스트(MySQL 8.4)로 확인한 내용이다(11장). 회원 설계의 **[실측]** 결과는 같은 환경(MySQL 8.4, Hibernate 7.4)이므로 그대로 적용한다. 결정 번호(M1~M14)는 [정책](../../policies/cafe-menu-policy.md) 13장이다.

## 1. 원칙

- 카페별 테이블을 만들지 않는다. 공통 테이블 5개와 FK로 표현한다 **(회의 확정)**.
- 메뉴 데이터는 애플리케이션이 **읽기만** 한다. 등록과 수정은 운영자가 SQL을 직접 실행한다(8장). Flyway는 스키마만 관리한다 **(회의 확정, 관리자 API 제외, M10)**.
- 그래서 메뉴 테이블에는 `created_at`, `updated_at`을 두지 않는다. 애플리케이션이 쓰지 않으므로 JPA Auditing이 값을 채울 일이 없고, 변경 이력은 데이터 SQL 파일이 남긴다. **(확정 M14)**
  - 함께 고려한 문제: SQL로 넣을 때 `CURRENT_TIMESTAMP`를 쓰면 세션 시간대(로컬 MySQL은 `Asia/Seoul`)로 저장되어 UTC 원칙과 어긋난다 [실측, 회원].
- 행을 삭제하지 않고 `is_active`로 판매 중단을 표현한다. 모집과 주문이 FK로 참조한다.
- 브랜드를 분리하지 않고(M1), 옵션 그룹은 메뉴별로 소유한다(M2).

## 2. ERD

```mermaid
erDiagram
    CAFE ||--o{ MENU_CATEGORY : "카테고리"
    MENU_CATEGORY ||--o{ MENU : "메뉴"
    MENU ||--o{ MENU_OPTION_GROUP : "옵션 그룹"
    MENU_OPTION_GROUP ||--|{ MENU_OPTION : "옵션"
    CAFE ||--o{ RECRUITMENT : "방문 지점"
    MEMBER ||--o{ RECRUITMENT : "작성 (HOST)"
    RECRUITMENT ||--o{ PARTICIPATION : "참여"
    PARTICIPATION ||--|{ ORDER_ITEM : "주문 품목"
    MENU ||--o{ ORDER_ITEM : "주문된 메뉴"
    ORDER_ITEM ||--o{ ORDER_ITEM_OPTION : "선택 옵션"
    MENU_OPTION ||--o{ ORDER_ITEM_OPTION : "선택된 옵션"

    CAFE {
        bigint id PK
        string name UK "브랜드+지점 표시명"
        string address "NULL 허용"
        int display_order
        boolean is_active
    }
    MENU_CATEGORY {
        bigint id PK
        bigint cafe_id FK "UK(cafe, name)"
        string name
        int display_order
        boolean is_active
    }
    MENU {
        bigint id PK
        bigint category_id FK "UK(category, name)"
        string name
        int base_price "가장 저렴한 조합"
        int display_order
        boolean is_active
    }
    MENU_OPTION_GROUP {
        bigint id PK
        bigint menu_id FK "UK(menu, name)"
        string name
        int min_select "1 이상이면 필수"
        int max_select "1이면 단일 선택"
        int display_order
    }
    MENU_OPTION {
        bigint id PK
        bigint group_id FK "UK(group, name)"
        string name
        int extra_price
        boolean is_default
        int display_order
        boolean is_active
    }
    RECRUITMENT {
        bigint id PK
        bigint host_id FK
        bigint cafe_id FK "cafe_name 대신"
        string title
        string pickup_place
    }
    ORDER_ITEM {
        bigint id PK
        bigint participation_id FK
        bigint menu_id FK
        string menu_name "스냅샷"
        int unit_price "스냅샷, 한 잔 가격"
        int quantity
        int actual_quantity "NULL = 미확인"
        string shortage_reason "NULL 허용"
    }
    ORDER_ITEM_OPTION {
        bigint id PK
        bigint order_item_id FK "UK(order_item, option)"
        bigint menu_option_id FK
        string group_name "스냅샷"
        string option_name "스냅샷"
        int extra_price "스냅샷"
    }
```

`RECRUITMENT`와 `ORDER_ITEM`은 바뀌는 컬럼만 적었다. 나머지는 [ERD](erd.md)와 같다.

| 관계 | 카디널리티 |
|---|---|
| cafe – menu_category | 1 : 0..N |
| menu_category – menu | 1 : 0..N |
| menu – menu_option_group | 1 : 0..N. 옵션이 없는 메뉴도 있다 |
| menu_option_group – menu_option | 1 : 1..N. 빈 그룹은 데이터 점검에서 막는다 |
| cafe – recruitment | 1 : 0..N |
| menu – order_item | 1 : 0..N |
| order_item – order_item_option | 1 : 0..N |
| menu_option – order_item_option | 1 : 0..N |

- `menu`에 `cafe_id`를 두지 않는다. 지점은 카테고리를 통해 정해진다. 중복 컬럼을 두면 카테고리와 지점이 어긋나지 않게 복합 FK가 필요하다. 메뉴의 지점이 필요한 곳은 주문 검증뿐이며 조인 한 번으로 충분하다.

## 3. 컬럼 명세

### 3.1 `cafe`

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | |
| `name` | VARCHAR(60) | X | 없음 | 표시명. 지점 구분을 위해 UNIQUE |
| `address` | VARCHAR(200) | O | NULL | 화면 표시용. 지도 연동 전에는 문자열 |
| `display_order` | INT | X | 0 | 목록 순서 |
| `is_active` | BOOLEAN | X | TRUE | 판매 중단(지점 제외) |

### 3.2 `menu_category`

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | |
| `cafe_id` | BIGINT | X | 없음 | `cafe.id` FK |
| `name` | VARCHAR(40) | X | 없음 | 커피, 디카페인, 음료 등 |
| `display_order` | INT | X | 0 | |
| `is_active` | BOOLEAN | X | TRUE | |

### 3.3 `menu`

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | |
| `category_id` | BIGINT | X | 없음 | `menu_category.id` FK |
| `name` | VARCHAR(60) | X | 없음 | 긴 시즌 메뉴명을 고려 |
| `base_price` | INT | X | 없음 | 원화. 가장 저렴한 조합의 가격 |
| `display_order` | INT | X | 0 | |
| `is_active` | BOOLEAN | X | TRUE | |

### 3.4 `menu_option_group`

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | |
| `menu_id` | BIGINT | X | 없음 | `menu.id` FK |
| `name` | VARCHAR(40) | X | 없음 | 온도, 사이즈, 샷 추가 등 |
| `min_select` | INT | X | 없음 | 1 이상이면 필수 |
| `max_select` | INT | X | 없음 | 1이면 단일 선택 |
| `display_order` | INT | X | 0 | |

- 그룹에는 `is_active`를 두지 않는다. 그룹을 없애려면 옵션을 모두 비활성으로 바꾸고 `min_select`를 0으로 바꾼다. 컬럼 하나를 줄이고 "활성 그룹에 활성 옵션이 없음" 같은 상태 조합을 줄인다. **(신규)**

### 3.5 `menu_option`

| 컬럼 | 타입 | NULL | 기본값 | 근거 |
|---|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | 자동 | |
| `group_id` | BIGINT | X | 없음 | `menu_option_group.id` FK |
| `name` | VARCHAR(40) | X | 없음 | HOT, Grande, 1샷 등 |
| `extra_price` | INT | X | 0 | 원화. 0 이상 |
| `is_default` | BOOLEAN | X | FALSE | 화면 초기 선택 |
| `display_order` | INT | X | 0 | |
| `is_active` | BOOLEAN | X | TRUE | |

- `BOOLEAN`은 MySQL에서 `TINYINT(1)`이며 Hibernate `boolean`과 `ddl-auto: validate`를 통과한다 [실측, 회원 `email_verified`].

## 4. 제약조건과 인덱스

| 이름 | 내용 | 보장하는 것 |
|---|---|---|
| `uk_cafe_name` | UNIQUE(`name`) | 지점 표시명 중복 방지 |
| `fk_menu_category_cafe` | FK(`cafe_id`) → `cafe(id)` | |
| `uk_menu_category_cafe_name` | UNIQUE(`cafe_id`, `name`) | 지점 안 카테고리명 중복 방지. FK 인덱스를 겸한다 |
| `fk_menu_menu_category` | FK(`category_id`) → `menu_category(id)` | |
| `uk_menu_category_id_name` | UNIQUE(`category_id`, `name`) | 카테고리 안 메뉴명 중복 방지. FK 인덱스를 겸한다 |
| `ck_menu_base_price` | `base_price >= 0` | |
| `fk_menu_option_group_menu` | FK(`menu_id`) → `menu(id)` | |
| `uk_menu_option_group_menu_name` | UNIQUE(`menu_id`, `name`) | FK 인덱스를 겸한다 |
| `ck_menu_option_group_select` | `min_select >= 0 AND max_select >= 1 AND min_select <= max_select` | 선택 개수 규칙의 모순 방지 |
| `fk_menu_option_menu_option_group` | FK(`group_id`) → `menu_option_group(id)` | |
| `uk_menu_option_group_id_name` | UNIQUE(`group_id`, `name`) | FK 인덱스를 겸한다 |
| `ck_menu_option_extra_price` | `extra_price >= 0` | |

- FK는 모두 `ON DELETE RESTRICT ON UPDATE RESTRICT`다. 행을 삭제하지 않는다는 원칙을 DB가 강제한다.
- UNIQUE의 첫 컬럼이 FK 컬럼이므로 MySQL이 FK용 인덱스를 따로 만들지 않는다 **[실측]**. 각 테이블의 인덱스는 PRIMARY와 UNIQUE 하나뿐이다.
- 지점 메뉴 조회는 `menu_category`를 `cafe_id`로 찾고 `menu`를 `category_id`로 찾으므로 위 UNIQUE 인덱스로 충분하다. 정렬 컬럼(`display_order`) 인덱스는 두지 않는다. 지점당 메뉴 수가 작다.

**DB 제약으로 걸지 않는 것 (데이터 점검 스크립트와 서비스가 담당)**

| 규칙 | 이유 |
|---|---|
| `max_select`가 그룹의 옵션 수 이하 | 다른 행의 개수와 비교하는 조건은 CHECK로 표현할 수 없다 |
| 필수 그룹에 활성 옵션이 1개 이상 | 위와 같다 |
| 그룹의 `is_default` 개수가 `max_select` 이하 | 위와 같다 |
| 기본 가격이 가장 저렴한 조합 | 등록 기준이다. 어겨도 계산은 정상이다 |

8.4장의 점검 SQL을 데이터를 등록하거나 바꿀 때마다 실행한다.

## 5. 모집·주문 테이블 변경

### 5.1 `recruitment` (모집 구현 Task)

| 변경 | 내용 |
|---|---|
| 삭제 | `cafe_name VARCHAR(40)` |
| 추가 | `cafe_id BIGINT NOT NULL`, `fk_recruitment_cafe` FK → `cafe(id)` RESTRICT, `idx_recruitment_cafe(cafe_id)` |
| 1차 MVP에서 만들지 않음 | `confirm_path`, `analysis_usage` (영수증 제외. 2차에서 추가) |

- 모집을 저장할 때 카페 활성 여부를 검사한다. 카페 행은 잠그지 않는다. 운영자의 비활성 변경과 동시에 모집을 작성하는 경우는 무시한다.
- 판매 중단 카페의 기존 모집에서는 신규 주문과 수량 증가만 막고 조회, 취소, 철회, 수량 감소, 구매 확인, 픽업은 허용한다([정책](../../policies/cafe-menu-policy.md) 4.5). 주문 트랜잭션은 모집글 행을 잠근 뒤 카페 활성 여부를 읽는다.
- 카페명은 스냅샷하지 않는다. 지점명이 바뀌면 기존 모집에도 새 이름이 보인다. 지점명 변경은 드물고, 바뀐 이름이 오히려 정확하다. **(신규)**

### 5.2 `order_item` (참여·주문 Task)

| 컬럼 | 타입 | NULL | 변경 | 근거 |
|---|---|---|---|---|
| `menu_id` | BIGINT | X | 추가 | `menu.id` FK RESTRICT. 취합과 이후 영수증 매칭 |
| `menu_name` | VARCHAR(60) | X | 의미 변경 | 자유 입력 → 주문 시점 메뉴명 스냅샷 |
| `base_price` | INT | X | 추가 | 주문 시점 기본 가격 스냅샷(P7) |
| `unit_price` | INT | X | 추가 | 주문 시점 한 잔 가격 스냅샷. `unit_price >= base_price` CHECK |
| `option_text` | – | – | 삭제 | `order_item_option`으로 대체 |
| `quantity`, `actual_quantity`, `shortage_reason` | | | 유지 | **(기존)** |

### 5.3 `order_item_option` (신규, 참여·주문 Task)

| 컬럼 | 타입 | NULL | 근거 |
|---|---|---|---|
| `id` | BIGINT AUTO_INCREMENT | X | |
| `order_item_id` | BIGINT | X | `order_item.id` FK |
| `menu_option_id` | BIGINT | X | `menu_option.id` FK RESTRICT |
| `group_name` | VARCHAR(40) | X | 스냅샷 |
| `option_name` | VARCHAR(40) | X | 스냅샷 |
| `extra_price` | INT | X | 스냅샷. `>= 0` CHECK |

- PK(`order_item_id`, `menu_option_id`): 한 품목에서 같은 옵션을 두 번 고를 수 없다. 별도 `id` 컬럼은 두지 않는다(값 객체, `@ElementCollection`).
- FK는 RESTRICT이며 철회와 품목 삭제는 JPA가 자식부터 지운다. 최종 구조는 [참여·주문 DB 설계](order-schema.md)를 따른다(Task 5-2a).
- `unit_price`는 `menu.base_price`와 옵션 `extra_price`의 합으로 저장 시점에 계산한다. 옵션 행의 합과 같다는 조건은 DB가 보장하지 않으며 같은 트랜잭션의 서비스 로직과 테스트가 보장한다. `recruitment.ordered_quantity`와 같은 통제된 중복이다.

### 5.4 같은 지점 메뉴만 주문 (참여·주문 Task)

- `order_item.menu_id`의 지점(`menu → menu_category.cafe_id`)이 `recruitment.cafe_id`와 같아야 한다.
- DB로 보장하려면 `order_item`과 `menu`에 `cafe_id`를 중복 저장하고 복합 FK를 걸어야 한다. MVP에서는 서비스가 검증하고 테스트로 확인한다. **(신규)**
- 동시성은 기존 정책 그대로다. 주문 트랜잭션은 모집글 행을 먼저 잠그고, 메뉴와 옵션은 잠그지 않고 읽는다 **(기존, 논리 설계 5.3)**. 운영자의 가격 변경과 주문이 겹치면 둘 중 하나의 가격이 스냅샷된다. 허용한다.

## 6. Character Set과 Collation

| 대상 | Collation | 근거 |
|---|---|---|
| 5개 테이블 기본 | `utf8mb4_0900_ai_ci` | 회원, 모집과 같다 |
| 이름 컬럼의 UNIQUE | 테이블 기본 | 운영자 데이터이며 대소문자만 다른 이름(`Tall`, `tall`)을 같은 이름으로 막는 편이 안전하다 |

- 메뉴명 검색(동의어 검색)은 확장 후보다. 지금은 이름으로 검색하지 않는다.

## 7. JPA 매핑과 조회

| 항목 | 구현 |
|---|---|
| 패키지 | `com.miri.backend.cafe` (`domain`, `repository`, `service`, `controller`, `dto`). 회원 도메인과 같은 구조 |
| 엔티티 | `Cafe`, `MenuCategory`, `Menu`, `MenuOptionGroup`, `MenuOption` |
| 연관관계 | 자식 → 부모 `@ManyToOne(fetch = LAZY, optional = false)` 단방향만. `@OneToMany` 컬렉션을 두지 않는다 |
| 상속 | `BaseTimeEntity`를 상속하지 않는다(1장) |
| 생성자 | `protected` 기본 생성자만. 생성 메서드와 변경 메서드, setter가 없다 |
| `is_active`, `is_default` | 필드 `active`, `defaultOption`과 `@Column(name = ...)` |
| 조회 트랜잭션 | 서비스 클래스에 `@Transactional(readOnly = true)` |

**`@Immutable`은 적용하지 않았다.** 엔티티에 값을 바꾸는 메서드가 없고, 조회는 읽기 전용 트랜잭션이라 Hibernate가 변경 감지와 flush를 하지 않는다. `@Immutable`이 막아 주는 경우(애플리케이션이 값을 바꾸는 코드)가 생기지 않으므로 효과가 없고, 테스트 데이터도 SQL로 넣으므로 필요한 곳이 없다. 관리자 기능처럼 쓰기 코드가 생기면 그때 다시 판단한다.

**조회 쿼리 [실측, Hibernate 통계]**

| API | Repository 메서드 | 쿼리 수 |
|---|---|---|
| `GET /api/cafes` | `CafeRepository.findByActiveTrueOrderByDisplayOrderAscIdAsc` | 1 |
| `GET /api/cafes/{id}/menus` | `CafeRepository.findByIdAndActiveTrue` + `MenuRepository.findActiveMenusOfCafe` | 2 |
| `GET /api/menus/{id}` | `MenuRepository.findActiveMenu` + `MenuOptionRepository.findActiveOptionsOfMenu` | 2 |

```sql
-- findActiveMenusOfCafe: 메뉴와 카테고리를 한 번에 (JPQL join fetch)
select m.*, c.* from menu m join menu_category c on c.id = m.category_id
where c.cafe_id = ? and c.is_active and m.is_active
order by c.display_order, c.id, m.display_order, m.id;

-- findActiveMenu: 메뉴, 카테고리, 카페가 모두 활성일 때만
select m.*, c.*, f.* from menu m
join menu_category c on c.id = m.category_id join cafe f on f.id = c.cafe_id
where m.id = ? and m.is_active and c.is_active and f.is_active;

-- findActiveOptionsOfMenu: 활성 옵션과 그룹을 한 번에. 활성 옵션이 없는 그룹은 나오지 않는다
select o.*, g.* from menu_option o join menu_option_group g on g.id = o.group_id
where g.menu_id = ? and o.is_active
order by g.display_order, g.id, o.display_order, o.id;
```

- 위 SQL은 JPQL의 의미를 나타낸 것이며 Hibernate가 만드는 실제 컬럼 별칭은 다르다.
- 컬렉션을 두지 않아 N+1과 여러 컬렉션 `JOIN FETCH`의 `MultipleBagFetchException`이 생기지 않는다. 서비스가 정렬된 결과를 `LinkedHashMap`으로 묶어 응답을 만든다.
- 지점 메뉴 조회에서 카페를 따로 조회하는 이유: 활성 메뉴가 없는 지점도 200과 빈 목록으로 응답하고, 없는 지점은 404로 구분하기 위해서다.
- 캐시는 두지 않는다. 데이터가 작고 변경이 드물어 필요하면 나중에 추가하기 쉽다.

## 8. 데이터 적재

Flyway는 스키마(V3)만 관리하고, 카페·메뉴 데이터는 SQL 파일을 직접 실행해 적재한다(M9, M10).

| 파일 | 용도 |
|---|---|
| [backend/sql/sample-cafe-menu.sql](../../../backend/sql/sample-cafe-menu.sql) | 개발용 샘플 데이터. 가상 지점 2곳 |
| [backend/sql/check-cafe-menu.sql](../../../backend/sql/check-cafe-menu.sql) | 데이터 정합성 점검. 모든 쿼리가 0행이어야 한다 |
| [backend/sql/cafe-menu-data/](../../../backend/sql/cafe-menu-data/README.md) | 실데이터 원본(CSV), 변환 도구, ID 매핑, 등록·변경분 SQL. 8.5 |

모두 Flyway 위치(`db/migration`) 밖에 있어 애플리케이션이 실행하지 않는다. 운영 DB에 자동으로 들어가지 않는다.

### 8.1 개발용 샘플 데이터 (M9)

| 항목 | 내용 |
|---|---|
| 내용 | 지점 2곳(`메가커피 가천대역점`, `스타벅스 가천대점`), 카테고리 6, 메뉴 11, 옵션 그룹 20, 옵션 41 |
| 샘플 범위 | 지점명만 실제 이름이다. 메뉴, 가격, 옵션은 개발용 가상 데이터이며 주소는 넣지 않는다(NULL). 실제 메뉴 데이터를 확보하면 8.3의 방법으로 별도 등록한다 |
| 포함 유형 | 여러 카테고리, 필수 단일 선택(온도, 사이즈, 우유), 선택 단일(샷, 농도, 당도, 텀블러, 휘핑), 선택 복수(시럽, 토핑), 추가 가격, ICE 전용 메뉴, 옵션 없는 메뉴, 판매 중단 메뉴·옵션, 활성 메뉴가 없는 카테고리 |
| ID | 900000 이상을 샘플 전용으로 예약한다. 실제 데이터는 이 범위를 쓰지 않는다 |
| 트랜잭션 | `START TRANSACTION` … `COMMIT`. 중간 오류 시 아무것도 반영되지 않는다 **[실측]** |
| 재실행 | 테이블마다 `INSERT ... SELECT ... FROM (VALUES ...) WHERE NOT EXISTS (모든 컬럼이 같은 행)`. 완전히 같은 행은 건너뛰므로 다시 실행해도 바뀌는 것이 없다 **[실측]** |
| 충돌 | 같은 ID(PK)나 같은 이름(UNIQUE)을 가진 다른 행이 있으면 INSERT가 `Duplicate entry`로 실패하고 클라이언트가 종료되어 전체가 롤백된다. 기존 행은 수정하지 않는다 **[실측]** |
| 한계 | 샘플 행을 직접 고치면 같은 행이 아니므로 재실행이 충돌로 중단된다. 로컬 DB를 초기화한 뒤 다시 실행한다 |
| 이전 버전 | 2026.11.27에 지점명을 바꿨다(`미리커피 샘플역점` → `메가커피 가천대역점`, `테스트다방 샘플관점` → `스타벅스 가천대점`, 900001의 가상 주소 → NULL). 이전 버전을 적재한 로컬 DB에서는 같은 ID의 다른 데이터로 판단해 중단되고 아무것도 바뀌지 않는다 **[실측]**. 처리 방법은 [backend/README.md](../../../backend/README.md#개발용-카페메뉴-샘플-데이터) |

> 처음에는 `INSERT ... ON DUPLICATE KEY UPDATE`로 작성했으나, UNIQUE 이름이 겹치는 실제 데이터를 덮어쓰고 트랜잭션이 없어 오류 시 일부만 반영되는 문제가 독립 검증에서 발견되어 Task 3-3에서 위 방식으로 바꿨다.

**롤백이 보장되는 실행 방식**

- `mysql` 클라이언트는 기본적으로 첫 오류에서 종료한다. 종료하면 `COMMIT` 전의 변경은 연결 종료와 함께 롤백된다. `--force`를 쓰면 오류 뒤에도 계속 실행해 `COMMIT`까지 가므로 쓰지 않는다.
- IDE의 DB 도구는 "오류 시 중단"으로 실행해야 한다. 도구마다 기본값이 달라 저장소에서 보장할 수 없다.
- 저장 프로시저와 예외 핸들러로 도구와 무관하게 롤백시키는 방법도 있으나, 생성 권한과 구분자(`DELIMITER`) 처리가 필요해 개발용 샘플에는 과하다고 판단했다.

**등록 방법 (로컬 개발 DB)**

명령은 [backend/README.md](../../../backend/README.md#개발용-카페메뉴-샘플-데이터)에 있다. 순서는 다음과 같다.

1. 애플리케이션을 한 번 실행해 V3 마이그레이션을 적용한다.
2. 파일을 MySQL 컨테이너에 복사하고 컨테이너 안의 `mysql` 클라이언트로 실행한다. `CafeMenuSqlScriptTests`도 Testcontainers의 MySQL 컨테이너 안에서 같은 명령으로 실행해 검증한다.
3. `check-cafe-menu.sql`을 같은 방식으로 실행해 모든 결과가 0행인지 확인한다.
4. `GET /api/cafes`로 지점 2곳이 보이는지 확인한다.

- 고정 ID로 넣으면 `AUTO_INCREMENT`가 900000대로 올라간다. 로컬 DB에서만 생기는 일이며, 실제 데이터도 고정 ID로 넣으므로 영향이 없다.

### 8.2 테스트 데이터

- 자동 테스트는 샘플 파일에 의존하지 않고 테스트마다 필요한 행을 `JdbcTemplate`으로 넣는다(`CafeMenuFixture`). 엔티티에 생성 메서드가 없고, 운영자처럼 SQL로 넣는 편이 실제 적재 방식과 같다.
- 샘플·점검 SQL 자체는 `CafeMenuSqlScriptTests`가 Testcontainers의 MySQL 컨테이너 안에서 `mysql` 클라이언트로 실행해 검증한다. 클라이언트가 별도 연결에서 커밋하므로 이 테스트는 테스트 트랜잭션을 쓰지 않고 매번 데이터를 지운다.

### 8.3 실제 데이터 등록 (M10)

**수집 양식.** 옵션 한 줄을 한 행으로 쓴다. 옵션이 없는 메뉴는 옵션 열을 비운다.

| 열 | 예 | 규칙 |
|---|---|---|
| 지점 | 브랜드명 지점명 | 표시명. 지점 간 중복 불가, 60자 이하 |
| 주소 | 경기 성남시 ... | 선택 |
| 카테고리 | 커피 | 지점 안에서 중복 불가, 40자 이하 |
| 카테고리 순서 | 1 | |
| 메뉴 | 아메리카노 | 카테고리 안에서 중복 불가, 60자 이하 |
| 메뉴 순서 | 1 | |
| 기본 가격 | 1500 | 가장 저렴한 조합, 원 단위 정수 |
| 옵션 그룹 | 온도 | 메뉴 안에서 중복 불가, 40자 이하 |
| 최소 선택 | 1 | 필수면 1 이상 |
| 최대 선택 | 1 | 단일 선택이면 1 |
| 옵션 | ICE | 그룹 안에서 중복 불가(대소문자 무시), 40자 이하 |
| 추가 가격 | 500 | 0 이상 |
| 기본값 | N | Y 또는 N. 필수 단일 그룹에는 하나를 Y로 |
| 수집 출처, 수집일 | 매장 메뉴판, 2026.12.01 | 가격 확인용. DB에 넣지 않는다 |

**SQL 작성 방법**

1. 신규 등록은 샘플 파일과 같은 형식(하나의 트랜잭션, 같은 행은 건너뛰고 충돌하면 중단)으로 쓴다. 가격 변경과 판매 중단은 대상 ID를 지정한 `UPDATE` 문으로 쓰고 같은 트랜잭션에 넣는다. 기존 데이터를 의도하지 않게 덮어쓰지 않기 위해서다.
2. 고정 ID를 지점별 범위로 정한다. 예: 지점 1은 카테고리 `1001~1099`, 메뉴 `1101~1999`, 그룹 `11001~19999`, 옵션 `110001~199999`. 지점 2는 `2001~`부터. 900000 이상은 쓰지 않는다. 환경마다 ID가 같아 프론트 확인과 버그 재현이 쉽다.
3. 부모부터 넣는다: `cafe` → `menu_category` → `menu` → `menu_option_group` → `menu_option`.
4. 판매 중단은 `is_active = FALSE`로 바꾼다. 행을 삭제하지 않는다(FK RESTRICT).
5. 대상 DB에 실행한 뒤 점검 SQL로 0행을 확인한다.

- 개발 DB용 SQL의 위치와 적재 절차는 8.5에서 정했다. 배포 DB 적재 절차는 배포 환경이 정해질 때 정한다. **(미결정)**
- ~~수집 양식을 SQL로 바꾸는 도구는 만들지 않는다.~~ 2026.11.29 결정으로 변환 과정을 다시 실행할 수 있게 표준 라이브러리 Python 변환 도구를 두었다(8.5).

### 8.4 정합성 점검 SQL

`backend/sql/check-cafe-menu.sql`의 7개 쿼리는 다른 행과 비교하는 규칙이라 DB 제약으로 막을 수 없는 것들이다.

| # | 점검 | 문제 |
|---|---|---|
| 1 | 활성 옵션 수 < 최소 선택 개수 | 필수 그룹이면 메뉴를 주문할 수 없다 |
| 2 | 옵션이 하나도 없는 그룹 | 빈 그룹 |
| 3 | 활성 기본 옵션 수 > 최대 선택 개수 | 화면 초기 선택이 규칙을 어긴다 |
| 4 | 판매 중단인데 기본값인 옵션 | 데이터 실수 |
| 5 | 기본 옵션이 없는 필수 단일 그룹 | 화면에서 처음 선택할 값이 없다 |
| 6 | 최대 선택 개수 > 활성 옵션 수 (활성 옵션이 있을 때) | 옵션을 판매 중단한 뒤 최대값을 고치지 않았다 |
| 7 | 기본 가격 + 고를 수 있는 가장 비싼 옵션 조합(그룹마다 추가 가격이 큰 활성 옵션을 최대 선택 개수만큼) > 2147483647 | 주문 품목의 한 잔 가격(INT)에 저장할 수 없다. 주문하면 400 `ORDER_PRICE_OUT_OF_RANGE` (Task 5-3) |

### 8.5 실데이터 등록 (2026.11.29)

방법, 결정 기록, 검증, 이후 변경 절차는 [backend/sql/cafe-menu-data/README.md](../../../backend/sql/cafe-menu-data/README.md)에 있다.

| 항목 | 내용 |
|---|---|
| 등록 수량 | 지점 3(빽다방 성남가천대역점, 메가MGC커피 가천대역점, 스타벅스 가천대학교점), 카테고리 25, 메뉴 381, 옵션 그룹 449, 옵션 735. 원본 판매 조합 700개 |
| 옵션 | 0001은 온도·사이즈 필수 단일 그룹만 등록. 추가 옵션은 변경분 `0002-custom-options.sql`로 대표 커피 메뉴의 샷·시럽·우유 변경과 스타벅스 원두만 선택 그룹으로 등록(그룹 63, 옵션 108, 2026.12.04 승인). 나머지 잠정 추가 옵션은 등록하지 않음. 범위: [실데이터 등록 문서](../../../backend/sql/cafe-menu-data/README.md) 2.1절 |
| 메뉴 분리 | 온도에 따라 파는 사이즈가 다른 스타벅스 12개 메뉴는 HOT·ICE 메뉴로 나눔(5.3의 M6 대안) |
| ID | 8.3의 지점별 고정 범위. 원본 ID와의 매핑을 `mapping/*.csv`로 버전 관리 |
| 원본 | Excel의 시트를 CSV로 추출해 보관(`source/`). Excel은 수정하지 않음 |
| SQL | `changes/0001-initial-load.sql`. 8.1의 샘플과 같은 형식(하나의 트랜잭션, 같은 행은 건너뜀, 충돌하면 중단). 같은 행 판정은 문자열을 바이트로 비교한다(Collation이 같게 보는 `ICE`/`ice` 등도 다른 값). 이후 변경은 `changes/000N-*.sql`, 무결성은 `changes/checksums.csv`의 SHA-256 |
| 검증 | `RealCafeMenuDataTests`, `RealCafeMenuOrderTests` (Testcontainers MySQL 8.4) |
| 개발 DB 적재 | 아직 하지 않음 |

## 9. Flyway DDL 설계

`V3__create_cafe_menu.sql` (Task 3-2). 모집은 `V4__create_recruitment.sql`이 되며 `cafe_id` FK를 가진다([모집 DB 설계](recruitment-schema.md) 9장).

```sql
CREATE TABLE cafe (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  name          VARCHAR(60)  NOT NULL,
  address       VARCHAR(200) NULL,
  display_order INT          NOT NULL DEFAULT 0,
  is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  CONSTRAINT uk_cafe_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE menu_category (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  cafe_id       BIGINT      NOT NULL,
  name          VARCHAR(40) NOT NULL,
  display_order INT         NOT NULL DEFAULT 0,
  is_active     BOOLEAN     NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  CONSTRAINT uk_menu_category_cafe_name UNIQUE (cafe_id, name),
  CONSTRAINT fk_menu_category_cafe
    FOREIGN KEY (cafe_id) REFERENCES cafe (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE menu (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  category_id   BIGINT      NOT NULL,
  name          VARCHAR(60) NOT NULL,
  base_price    INT         NOT NULL,
  display_order INT         NOT NULL DEFAULT 0,
  is_active     BOOLEAN     NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  CONSTRAINT uk_menu_category_id_name UNIQUE (category_id, name),
  CONSTRAINT fk_menu_menu_category
    FOREIGN KEY (category_id) REFERENCES menu_category (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_menu_base_price CHECK (base_price >= 0)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE menu_option_group (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  menu_id       BIGINT      NOT NULL,
  name          VARCHAR(40) NOT NULL,
  min_select    INT         NOT NULL,
  max_select    INT         NOT NULL,
  display_order INT         NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  CONSTRAINT uk_menu_option_group_menu_name UNIQUE (menu_id, name),
  CONSTRAINT fk_menu_option_group_menu
    FOREIGN KEY (menu_id) REFERENCES menu (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_menu_option_group_select
    CHECK (min_select >= 0 AND max_select >= 1 AND min_select <= max_select)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE menu_option (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  group_id      BIGINT      NOT NULL,
  name          VARCHAR(40) NOT NULL,
  extra_price   INT         NOT NULL DEFAULT 0,
  is_default    BOOLEAN     NOT NULL DEFAULT FALSE,
  display_order INT         NOT NULL DEFAULT 0,
  is_active     BOOLEAN     NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  CONSTRAINT uk_menu_option_group_id_name UNIQUE (group_id, name),
  CONSTRAINT fk_menu_option_menu_option_group
    FOREIGN KEY (group_id) REFERENCES menu_option_group (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_menu_option_extra_price CHECK (extra_price >= 0)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

- V1·V2는 변경하지 않는다.
- CHECK 4개의 경계, UNIQUE의 대소문자 무시(`HOT`과 `hot` 중복), FK 인덱스의 UNIQUE 재사용, FK RESTRICT를 확인했다 **[실측]**.
- MySQL의 CHECK 위반(오류 3819, SQLSTATE `HY000`)은 Spring이 `DataIntegrityViolationException`이 아니라 `UncategorizedSQLException`으로 변환한다 **[실측]**. UNIQUE·FK 위반은 `DataIntegrityViolationException`이다. 이후 도메인에서 CHECK 위반을 예외 종류로 구분하려면 이 차이를 고려한다.

## 10. 대안과 트레이드오프

| 결정 | 선택 | 대안 | 대안을 택하지 않은 이유 |
|---|---|---|---|
| 카페별 테이블 | 공통 테이블 + FK | 지점마다 테이블 | 지점 추가마다 스키마와 코드가 바뀐다 **(회의 확정)** |
| 브랜드 (M1) | 지점 하나 | `brand` + 지점 가격 재정의 | 지점 수가 적어 중복이 작다. 재정의 규칙이 복잡하다 |
| 옵션 그룹 (M2) | 메뉴별 | 공통 그룹 + 연결 테이블 | 메뉴마다 가격 차이가 다르면 결국 재정의 테이블이 필요하다 |
| 옵션 수량 (M5) | 개수별 옵션 | 수량 컬럼 | 가격 계산과 선택 규칙이 단순하다 |
| 메뉴의 지점 | 카테고리로 계산 | `menu.cafe_id` 중복 | 중복을 맞추는 복합 FK가 필요하다 |
| 생성·수정 시각 (M14) | 없음 | `BaseTimeEntity` | 애플리케이션이 쓰지 않는 테이블이다 |
| 옵션 스냅샷 | 별도 행 | `order_item`의 문자열 하나 | 취합과 영수증 매칭에 옵션 ID가 필요하다 |
| 같은 지점 메뉴 검증 | 서비스 | 복합 FK | 중복 컬럼 2개가 필요하다. 검증 위치가 주문 등록 한 곳이다 |

## 11. Task 3-2 확인 결과 [실측]

| 항목 | 결과 | 테스트 |
|---|---|---|
| V3 적용과 `ddl-auto: validate` 통과 | Flyway 이력 1, 2, 3 성공. 컨텍스트 기동 | `CafeMenuSchemaTests` |
| CHECK 4개의 위반과 경계 | 음수 가격, 음수·0·역전된 선택 개수 거부. 0원, `min = max` 허용 | `CafeMenuSchemaTests` |
| UNIQUE 5개 | 같은 부모 안 중복 거부(대소문자 무시), 다른 부모에서는 허용 | `CafeMenuSchemaTests` |
| FK | 없는 부모 거부, 참조 중인 부모 삭제 거부 | `CafeMenuSchemaTests` |
| FK 인덱스 | UNIQUE 재사용, 추가 인덱스 없음 | `CafeMenuSchemaTests` |
| 조회 API 쿼리 수 | 1, 2, 2 | `CafeMenuApiTests` |
| 비활성 제외와 404 | 비활성 카페·카테고리·메뉴·옵션 제외, 비활성 상위의 메뉴 404 | `CafeMenuApiTests` |
| 샘플 재실행 (Task 3-3) | 컨테이너 안의 `mysql` 클라이언트로 두 번 실행해도 모든 테이블이 그대로 | `CafeMenuSqlScriptTests` |
| 샘플 충돌 (Task 3-3) | 같은 이름·다른 ID, 같은 ID·다른 이름, 수정된 샘플 행에서 `Duplicate entry`로 중단. 기존 데이터 불변 | `CafeMenuSqlScriptTests` |
| 샘플 부분 적재 방지 (Task 3-3) | 마지막 INSERT에서 충돌해도 앞 테이블까지 전부 롤백. `START TRANSACTION`을 빼면 이 테스트가 실패함을 확인 | `CafeMenuSqlScriptTests` |
| 점검 SQL | 샘플에서 모두 0행. 필수 그룹의 유일한 옵션을 판매 중단하면 1번·5번이 검출 | `CafeMenuSqlScriptTests` |
