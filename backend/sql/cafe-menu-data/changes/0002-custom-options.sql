-- 카페·메뉴 추가 옵션 등록 (샷 추가, 시럽 추가, 우유 변경, 원두)
--
-- 이 파일은 tools/generate.py가 승인 범위(EXTRA_OPTION_CHANGES)와 원본 시트로 만든다. 직접 고치지 않는다.
-- 이 파일의 무결성은 changes/checksums.csv의 SHA-256으로 확인한다(python tools/generate.py --check).
-- 방법과 근거: backend/sql/cafe-menu-data/README.md
--
-- 등록 수량: 옵션 그룹 63, 옵션 108 (모두 선택 그룹, 기본값 없음)
--   빽다방 성남가천대역점: 그룹 12, 옵션 19
--   메가MGC커피 가천대역점: 그룹 14, 옵션 28
--   스타벅스 가천대학교점: 그룹 37, 옵션 61
--
-- 0001-initial-load.sql을 적용한 DB에 적용한다. 기존 행(메뉴, 온도·사이즈 옵션, 주문 이력)은 바꾸지 않고
-- 새 그룹·옵션만 추가한다. 0001이 없으면 메뉴 FK 오류로 중단되고 아무것도 반영되지 않는다.
--
-- 동작 (0001과 같다)
--   - 전체를 하나의 트랜잭션으로 적재한다. 마지막 COMMIT 전에 오류가 나면 아무것도 반영되지 않는다.
--   - 모든 컬럼이 같은 행이 이미 있으면 건너뛴다. 다시 실행해도 아무것도 바뀌지 않는다.
--   - 같은 ID(PK)나 같은 이름(UNIQUE)을 가진 다른 행이 있으면 Duplicate entry 오류로 중단한다.
--
-- 반드시 오류에서 멈추는 방식으로 실행한다(mysql 클라이언트는 --force 없이, IDE는 "오류 시 중단").

START TRANSACTION;

INSERT INTO menu_option_group (id, menu_id, name, min_select, max_select, display_order)
SELECT v.id, v.menu_id, v.name, v.min_select, v.max_select, v.display_order
FROM (VALUES
  ROW(11176, 1102, '샷 추가', 0, 1, 2),
  ROW(11177, 1102, '시럽 추가', 0, 1, 3),
  ROW(11178, 1104, '샷 추가', 0, 1, 2),
  ROW(11179, 1104, '시럽 추가', 0, 1, 3),
  ROW(11180, 1104, '우유 변경', 0, 1, 4),
  ROW(11181, 1124, '샷 추가', 0, 1, 2),
  ROW(11182, 1124, '시럽 추가', 0, 1, 3),
  ROW(11183, 1124, '우유 변경', 0, 1, 4),
  ROW(11184, 1127, '샷 추가', 0, 1, 2),
  ROW(11185, 1127, '시럽 추가', 0, 1, 3),
  ROW(11186, 1128, '샷 추가', 0, 1, 2),
  ROW(11187, 1128, '시럽 추가', 0, 1, 3),
  ROW(21106, 2102, '샷 추가', 0, 1, 2),
  ROW(21107, 2102, '시럽 추가', 0, 2, 3),
  ROW(21108, 2107, '샷 추가', 0, 1, 2),
  ROW(21109, 2107, '시럽 추가', 0, 2, 3),
  ROW(21110, 2107, '우유 변경', 0, 1, 4),
  ROW(21111, 2108, '샷 추가', 0, 1, 2),
  ROW(21112, 2108, '시럽 추가', 0, 2, 3),
  ROW(21113, 2110, '샷 추가', 0, 1, 2),
  ROW(21114, 2110, '시럽 추가', 0, 2, 3),
  ROW(21115, 2110, '우유 변경', 0, 1, 4),
  ROW(21116, 2111, '샷 추가', 0, 1, 2),
  ROW(21117, 2111, '시럽 추가', 0, 2, 3),
  ROW(21118, 2112, '샷 추가', 0, 1, 2),
  ROW(21119, 2112, '시럽 추가', 0, 2, 3),
  ROW(31170, 3101, '원두', 0, 1, 3),
  ROW(31171, 3110, '원두', 0, 1, 3),
  ROW(31172, 3111, '원두', 0, 1, 3),
  ROW(31173, 3112, '원두', 0, 1, 3),
  ROW(31174, 3114, '원두', 0, 1, 3),
  ROW(31175, 3117, '샷 추가', 0, 1, 3),
  ROW(31176, 3117, '시럽 추가', 0, 1, 4),
  ROW(31177, 3118, '샷 추가', 0, 1, 3),
  ROW(31178, 3118, '시럽 추가', 0, 1, 4),
  ROW(31179, 3119, '샷 추가', 0, 1, 3),
  ROW(31180, 3119, '시럽 추가', 0, 1, 4),
  ROW(31181, 3120, '샷 추가', 0, 1, 3),
  ROW(31182, 3120, '시럽 추가', 0, 1, 4),
  ROW(31183, 3121, '샷 추가', 0, 1, 3),
  ROW(31184, 3121, '시럽 추가', 0, 1, 4),
  ROW(31185, 3122, '샷 추가', 0, 1, 3),
  ROW(31186, 3122, '시럽 추가', 0, 1, 4),
  ROW(31187, 3125, '샷 추가', 0, 1, 3),
  ROW(31188, 3125, '시럽 추가', 0, 1, 4),
  ROW(31189, 3126, '샷 추가', 0, 1, 3),
  ROW(31190, 3126, '시럽 추가', 0, 1, 4),
  ROW(31191, 3127, '샷 추가', 0, 1, 3),
  ROW(31192, 3127, '시럽 추가', 0, 1, 4),
  ROW(31193, 3128, '샷 추가', 0, 1, 3),
  ROW(31194, 3128, '시럽 추가', 0, 1, 4),
  ROW(31195, 3129, '샷 추가', 0, 1, 3),
  ROW(31196, 3129, '시럽 추가', 0, 1, 4),
  ROW(31197, 3130, '샷 추가', 0, 1, 3),
  ROW(31198, 3130, '시럽 추가', 0, 1, 4),
  ROW(31199, 3133, '원두', 0, 1, 2),
  ROW(31200, 3134, '원두', 0, 1, 2),
  ROW(31201, 3135, '원두', 0, 1, 2),
  ROW(31202, 3136, '원두', 0, 1, 3),
  ROW(31203, 3137, '원두', 0, 1, 3),
  ROW(31204, 3138, '원두', 0, 1, 3),
  ROW(31205, 3151, '원두', 0, 1, 3),
  ROW(31206, 3157, '원두', 0, 1, 3)
) AS v (id, menu_id, name, min_select, max_select, display_order)
WHERE NOT EXISTS (
  SELECT 1 FROM menu_option_group t
  WHERE t.id = v.id
    AND t.menu_id = v.menu_id
    AND CAST(t.name AS BINARY) <=> CAST(v.name AS BINARY)
    AND t.min_select = v.min_select
    AND t.max_select = v.max_select
    AND t.display_order = v.display_order);

INSERT INTO menu_option (id, group_id, name, extra_price, is_default, display_order, is_active)
SELECT v.id, v.group_id, v.name, v.extra_price, v.is_default, v.display_order, v.is_active
FROM (VALUES
  ROW(110235, 11176, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(110236, 11176, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(110237, 11177, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(110238, 11178, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(110239, 11178, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(110240, 11179, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(110241, 11180, '두유로 변경', 500, FALSE, 1, TRUE),
  ROW(110242, 11180, '아몬드브리즈로 변경', 500, FALSE, 2, TRUE),
  ROW(110243, 11181, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(110244, 11181, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(110245, 11182, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(110246, 11183, '두유로 변경', 500, FALSE, 1, TRUE),
  ROW(110247, 11183, '아몬드브리즈로 변경', 500, FALSE, 2, TRUE),
  ROW(110248, 11184, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(110249, 11184, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(110250, 11185, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(110251, 11186, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(110252, 11186, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(110253, 11187, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210151, 21106, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(210152, 21106, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(210153, 21107, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210154, 21107, '라이트바닐라시럽 추가', 800, FALSE, 2, TRUE),
  ROW(210155, 21108, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(210156, 21108, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(210157, 21109, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210158, 21109, '라이트바닐라시럽 추가', 800, FALSE, 2, TRUE),
  ROW(210159, 21110, '아몬드밀크변경', 500, FALSE, 1, TRUE),
  ROW(210160, 21110, '오트밀크변경', 500, FALSE, 2, TRUE),
  ROW(210161, 21111, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(210162, 21111, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(210163, 21112, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210164, 21112, '라이트바닐라시럽 추가', 800, FALSE, 2, TRUE),
  ROW(210165, 21113, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(210166, 21113, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(210167, 21114, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210168, 21114, '라이트바닐라시럽 추가', 800, FALSE, 2, TRUE),
  ROW(210169, 21115, '아몬드밀크변경', 500, FALSE, 1, TRUE),
  ROW(210170, 21115, '오트밀크변경', 500, FALSE, 2, TRUE),
  ROW(210171, 21116, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(210172, 21116, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(210173, 21117, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210174, 21117, '라이트바닐라시럽 추가', 800, FALSE, 2, TRUE),
  ROW(210175, 21118, '샷 추가', 600, FALSE, 1, TRUE),
  ROW(210176, 21118, '2샷 추가', 1200, FALSE, 2, TRUE),
  ROW(210177, 21119, '시럽 추가', 500, FALSE, 1, TRUE),
  ROW(210178, 21119, '라이트바닐라시럽 추가', 800, FALSE, 2, TRUE),
  ROW(310352, 31170, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310353, 31170, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310354, 31170, '블론드', 0, FALSE, 3, TRUE),
  ROW(310355, 31171, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310356, 31171, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310357, 31171, '블론드', 0, FALSE, 3, TRUE),
  ROW(310358, 31172, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310359, 31172, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310360, 31172, '블론드', 0, FALSE, 3, TRUE),
  ROW(310361, 31173, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310362, 31173, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310363, 31173, '블론드', 0, FALSE, 3, TRUE),
  ROW(310364, 31174, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310365, 31174, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310366, 31174, '블론드', 0, FALSE, 3, TRUE),
  ROW(310367, 31175, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310368, 31176, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310369, 31177, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310370, 31178, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310371, 31179, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310372, 31180, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310373, 31181, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310374, 31182, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310375, 31183, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310376, 31184, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310377, 31185, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310378, 31186, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310379, 31187, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310380, 31188, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310381, 31189, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310382, 31190, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310383, 31191, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310384, 31192, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310385, 31193, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310386, 31194, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310387, 31195, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310388, 31196, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310389, 31197, '샷 추가', 800, FALSE, 1, TRUE),
  ROW(310390, 31198, '시럽 추가', 800, FALSE, 1, TRUE),
  ROW(310391, 31199, '1/2디카페인', 300, FALSE, 1, TRUE),
  ROW(310392, 31200, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310393, 31200, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310394, 31200, '블론드', 0, FALSE, 3, TRUE),
  ROW(310395, 31201, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310396, 31201, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310397, 31201, '블론드', 0, FALSE, 3, TRUE),
  ROW(310398, 31202, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310399, 31202, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310400, 31202, '블론드', 0, FALSE, 3, TRUE),
  ROW(310401, 31203, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310402, 31203, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310403, 31203, '블론드', 0, FALSE, 3, TRUE),
  ROW(310404, 31204, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310405, 31204, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310406, 31204, '블론드', 0, FALSE, 3, TRUE),
  ROW(310407, 31205, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310408, 31205, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310409, 31205, '블론드', 0, FALSE, 3, TRUE),
  ROW(310410, 31206, '디카페인', 300, FALSE, 1, TRUE),
  ROW(310411, 31206, '1/2디카페인', 300, FALSE, 2, TRUE),
  ROW(310412, 31206, '블론드', 0, FALSE, 3, TRUE)
) AS v (id, group_id, name, extra_price, is_default, display_order, is_active)
WHERE NOT EXISTS (
  SELECT 1 FROM menu_option t
  WHERE t.id = v.id
    AND t.group_id = v.group_id
    AND CAST(t.name AS BINARY) <=> CAST(v.name AS BINARY)
    AND t.extra_price = v.extra_price
    AND t.is_default = v.is_default
    AND t.display_order = v.display_order
    AND t.is_active = v.is_active);

COMMIT;
