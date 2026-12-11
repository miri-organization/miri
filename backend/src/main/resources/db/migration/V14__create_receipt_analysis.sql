-- Task 8-5a. 영수증 분석 시도, 비교 항목, 분석 줄(Task 8-2 계약서 §1).
-- V9는 Task 9 결제가 쓴다. 이 브랜치 단독으로는 V8 다음에 적용되며, V9 통합 후 빈 DB와 기존 DB 업그레이드를 다시 검증한다.
-- 상태·코드 문자열은 ascii_bin으로 대소문자까지 구분한다. JSON 서브필드와 테이블 간 상태는 서비스에서 검증한다.

CREATE TABLE receipt_analysis (
  id                  BIGINT            NOT NULL AUTO_INCREMENT,
  receipt_id          BIGINT            NOT NULL,
  receipt_revision    INT UNSIGNED      NOT NULL,
  request_key         BINARY(16)        NOT NULL,
  status              VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  active_receipt_id   BIGINT GENERATED ALWAYS AS (
    CASE WHEN status IN ('PENDING', 'RUNNING') THEN receipt_id ELSE NULL END
  ) STORED,
  analyzer_mode       VARCHAR(8)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  dispatch_state      VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  claim_token         BINARY(16)        NULL,
  requested_at        DATETIME(6)       NOT NULL,
  started_at          DATETIME(6)       NULL,
  lease_until         DATETIME(6)       NULL,
  dispatch_started_at DATETIME(6)       NULL,
  finished_at         DATETIME(6)       NULL,
  failure_code        VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
  invalidation_code   VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
  schema_version      SMALLINT UNSIGNED NOT NULL,
  prompt_version      VARCHAR(32)       NOT NULL,
  matcher_version     VARCHAR(32)       NOT NULL,
  coverage            VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NULL,
  comparison_version  INT UNSIGNED      NULL,
  edit_version        INT UNSIGNED      NULL,
  used_at             DATETIME(6)       NULL,
  detail_purged_at    DATETIME(6)       NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_receipt_analysis_request (receipt_id, request_key),
  UNIQUE KEY uk_receipt_analysis_active (active_receipt_id),
  KEY idx_receipt_analysis_revision (receipt_id, receipt_revision, id),
  KEY idx_receipt_analysis_status_requested (status, requested_at, id),
  KEY idx_receipt_analysis_status_lease (status, lease_until, id),
  KEY idx_receipt_analysis_dispatch_lease (dispatch_state, lease_until, id),
  KEY idx_receipt_analysis_accounting (receipt_id, analyzer_mode, dispatch_state, status),
  CONSTRAINT fk_receipt_analysis_image FOREIGN KEY (receipt_id, receipt_revision)
    REFERENCES receipt_image (receipt_id, revision) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_receipt_analysis_status CHECK (
    status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'INVALIDATED')),
  CONSTRAINT ck_receipt_analysis_mode CHECK (analyzer_mode IN ('FAKE', 'EXTERNAL')),
  CONSTRAINT ck_receipt_analysis_dispatch CHECK (
    dispatch_state IN ('NOT_SENT', 'DISPATCHING', 'SENT', 'UNCERTAIN')),
  CONSTRAINT ck_receipt_analysis_schema CHECK (schema_version >= 1),
  CONSTRAINT ck_receipt_analysis_fake CHECK (analyzer_mode <> 'FAKE' OR dispatch_state = 'NOT_SENT'),
  -- 선점 정보 세 값은 함께 설정한다.
  CONSTRAINT ck_receipt_analysis_claim CHECK (
    (claim_token IS NULL AND started_at IS NULL AND lease_until IS NULL)
    OR (claim_token IS NOT NULL AND started_at IS NOT NULL AND lease_until IS NOT NULL
      AND lease_until > started_at)),
  CONSTRAINT ck_receipt_analysis_pending CHECK (
    status <> 'PENDING' OR (claim_token IS NULL AND dispatch_state = 'NOT_SENT')),
  CONSTRAINT ck_receipt_analysis_claimed CHECK (
    status NOT IN ('RUNNING', 'SUCCEEDED') OR claim_token IS NOT NULL),
  CONSTRAINT ck_receipt_analysis_dispatch_claimed CHECK (
    dispatch_state = 'NOT_SENT' OR (dispatch_started_at IS NOT NULL AND claim_token IS NOT NULL)),
  CONSTRAINT ck_receipt_analysis_finished CHECK (
    (status IN ('PENDING', 'RUNNING') AND finished_at IS NULL)
    OR (status IN ('SUCCEEDED', 'FAILED', 'INVALIDATED') AND finished_at IS NOT NULL)),
  CONSTRAINT ck_receipt_analysis_failure CHECK (
    (status = 'FAILED' AND failure_code IS NOT NULL) OR (status <> 'FAILED' AND failure_code IS NULL)),
  CONSTRAINT ck_receipt_analysis_invalidation CHECK (
    (status = 'INVALIDATED' AND invalidation_code IS NOT NULL
      AND invalidation_code IN ('REPLACED', 'PURCHASE_ENDED', 'IMAGE_EXPIRED'))
    OR (status <> 'INVALIDATED' AND invalidation_code IS NULL)),
  CONSTRAINT ck_receipt_analysis_used CHECK (used_at IS NULL OR status = 'SUCCEEDED'),
  CONSTRAINT ck_receipt_analysis_purged CHECK (detail_purged_at IS NULL OR status = 'SUCCEEDED'),
  -- 상세가 남은 성공 시도만 판독 범위와 두 버전을 가진다.
  CONSTRAINT ck_receipt_analysis_detail CHECK (
    (status = 'SUCCEEDED' AND detail_purged_at IS NULL
      AND coverage IS NOT NULL AND coverage IN ('COMPLETE', 'PARTIAL')
      AND comparison_version IS NOT NULL AND edit_version IS NOT NULL
      AND edit_version >= comparison_version)
    OR (NOT (status = 'SUCCEEDED' AND detail_purged_at IS NULL)
      AND coverage IS NULL AND comparison_version IS NULL AND edit_version IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- INITIAL은 분석 성공 시 한 번 저장하고 바꾸지 않는다. CURRENT는 담당자 수정(8-5b) 때 통째로 다시 쓴다.
CREATE TABLE comparison_item (
  analysis_id      BIGINT          NOT NULL,
  snapshot_slot    ENUM('INITIAL', 'CURRENT') CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  target_key       BINARY(32)      NOT NULL,
  kind             VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  menu_id          BIGINT          NOT NULL,
  option_ids       JSON            NOT NULL,
  menu_name        VARCHAR(60)     NOT NULL,
  option_labels    JSON            NOT NULL,
  ordered_quantity BIGINT UNSIGNED NOT NULL,
  known_quantity   BIGINT UNSIGNED NOT NULL,
  receipt_quantity BIGINT UNSIGNED NULL,
  result           VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  review           JSON            NULL,
  reviewed_at      DATETIME(6)     NULL,
  PRIMARY KEY (analysis_id, snapshot_slot, target_key),
  KEY idx_comparison_item_menu (menu_id),
  CONSTRAINT fk_comparison_item_analysis FOREIGN KEY (analysis_id)
    REFERENCES receipt_analysis (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_comparison_item_menu FOREIGN KEY (menu_id)
    REFERENCES menu (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_comparison_item_kind CHECK (
    (kind = 'ORDERED' AND ordered_quantity >= 1) OR (kind = 'EXTRA' AND ordered_quantity = 0)),
  CONSTRAINT ck_comparison_item_receipt CHECK (receipt_quantity IS NULL OR receipt_quantity = known_quantity),
  CONSTRAINT ck_comparison_item_result CHECK (
    (result = 'MATCH' AND kind = 'ORDERED' AND receipt_quantity IS NOT NULL
      AND receipt_quantity = ordered_quantity)
    OR (result = 'MISMATCH' AND (known_quantity > ordered_quantity
      OR (receipt_quantity IS NOT NULL AND receipt_quantity <> ordered_quantity)))
    OR (result = 'UNKNOWN' AND receipt_quantity IS NULL AND known_quantity <= ordered_quantity)),
  CONSTRAINT ck_comparison_item_review CHECK ((review IS NULL) = (reviewed_at IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 연결 키는 같은 분석·같은 슬롯의 비교 항목만 참조한다. NULL이면 FK 검사를 하지 않는다(미연결 줄).
CREATE TABLE analysis_line (
  analysis_id          BIGINT            NOT NULL,
  snapshot_slot        ENUM('INITIAL', 'CURRENT') CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  line_no              SMALLINT UNSIGNED NOT NULL,
  kind                 VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  source               VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  raw_text             VARCHAR(500)      NULL,
  raw_item_name        VARCHAR(160)      NULL,
  normalized_menu_name VARCHAR(160)      NULL,
  temperature          VARCHAR(3) CHARACTER SET ascii COLLATE ascii_bin NULL,
  size_label           VARCHAR(160)      NULL,
  options              JSON              NULL,
  issues               JSON              NOT NULL,
  quantity             INT UNSIGNED      NULL,
  match_status         VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  target_key           BINARY(32)        NULL,
  candidate_scope      VARCHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  candidate_keys       JSON              NOT NULL,
  review               JSON              NULL,
  reviewed_at          DATETIME(6)       NULL,
  PRIMARY KEY (analysis_id, snapshot_slot, line_no),
  KEY idx_analysis_line_target (analysis_id, snapshot_slot, target_key),
  CONSTRAINT fk_analysis_line_analysis FOREIGN KEY (analysis_id)
    REFERENCES receipt_analysis (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_analysis_line_item FOREIGN KEY (analysis_id, snapshot_slot, target_key)
    REFERENCES comparison_item (analysis_id, snapshot_slot, target_key) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_analysis_line_no CHECK (line_no BETWEEN 1 AND 101),
  CONSTRAINT ck_analysis_line_kind CHECK (kind IN ('ITEM', 'UNASSIGNED_OPTION', 'UNREADABLE_REGION')),
  CONSTRAINT ck_analysis_line_source CHECK (source IN ('MODEL', 'HOST', 'SYSTEM')),
  CONSTRAINT ck_analysis_line_status CHECK (match_status IN ('MATCHED', 'UNRESOLVED', 'EXCLUDED')),
  CONSTRAINT ck_analysis_line_scope CHECK (candidate_scope IN ('NONE', 'SUBSET', 'ALL')),
  CONSTRAINT ck_analysis_line_temperature CHECK (temperature IS NULL OR temperature IN ('HOT', 'ICE')),
  CONSTRAINT ck_analysis_line_quantity CHECK (quantity IS NULL OR quantity BETWEEN 1 AND 999),
  CONSTRAINT ck_analysis_line_review CHECK ((review IS NULL) = (reviewed_at IS NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
