-- Task 9-1. 결제 필수 모집의 테스트 결제·환불·모의 정산(결제 정책, 설계서 6장).
-- 버전 번호는 main 병합 직전에 최신 main의 최대 번호 + 1로 확정한다(설계서 6.4). 병합된 마이그레이션은 수정하지 않는다.

-- 결제 필수 여부는 생성 시점 설정으로 고정한다. 기존 행은 FALSE이며 기존 동작을 그대로 따른다(D3).
ALTER TABLE recruitment
  ADD COLUMN payment_required BOOLEAN NOT NULL DEFAULT FALSE AFTER max_quantity;

-- 결제 시도. 결제창을 열 때마다 한 행이다. 참여 행은 철회 시 지워지므로(P3) participation이 아니라
-- (recruitment_id, member_id)로 연결한다. active_member_id는 승인 처리 중이거나 환불 완료 전의 결제에만 값이 있어
-- 모집·회원당 유효 결제 하나를 보장한다. 환불 "완료" 금액 기준이라 취소 완료가 확인된 뒤에만 풀린다(D5).
CREATE TABLE payment (
  id                       BIGINT       NOT NULL AUTO_INCREMENT,
  recruitment_id           BIGINT       NOT NULL,
  member_id                BIGINT       NOT NULL,
  order_id                 VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  provider                 VARCHAR(8)   CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  amount                   INT          NOT NULL,
  order_fingerprint        BINARY(32)   NOT NULL,
  status                   VARCHAR(12)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  payment_key              VARCHAR(200) CHARACTER SET ascii COLLATE ascii_bin NULL,
  confirm_idempotency_key  BINARY(16)   NOT NULL,
  method                   VARCHAR(20)  NULL,
  partial_cancelable       BOOLEAN      NULL,
  failure_code             VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  refund_reserved_amount   INT          NOT NULL DEFAULT 0,
  refunded_amount          INT          NOT NULL DEFAULT 0,
  active_member_id         BIGINT GENERATED ALWAYS AS (
    CASE WHEN status = 'CONFIRMING'
           OR (status = 'PAID' AND refunded_amount < amount)
         THEN member_id ELSE NULL END) STORED,
  confirm_started_at       DATETIME(6)  NULL,
  approved_at              DATETIME(6)  NULL,
  failed_at                DATETIME(6)  NULL,
  created_at               DATETIME(6)  NOT NULL,
  updated_at               DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_payment_order_id (order_id),
  UNIQUE KEY uk_payment_payment_key (payment_key),
  UNIQUE KEY uk_payment_confirm_idempotency (confirm_idempotency_key),
  UNIQUE KEY uk_payment_active (recruitment_id, active_member_id),
  KEY idx_payment_recruitment_status (recruitment_id, status),
  KEY idx_payment_member (member_id),
  CONSTRAINT fk_payment_recruitment FOREIGN KEY (recruitment_id)
    REFERENCES recruitment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_payment_member FOREIGN KEY (member_id)
    REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_payment_provider CHECK (provider IN ('TOSS', 'FAKE')),
  CONSTRAINT ck_payment_status CHECK (status IN ('READY', 'CONFIRMING', 'PAID', 'FAILED')),
  -- 카드 최소 결제 금액 100원(토스페이먼츠), 상한은 요청 금액과 같다(D15, G9).
  CONSTRAINT ck_payment_amount CHECK (amount BETWEEN 100 AND 1000000),
  CONSTRAINT ck_payment_refund CHECK (refunded_amount >= 0
    AND refunded_amount <= refund_reserved_amount AND refund_reserved_amount <= amount),
  CONSTRAINT ck_payment_refund_paid CHECK (refund_reserved_amount = 0 OR status = 'PAID'),
  CONSTRAINT ck_payment_state CHECK (
       (status = 'READY'      AND payment_key IS NULL AND confirm_started_at IS NULL
                              AND approved_at IS NULL AND failed_at IS NULL)
    OR (status = 'CONFIRMING' AND payment_key IS NOT NULL AND confirm_started_at IS NOT NULL
                              AND approved_at IS NULL AND failed_at IS NULL)
    OR (status = 'PAID'       AND payment_key IS NOT NULL AND approved_at IS NOT NULL
                              AND partial_cancelable IS NOT NULL AND failed_at IS NULL)
    OR (status = 'FAILED'     AND approved_at IS NULL AND failed_at IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 환불 거래. 토스 취소 요청 하나와 대응하며 행마다 고정 멱등키를 쓴다.
-- PENDING과 DONE 금액은 payment.refund_reserved_amount에, DONE 금액은 payment.refunded_amount에 합산한다.
-- 같은 사유의 진행 중·완료 환불은 결제당 하나다(active_reason_type). 확정 실패(FAILED)한 사유는 새 행으로 다시 요청할 수 있다.
-- 결과 미확정(PENDING)은 새 행을 만들지 않고 같은 행의 멱등키로 재요청하므로 이중 환불이 생기지 않는다.
CREATE TABLE payment_cancel (
  id                BIGINT       NOT NULL AUTO_INCREMENT,
  payment_id        BIGINT       NOT NULL,
  reason_type       VARCHAR(24)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  amount            INT          NOT NULL,
  idempotency_key   BINARY(16)   NOT NULL,
  status            VARCHAR(8)   CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  attempts          INT UNSIGNED NOT NULL DEFAULT 0,
  last_error_code   VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  transaction_key   VARCHAR(64)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  canceled_at       DATETIME(6)  NULL,
  active_reason_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS (
    CASE WHEN status IN ('PENDING', 'DONE') THEN reason_type ELSE NULL END) STORED,
  created_at        DATETIME(6)  NOT NULL,
  updated_at        DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_payment_cancel_reason (payment_id, active_reason_type),
  UNIQUE KEY uk_payment_cancel_idempotency (idempotency_key),
  UNIQUE KEY uk_payment_cancel_transaction (transaction_key),
  KEY idx_payment_cancel_status (status),
  CONSTRAINT fk_payment_cancel_payment FOREIGN KEY (payment_id)
    REFERENCES payment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_payment_cancel_reason CHECK (reason_type IN
    ('RECRUITMENT_CANCELLED', 'PURCHASE_ADJUSTMENT', 'PARTICIPANT_CANCELLED')),
  -- 차액 환불은 100원 미만일 수 있다(PoC: 50원 부분 취소 성공).
  CONSTRAINT ck_payment_cancel_amount CHECK (amount BETWEEN 1 AND 1000000),
  CONSTRAINT ck_payment_cancel_status CHECK (status IN ('PENDING', 'DONE', 'FAILED')),
  CONSTRAINT ck_payment_cancel_state CHECK (
       (status = 'PENDING' AND transaction_key IS NULL AND canceled_at IS NULL)
    OR (status = 'DONE'    AND transaction_key IS NOT NULL AND canceled_at IS NOT NULL)
    OR (status = 'FAILED'  AND canceled_at IS NULL AND last_error_code IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 모의 정산 몫. 구매 확정 시 요청 금액이 있는 결제 참여자마다 하나다. 실제 지급은 하지 않는다.
-- 모집은 결제에서 도출한다(payment.recruitment_id). 모집 컬럼을 따로 두지 않아 결제와 다른 모집에 연결될 수 없다.
-- 수령 확인과 필요한 환불(결제 금액 − 정산 금액)의 완료가 모두 있어야 RELEASED가 된다(D20).
-- 환불 완료 여부처럼 행을 넘는 조건은 CHECK로 표현할 수 없어 도메인(Settlement)과 서비스가 보장한다.
CREATE TABLE settlement (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  payment_id       BIGINT       NOT NULL,
  amount           INT          NOT NULL,
  status           VARCHAR(10)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  hold_reason      VARCHAR(20)  CHARACTER SET ascii COLLATE ascii_bin NULL,
  issue_reason     VARCHAR(100) NULL,
  received_at      DATETIME(6)  NULL,
  held_at          DATETIME(6)  NULL,
  released_at      DATETIME(6)  NULL,
  created_at       DATETIME(6)  NOT NULL,
  updated_at       DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_settlement_payment (payment_id),
  CONSTRAINT fk_settlement_payment FOREIGN KEY (payment_id)
    REFERENCES payment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_settlement_status CHECK (status IN ('WAITING', 'ON_HOLD', 'RELEASED')),
  CONSTRAINT ck_settlement_hold_reason CHECK (hold_reason IS NULL
    OR hold_reason IN ('NON_RECEIPT', 'REFUND_INCOMPLETE')),
  -- 정산 몫은 요청 금액과 같으므로 100원 미만일 수 있다.
  CONSTRAINT ck_settlement_amount CHECK (amount BETWEEN 1 AND 1000000),
  -- CHECK는 UNKNOWN(NULL 비교)이면 통과하므로 hold_reason의 NULL 여부를 먼저 명시한다.
  CONSTRAINT ck_settlement_state CHECK (
       (status = 'WAITING'  AND hold_reason IS NULL AND released_at IS NULL)
    OR (status = 'ON_HOLD'  AND hold_reason IS NOT NULL AND held_at IS NOT NULL AND released_at IS NULL
        AND (hold_reason = 'REFUND_INCOMPLETE' OR issue_reason IS NOT NULL))
    OR (status = 'RELEASED' AND hold_reason IS NULL AND received_at IS NOT NULL
                            AND released_at IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
