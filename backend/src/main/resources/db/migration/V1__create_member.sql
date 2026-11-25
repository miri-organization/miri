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
