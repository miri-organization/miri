-- Task 8-3. 현재 리비전은 이미지 행의 생성 컬럼으로 식별한다.
CREATE TABLE receipt (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  recruitment_id BIGINT       NOT NULL,
  last_revision  INT UNSIGNED NOT NULL DEFAULT 0,
  created_at     DATETIME(6)  NOT NULL,
  updated_at     DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_receipt_recruitment (recruitment_id),
  CONSTRAINT fk_receipt_recruitment FOREIGN KEY (recruitment_id)
    REFERENCES recruitment (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE receipt_image (
  receipt_id          BIGINT            NOT NULL,
  revision            INT UNSIGNED      NOT NULL,
  is_current          TINYINT UNSIGNED  NOT NULL,
  current_receipt_id  BIGINT GENERATED ALWAYS AS (
    CASE WHEN is_current = 1 THEN receipt_id ELSE NULL END
  ) STORED,
  storage_key         BINARY(16)        NULL,
  content_type        VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  byte_size           INT UNSIGNED      NOT NULL,
  width               INT UNSIGNED      NOT NULL,
  height              INT UNSIGNED      NOT NULL,
  upload_request_key  BINARY(16)        NULL,
  upload_request_hash BINARY(32)        NULL,
  uploaded_at         DATETIME(6)       NOT NULL,
  file_expires_at     DATETIME(6)       NOT NULL,
  detail_expires_at   DATETIME(6)       NOT NULL,
  next_delete_at      DATETIME(6)       NULL,
  file_deleted_at     DATETIME(6)       NULL,
  delete_attempts     INT UNSIGNED      NOT NULL DEFAULT 0,
  PRIMARY KEY (receipt_id, revision),
  UNIQUE KEY uk_receipt_image_current (current_receipt_id),
  UNIQUE KEY uk_receipt_image_storage (storage_key),
  UNIQUE KEY uk_receipt_image_upload (receipt_id, upload_request_key),
  KEY idx_receipt_image_delete (next_delete_at, receipt_id, revision),
  KEY idx_receipt_image_detail_expiry (detail_expires_at, receipt_id, revision),
  CONSTRAINT fk_receipt_image_receipt FOREIGN KEY (receipt_id)
    REFERENCES receipt (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_receipt_image_current CHECK (is_current IN (0, 1)),
  CONSTRAINT ck_receipt_image_type CHECK (
    CAST(content_type AS BINARY) IN (_binary'image/jpeg', _binary'image/png')),
  CONSTRAINT ck_receipt_image_bytes CHECK (byte_size BETWEEN 1 AND 5242880),
  CONSTRAINT ck_receipt_image_dimensions CHECK (width BETWEEN 128 AND 6000
    AND height BETWEEN 64 AND 6000 AND width * height <= 12000000),
  CONSTRAINT ck_receipt_image_expiration CHECK (uploaded_at <= file_expires_at
    AND file_expires_at <= detail_expires_at),
  CONSTRAINT ck_receipt_image_upload_pair CHECK (
    (upload_request_key IS NULL AND upload_request_hash IS NULL)
    OR (upload_request_key IS NOT NULL AND upload_request_hash IS NOT NULL)),
  CONSTRAINT ck_receipt_image_file_state CHECK (
    (storage_key IS NOT NULL AND file_deleted_at IS NULL)
    OR (storage_key IS NULL AND file_deleted_at IS NOT NULL AND next_delete_at IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
