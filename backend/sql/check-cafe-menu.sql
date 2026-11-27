-- 카페·메뉴 데이터 정합성 점검
--
-- 데이터를 등록하거나 바꾼 뒤 실행한다. 각 쿼리는 문제가 있는 행을 반환하며, 모두 0행이어야 한다.
-- DB 제약(FK, UNIQUE, CHECK)으로 막을 수 없는 "다른 행의 개수와 비교하는 규칙"만 점검한다.
-- 사용법: docs/design/database/cafe-menu-schema.md 8장

-- 1. 활성 옵션 수가 최소 선택 개수보다 적은 그룹. 필수 그룹이면 그 메뉴를 주문할 수 없다.
SELECT g.id AS group_id, g.menu_id, g.name, g.min_select,
       COUNT(CASE WHEN o.is_active THEN 1 END) AS active_options
FROM menu_option_group g
LEFT JOIN menu_option o ON o.group_id = g.id
GROUP BY g.id, g.menu_id, g.name, g.min_select
HAVING COUNT(CASE WHEN o.is_active THEN 1 END) < g.min_select;

-- 2. 옵션이 하나도 없는 그룹
SELECT g.id AS group_id, g.menu_id, g.name
FROM menu_option_group g
WHERE NOT EXISTS (SELECT 1 FROM menu_option o WHERE o.group_id = g.id);

-- 3. 활성 기본 옵션 수가 최대 선택 개수보다 많은 그룹
SELECT g.id AS group_id, g.menu_id, g.name, g.max_select, COUNT(*) AS default_options
FROM menu_option_group g
JOIN menu_option o ON o.group_id = g.id AND o.is_default AND o.is_active
GROUP BY g.id, g.menu_id, g.name, g.max_select
HAVING COUNT(*) > g.max_select;

-- 4. 판매 중단인데 기본값으로 지정된 옵션
SELECT o.id AS option_id, o.group_id, o.name
FROM menu_option o
WHERE o.is_default AND NOT o.is_active;

-- 5. 기본 옵션이 없는 필수 단일 선택 그룹. 화면에서 처음 선택할 값이 없다.
SELECT g.id AS group_id, g.menu_id, g.name
FROM menu_option_group g
WHERE g.min_select >= 1 AND g.max_select = 1
  AND NOT EXISTS (SELECT 1 FROM menu_option o WHERE o.group_id = g.id AND o.is_default AND o.is_active);

-- 6. 최대 선택 개수가 활성 옵션 수보다 큰 그룹
SELECT g.id AS group_id, g.menu_id, g.name, g.max_select,
       COUNT(CASE WHEN o.is_active THEN 1 END) AS active_options
FROM menu_option_group g
LEFT JOIN menu_option o ON o.group_id = g.id
GROUP BY g.id, g.menu_id, g.name, g.max_select
HAVING COUNT(CASE WHEN o.is_active THEN 1 END) < g.max_select AND COUNT(CASE WHEN o.is_active THEN 1 END) > 0;
