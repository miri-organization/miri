# 참여·주문 DB 상세 설계

| 항목 | 내용 |
|---|---|
| 상태 | **확정** (P1~P10 승인 2026.11.27). Task 5-2a에서 V5와 저장·철회, Task 5-2b에서 조회를 구현 |
| 대상 | `participation`, `order_item`, `order_item_option` |
| 관련 문서 | [참여·주문 정책](../../policies/order-policy.md), [DB 논리 설계](logical-model.md), [ERD](erd.md), [카페·메뉴 DB 설계](cafe-menu-schema.md) 5장, [모집 DB 설계](recruitment-schema.md) |

V5는 [V5__create_participation_order.sql](../../../backend/src/main/resources/db/migration/V5__create_participation_order.sql)이다. **[실측]** 은 Task 5-2a의 Testcontainers 테스트(MySQL 8.4)로 확인한 내용이다.

## 1. 구조

```
recruitment 1─N participation N─1 member
participation 1─N order_item N─1 menu
order_item 1─N order_item_option N─1 menu_option
```

구매 결과(`actual_quantity`, `shortage_reason`)와 요청 금액(`requested_amount`, `amount_recheck_required`)은 V6에서 `ALTER TABLE`로 추가했다 **(P6)**. [구매 DB 설계](purchase-schema.md)를 본다.

## 2. 테이블

| 테이블 | 컬럼 | 제약·인덱스 |
|---|---|---|
| `participation` | `id`, `recruitment_id`, `member_id`, `created_at`, `updated_at` | `uk_participation_recruitment_member`(UNIQUE, `recruitment_id` FK 인덱스 겸용), `idx_participation_member`(내 활동용), FK 2개 RESTRICT |
| `order_item` | `id`, `participation_id`, `menu_id`, `menu_name` VARCHAR(60), `base_price`, `unit_price`, `quantity`, `created_at`, `updated_at` | `ck_order_item_quantity`(`quantity >= 1`), `ck_order_item_price`(`base_price >= 0 AND unit_price >= base_price`), FK 인덱스 2개, FK 2개 RESTRICT |
| `order_item_option` | `order_item_id`, `menu_option_id`, `group_name` VARCHAR(40), `option_name` VARCHAR(40), `extra_price` | PK(`order_item_id`, `menu_option_id`)로 옵션 중복 방지, `ck_order_item_option_extra_price`, `idx_order_item_option_menu_option`, FK 2개 RESTRICT |

- `menu_name`, `base_price`, `unit_price`와 옵션의 이름·가격은 주문 시점 스냅샷이다(P4, P7). 화면 표시와 금액은 스냅샷을 쓰고 FK는 취합과 이후 영수증 매칭에 쓴다.
- `unit_price`는 `base_price`와 옵션 `extra_price` 합의 통제된 중복이다. 합과의 일치는 DB가 보장하지 않으며 품목을 만들 때 한 번 계산하고 이후 바꾸지 않는다.
- 줄 수량 상한(30), 같은 조합 금지(P2), 같은 지점 메뉴(I12)는 DB 제약이 아니라 서비스와 테스트가 보장한다. 옵션 집합이 같은지는 CHECK나 UNIQUE로 표현할 수 없다.
- FK는 모두 RESTRICT다. 철회는 JPA가 옵션 → 품목 → 참여 순으로 지운다(`orphanRemoval`, `cascade`).

## 3. JPA 매핑

| 항목 | 구현 |
|---|---|
| 집합 | `Participation`이 루트. 품목은 `Participation.replaceItems`로만 바꾼다 |
| 품목 | `@OneToMany(mappedBy, cascade = ALL, orphanRemoval = true)`, `@OrderBy("id")` |
| 옵션 | `@ElementCollection` + `@Embeddable OrderItemOption`. 품목이 생기면 바뀌지 않는 값이다. `@OrderBy("menuOptionId")`, `@BatchSize(50)` |
| 메뉴 | `OrderItem → Menu` `@ManyToOne(LAZY)`. 조합 키는 프록시 ID로 읽어 초기화하지 않는다 |
| 조합 | `OrderCombination(menuId, 정렬한 optionIds)` |

## 4. 주요 쿼리

| 용도 | 쿼리 |
|---|---|
| 잠금 | `RecruitmentRepository.findByIdForUpdate` (트랜잭션 첫 SQL, 조인 없음) [실측] |
| 내 참여 | `ParticipationRepository.findWithItems` (품목 `left join fetch`, 옵션은 배치 로딩) |
| 주문 검증 | 늘어나는 줄의 메뉴를 모아 3개로 조회: 메뉴·카테고리(`findWithCategoryByIdIn`), 그룹(`MenuOptionGroupRepository.findByMenuIds`), 활성 옵션·그룹(`findActiveOptionsOfMenus`) |
| 다른 참여자 | `existsByRecruitmentIdAndMemberIdNot` |
| 내 주문 조회 | `findById`(모집, 확정 여부 판단) + `findWithItems` + 옵션 배치 = 3개 [실측]. Task 5의 `existsById`를 Task 6-2b에서 바꿨다 |
| 담당자 주문 조회 | `findById`(모집) + `findAllWithMemberAndItems`(참여·회원·품목 `join fetch`, 참여·품목 ID 순) + 옵션 배치 = 3개. 참여자 2명과 8명에서 같음 [실측] |

## 5. Task 5-2a·5-2b 확인 결과 [실측]

| 항목 | 결과 | 테스트 |
|---|---|---|
| V5 적용과 스키마 검증 | Flyway 이력 1~5, `ddl-auto: validate` 통과 | `ParticipationSchemaTests` |
| CHECK·UNIQUE·PK·FK·인덱스 | 위반 거부, 경계 허용, 참조 중인 행 삭제 거부 | `ParticipationSchemaTests` |
| 실행된 INSERT 이후 실패 | 참여·품목·옵션 INSERT와 주문 수량 UPDATE를 flush한 뒤 실패해도 전체 롤백 | `ParticipationRollbackTests` |
| 동시 주문과 정원 | 정원 5에 8명 동시 주문 시 정확히 5명 성공, 주문 수량 = 품목 수량 합 | `ParticipationConcurrencyTests` |
| 주문 ↔ 마감·취소·정원 축소, 중복 제출 | 어느 순서든 정책과 일치, 참여 하나, 수량 합 일치 | `ParticipationConcurrencyTests` |
| 잠금 대기 중 마감 경과 | 주문·철회 모두 409, 저장 없음 | `ParticipationConcurrencyTests` |
| 조회 권한과 공개 범위 | 미참여 404, 비담당자 취합 403, 응답에 회원 ID·이메일 없음, 모든 상태에서 조회 | `ParticipationQueryApiTests` |
| 스냅샷 기준 조회와 조합 합계 | 카탈로그 변경 후에도 주문 시점 값. 가격이 다른 같은 조합을 한 줄로 합산하고 금액은 스냅샷 금액의 합 | `ParticipationQueryApiTests` |
| 세션·CSRF를 거친 전체 흐름 | 실제 HTTP에서 모집 작성 → 주문 → 조회 → 마감 → 마감 후 주문 409 | `OrderFlowIntegrationTests` |
| 참여 순서와 품목 주문 순서가 다른 조합 합계 (Task 5-3) | 전체 품목을 ID 순으로 모아 최초 주문 스냅샷과 나열 순서를 정함 | `ParticipationQueryApiTests` |
| 한 잔 가격 범위 (Task 5-3) | 정확히 INT 최댓값은 저장, 1원 초과는 400이며 기존 주문 유지 | `ParticipationApiTests` |
| 기존 주문 교체 중 flush 이후 실패 (Task 5-3) | 수량 UPDATE·품목 DELETE·새 품목 INSERT 후 실패해도 품목·옵션·스냅샷·주문 수량 전부 복원 | `ParticipationRollbackTests` |
