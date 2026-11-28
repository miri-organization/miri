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

-- 7. 기본 가격과 고를 수 있는 가장 비싼 옵션 조합(그룹마다 추가 가격이 큰 활성 옵션을 최대 선택 개수만큼)의 합이
--    주문 품목의 한 잔 가격 저장 범위(INT, 2147483647)를 넘는 메뉴. 주문하면 ORDER_PRICE_OUT_OF_RANGE(400)로 거부된다.
--    SUM 결과는 DECIMAL이라 이 쿼리 자체는 넘치지 않는다.
WITH ranked AS (
  SELECT g.menu_id, g.max_select, o.extra_price,
         ROW_NUMBER() OVER (PARTITION BY g.id ORDER BY o.extra_price DESC, o.id) AS rank_in_group
  FROM menu_option_group g
  JOIN menu_option o ON o.group_id = g.id AND o.is_active
), max_extra AS (
  SELECT menu_id, SUM(extra_price) AS extra_price
  FROM ranked
  WHERE rank_in_group <= max_select
  GROUP BY menu_id
)
SELECT m.id AS menu_id, m.name, m.base_price, COALESCE(x.extra_price, 0) AS max_extra_price
FROM menu m
LEFT JOIN max_extra x ON x.menu_id = m.id
WHERE m.base_price + COALESCE(x.extra_price, 0) > 2147483647;
