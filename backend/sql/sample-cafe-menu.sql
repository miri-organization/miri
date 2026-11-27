-- 개발용 카페·메뉴 샘플 데이터 (지점 2곳)
--
-- 운영 DB에 자동 적재하지 않는다. Flyway 위치(db/migration) 밖에 두어 애플리케이션이 실행하지 않는다.
-- 사용법: backend/README.md, docs/design/database/cafe-menu-schema.md 8장
--
-- 샘플 데이터다. 지점명(메가커피 가천대역점, 스타벅스 가천대점)만 실제 이름을 쓴다.
-- 메뉴, 가격, 옵션은 실제 매장 데이터가 아닌 개발용 가상 데이터이며, 주소는 넣지 않는다(NULL).
-- 실제 메뉴 데이터를 확보하면 별도 SQL로 등록한다. 이 파일의 값을 실제 데이터로 쓰지 않는다.
--
-- 이전 버전(지점명 '미리커피 샘플역점', '테스트다방 샘플관점')을 적재한 로컬 DB에서는
-- 같은 ID의 다른 데이터로 판단해 충돌로 중단되고 아무것도 바뀌지 않는다. 방법은 backend/README.md를 따른다.
--
-- 동작
--   - 전체를 하나의 트랜잭션으로 적재한다. 마지막 COMMIT 전에 오류가 나면 아무것도 반영되지 않는다.
--   - 샘플과 완전히 같은 행이 이미 있으면 건너뛴다. 그래서 다시 실행해도 아무것도 바뀌지 않는다.
--   - 같은 ID나 같은 이름(UNIQUE)을 가진 다른 데이터가 있으면 Duplicate entry 오류로 중단한다.
--     기존 데이터는 수정하지 않는다. 샘플 행을 직접 고쳤다면 로컬 DB를 초기화한 뒤 다시 실행한다.
--
-- 반드시 오류에서 멈추는 방식으로 실행한다.
--   - mysql 클라이언트: 기본 동작이 첫 오류에서 종료다. --force를 쓰지 않는다.
--     종료되면 COMMIT 전의 변경은 연결 종료와 함께 롤백된다.
--   - IDE의 DB 도구: "오류 시 중단"으로 실행한다. 오류 뒤에도 계속 실행하면 COMMIT이 실행되어 일부만 반영된다.
--
-- ID는 900000 이상을 샘플 전용으로 예약한다. 실제 데이터는 이 범위를 쓰지 않는다.

START TRANSACTION;

INSERT INTO cafe (id, name, address, display_order, is_active)
SELECT v.id, v.name, v.address, v.display_order, v.is_active
FROM (VALUES
  ROW(900001, '메가커피 가천대역점', NULL, 1, TRUE),
  ROW(900002, '스타벅스 가천대점', NULL, 2, TRUE)
) AS v (id, name, address, display_order, is_active)
WHERE NOT EXISTS (
  SELECT 1 FROM cafe t
  WHERE t.id = v.id AND t.name = v.name AND t.address <=> v.address
    AND t.display_order = v.display_order AND t.is_active = v.is_active);

INSERT INTO menu_category (id, cafe_id, name, display_order, is_active)
SELECT v.id, v.cafe_id, v.name, v.display_order, v.is_active
FROM (VALUES
  ROW(901001, 900001, '커피', 1, TRUE),
  ROW(901002, 900001, '논커피', 2, TRUE),
  ROW(901003, 900001, '디저트', 3, TRUE),
  -- 활성 메뉴가 없어 응답에서 빠지는 카테고리
  ROW(901004, 900001, '시즌 한정', 4, TRUE),
  ROW(901011, 900002, '에스프레소', 1, TRUE),
  ROW(901012, 900002, '블렌디드', 2, TRUE)
) AS v (id, cafe_id, name, display_order, is_active)
WHERE NOT EXISTS (
  SELECT 1 FROM menu_category t
  WHERE t.id = v.id AND t.cafe_id = v.cafe_id AND t.name = v.name
    AND t.display_order = v.display_order AND t.is_active = v.is_active);

INSERT INTO menu (id, category_id, name, base_price, display_order, is_active)
SELECT v.id, v.category_id, v.name, v.base_price, v.display_order, v.is_active
FROM (VALUES
  ROW(902001, 901001, '아메리카노', 1500, 1, TRUE),
  ROW(902002, 901001, '카페라떼', 2900, 2, TRUE),
  ROW(902003, 901001, '콜드브루', 3500, 3, TRUE),
  -- 판매 중단 메뉴
  ROW(902004, 901001, '바닐라 라떼', 3500, 4, FALSE),
  ROW(902005, 901002, '초코 라떼', 3300, 1, TRUE),
  ROW(902006, 901002, '녹차 라떼', 3300, 2, TRUE),
  -- 옵션이 없는 메뉴
  ROW(902007, 901003, '크로플', 3000, 1, TRUE),
  ROW(902008, 901004, '시즌 음료', 4500, 1, FALSE),
  ROW(902011, 901011, '샘플 아메리카노', 4500, 1, TRUE),
  ROW(902012, 901011, '샘플 아이스 라떼', 5000, 2, TRUE),
  ROW(902013, 901012, '샘플 칩 블렌디드', 6300, 1, TRUE)
) AS v (id, category_id, name, base_price, display_order, is_active)
WHERE NOT EXISTS (
  SELECT 1 FROM menu t
  WHERE t.id = v.id AND t.category_id = v.category_id AND t.name = v.name AND t.base_price = v.base_price
    AND t.display_order = v.display_order AND t.is_active = v.is_active);

INSERT INTO menu_option_group (id, menu_id, name, min_select, max_select, display_order)
SELECT v.id, v.menu_id, v.name, v.min_select, v.max_select, v.display_order
FROM (VALUES
  -- 아메리카노: 필수 단일 2개, 선택 단일 2개
  ROW(903001, 902001, '온도', 1, 1, 1),
  ROW(903002, 902001, '사이즈', 1, 1, 2),
  ROW(903003, 902001, '샷 추가', 0, 1, 3),
  ROW(903004, 902001, '농도', 0, 1, 4),
  -- 카페라떼: 선택 복수(시럽)
  ROW(903005, 902002, '온도', 1, 1, 1),
  ROW(903006, 902002, '사이즈', 1, 1, 2),
  ROW(903007, 902002, '시럽 추가', 0, 2, 3),
  -- 콜드브루: ICE 전용
  ROW(903008, 902003, '온도', 1, 1, 1),
  -- 초코 라떼: 선택 복수(토핑), 선택 단일(당도)
  ROW(903009, 902005, '온도', 1, 1, 1),
  ROW(903010, 902005, '토핑', 0, 2, 2),
  ROW(903011, 902005, '당도', 0, 1, 3),
  ROW(903012, 902006, '온도', 1, 1, 1),
  -- 샘플 아메리카노: 사이즈별 가격, 텀블러
  ROW(903021, 902011, '사이즈', 1, 1, 1),
  ROW(903022, 902011, '온도', 1, 1, 2),
  ROW(903023, 902011, '샷 추가', 0, 1, 3),
  ROW(903024, 902011, '텀블러', 0, 1, 4),
  -- 샘플 아이스 라떼: ICE 전용 메뉴이며 우유 선택이 필수
  ROW(903025, 902012, '사이즈', 1, 1, 1),
  ROW(903026, 902012, '우유', 1, 1, 2),
  ROW(903027, 902013, '사이즈', 1, 1, 1),
  ROW(903028, 902013, '휘핑', 0, 1, 2)
) AS v (id, menu_id, name, min_select, max_select, display_order)
WHERE NOT EXISTS (
  SELECT 1 FROM menu_option_group t
  WHERE t.id = v.id AND t.menu_id = v.menu_id AND t.name = v.name AND t.min_select = v.min_select
    AND t.max_select = v.max_select AND t.display_order = v.display_order);

INSERT INTO menu_option (id, group_id, name, extra_price, is_default, display_order, is_active)
SELECT v.id, v.group_id, v.name, v.extra_price, v.is_default, v.display_order, v.is_active
FROM (VALUES
  ROW(904001, 903001, 'HOT', 0, TRUE, 1, TRUE),
  ROW(904002, 903001, 'ICE', 500, FALSE, 2, TRUE),
  ROW(904003, 903002, '레귤러', 0, TRUE, 1, TRUE),
  ROW(904004, 903002, '라지', 1000, FALSE, 2, TRUE),
  ROW(904005, 903003, '1샷', 500, FALSE, 1, TRUE),
  ROW(904006, 903003, '2샷', 1000, FALSE, 2, TRUE),
  ROW(904007, 903004, '연하게', 0, FALSE, 1, TRUE),
  ROW(904008, 903005, 'HOT', 0, TRUE, 1, TRUE),
  ROW(904009, 903005, 'ICE', 500, FALSE, 2, TRUE),
  ROW(904010, 903006, '레귤러', 0, TRUE, 1, TRUE),
  ROW(904011, 903006, '라지', 1000, FALSE, 2, TRUE),
  ROW(904012, 903007, '바닐라', 500, FALSE, 1, TRUE),
  ROW(904013, 903007, '헤이즐넛', 500, FALSE, 2, TRUE),
  -- 판매 중단 옵션
  ROW(904014, 903007, '카라멜', 500, FALSE, 3, FALSE),
  ROW(904015, 903008, 'ICE', 0, TRUE, 1, TRUE),
  ROW(904016, 903009, 'HOT', 0, TRUE, 1, TRUE),
  ROW(904017, 903009, 'ICE', 500, FALSE, 2, TRUE),
  ROW(904018, 903010, '휘핑', 0, FALSE, 1, TRUE),
  ROW(904019, 903010, '초코칩', 600, FALSE, 2, TRUE),
  ROW(904020, 903011, '덜 달게', 0, FALSE, 1, TRUE),
  ROW(904021, 903011, '더 달게', 0, FALSE, 2, TRUE),
  ROW(904022, 903012, 'HOT', 0, TRUE, 1, TRUE),
  ROW(904023, 903012, 'ICE', 500, FALSE, 2, TRUE),
  ROW(904031, 903021, 'Small', 0, TRUE, 1, TRUE),
  ROW(904032, 903021, 'Medium', 500, FALSE, 2, TRUE),
  ROW(904033, 903021, 'Large', 1000, FALSE, 3, TRUE),
  ROW(904034, 903022, 'HOT', 0, TRUE, 1, TRUE),
  ROW(904035, 903022, 'ICE', 0, FALSE, 2, TRUE),
  ROW(904036, 903023, '1샷', 600, FALSE, 1, TRUE),
  ROW(904037, 903024, '텀블러 사용', 0, FALSE, 1, TRUE),
  ROW(904038, 903025, 'Small', 0, TRUE, 1, TRUE),
  ROW(904039, 903025, 'Medium', 500, FALSE, 2, TRUE),
  ROW(904040, 903025, 'Large', 1000, FALSE, 3, TRUE),
  ROW(904041, 903026, '일반 우유', 0, TRUE, 1, TRUE),
  ROW(904042, 903026, '저지방 우유', 0, FALSE, 2, TRUE),
  ROW(904043, 903026, '오트 우유', 600, FALSE, 3, TRUE),
  ROW(904044, 903027, 'Small', 0, TRUE, 1, TRUE),
  ROW(904045, 903027, 'Medium', 500, FALSE, 2, TRUE),
  ROW(904046, 903027, 'Large', 1000, FALSE, 3, TRUE),
  ROW(904047, 903028, '휘핑 많이', 0, FALSE, 1, TRUE),
  ROW(904048, 903028, '휘핑 빼기', 0, FALSE, 2, TRUE)
) AS v (id, group_id, name, extra_price, is_default, display_order, is_active)
WHERE NOT EXISTS (
  SELECT 1 FROM menu_option t
  WHERE t.id = v.id AND t.group_id = v.group_id AND t.name = v.name AND t.extra_price = v.extra_price
    AND t.is_default = v.is_default AND t.display_order = v.display_order AND t.is_active = v.is_active);

COMMIT;
