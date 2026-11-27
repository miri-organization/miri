-- 카페·메뉴 카탈로그. 애플리케이션은 조회만 하며 데이터는 운영자가 SQL로 등록한다.
-- 행을 삭제하지 않고 is_active로 판매 중단을 표현하므로 FK는 모두 RESTRICT다.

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
