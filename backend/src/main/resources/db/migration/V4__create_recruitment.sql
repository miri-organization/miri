-- 모집. 공지·구매 컬럼은 해당 Task에서 ALTER TABLE로 추가한다.
-- 시간 마감은 저장하지 않고 조회 시점의 논리 상태로 판정하므로 status가 OPEN이어도 마감되었을 수 있다.

CREATE TABLE recruitment (
  id                 BIGINT       NOT NULL AUTO_INCREMENT,
  host_id            BIGINT       NOT NULL,
  cafe_id            BIGINT       NOT NULL,
  title              VARCHAR(40)  NOT NULL,
  pickup_place       VARCHAR(60)  NOT NULL,
  deadline_at        DATETIME(6)  NOT NULL,
  expected_return_at DATETIME(6)  NOT NULL,
  max_quantity       INT          NOT NULL,
  ordered_quantity   INT          NOT NULL DEFAULT 0,
  status             VARCHAR(20)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
  cancel_reason      VARCHAR(200) NULL,
  closed_at          DATETIME(6)  NULL,
  cancelled_at       DATETIME(6)  NULL,
  created_at         DATETIME(6)  NOT NULL,
  updated_at         DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_recruitment_status_deadline (status, deadline_at),
  KEY idx_recruitment_host (host_id),
  KEY idx_recruitment_cafe (cafe_id),
  CONSTRAINT fk_recruitment_host
    FOREIGN KEY (host_id) REFERENCES member (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_recruitment_cafe
    FOREIGN KEY (cafe_id) REFERENCES cafe (id)
    ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_recruitment_status
    CHECK (status IN ('OPEN', 'CLOSED', 'PURCHASING', 'PURCHASE_CONFIRMED', 'COMPLETED', 'CANCELLED')),
  CONSTRAINT ck_recruitment_max_quantity
    CHECK (max_quantity >= 1),
  CONSTRAINT ck_recruitment_ordered_quantity
    CHECK (ordered_quantity >= 0 AND ordered_quantity <= max_quantity),
  CONSTRAINT ck_recruitment_closed_at
    CHECK ((status = 'OPEN' AND closed_at IS NULL)
        OR (status IN ('CLOSED', 'PURCHASING', 'PURCHASE_CONFIRMED', 'COMPLETED') AND closed_at IS NOT NULL)
        OR status = 'CANCELLED'),
  CONSTRAINT ck_recruitment_cancellation
    CHECK ((status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancel_reason IS NOT NULL)
        OR (status <> 'CANCELLED' AND cancelled_at IS NULL AND cancel_reason IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
