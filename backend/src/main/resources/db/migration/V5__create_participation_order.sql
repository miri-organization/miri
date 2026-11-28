-- 참여와 주문. 참여는 주문서를 겸하며 품목이 1개 이상일 때만 존재한다(철회하면 행을 지운다).
-- 구매 결과(actual_quantity, shortage_reason)와 요청 금액(requested_amount, amount_recheck_required)은
-- 구매 Task에서 ALTER TABLE로 추가한다(P6).

CREATE TABLE participation (
  id             BIGINT      NOT NULL AUTO_INCREMENT,
  recruitment_id BIGINT      NOT NULL,
  member_id      BIGINT      NOT NULL,
  created_at     DATETIME(6) NOT NULL,
  updated_at     DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_participation_recruitment_member UNIQUE (recruitment_id, member_id),
  KEY idx_participation_member (member_id),
  CONSTRAINT fk_participation_recruitment
    FOREIGN KEY (recruitment_id) REFERENCES recruitment (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_participation_member
    FOREIGN KEY (member_id) REFERENCES member (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 메뉴명과 가격은 주문 시점의 스냅샷이다. unit_price는 base_price와 옵션 extra_price의 합을 저장한 통제된 중복이다.
CREATE TABLE order_item (
  id               BIGINT      NOT NULL AUTO_INCREMENT,
  participation_id BIGINT      NOT NULL,
  menu_id          BIGINT      NOT NULL,
  menu_name        VARCHAR(60) NOT NULL,
  base_price       INT         NOT NULL,
  unit_price       INT         NOT NULL,
  quantity         INT         NOT NULL,
  created_at       DATETIME(6) NOT NULL,
  updated_at       DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order_item_participation (participation_id),
  KEY idx_order_item_menu (menu_id),
  CONSTRAINT fk_order_item_participation
    FOREIGN KEY (participation_id) REFERENCES participation (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_order_item_menu
    FOREIGN KEY (menu_id) REFERENCES menu (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_order_item_quantity CHECK (quantity >= 1),
  CONSTRAINT ck_order_item_price CHECK (base_price >= 0 AND unit_price >= base_price)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 한 품목에서 같은 옵션을 두 번 고를 수 없다(PK).
CREATE TABLE order_item_option (
  order_item_id  BIGINT      NOT NULL,
  menu_option_id BIGINT      NOT NULL,
  group_name     VARCHAR(40) NOT NULL,
  option_name    VARCHAR(40) NOT NULL,
  extra_price    INT         NOT NULL,
  PRIMARY KEY (order_item_id, menu_option_id),
  KEY idx_order_item_option_menu_option (menu_option_id),
  CONSTRAINT fk_order_item_option_order_item
    FOREIGN KEY (order_item_id) REFERENCES order_item (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_order_item_option_menu_option
    FOREIGN KEY (menu_option_id) REFERENCES menu_option (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_order_item_option_extra_price CHECK (extra_price >= 0)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
