-- Task 10-1. 기여 포인트 계정과 원장(feedback-improvement-design §3.1, §5, §7, §8).
-- V10·V11은 Task 8 영수증 분석 몫으로 예약돼 있다. 실제 번호는 main 통합 직전에 다시 확인하며, 적용된 마이그레이션은 수정하지 않는다.

-- 회원별 포인트 계정. 저장 잔액(available_points)은 이 계정 원장 delta의 합계다.
-- 이 행이 포인트 쓰기 전체의 잠금이다. 계정 행은 초기 지급(WELCOME) 원장과 같은 트랜잭션에서만 만든다.
CREATE TABLE point_account (
  member_id         BIGINT      NOT NULL,
  available_points  BIGINT      NOT NULL,
  created_at        DATETIME(6) NOT NULL,
  updated_at        DATETIME(6) NOT NULL,
  PRIMARY KEY (member_id),
  CONSTRAINT fk_point_account_member FOREIGN KEY (member_id)
    REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_point_account_available CHECK (available_points >= 0)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 포인트 원장. INSERT 전용이다(애플리케이션은 수정·삭제하지 않는다).
--   WELCOME  WELCOME:<memberId>      +5  최초 계정 처리
--   RESERVE  RESERVE:<participationId> -1  결제 필수 모집의 비담당 신규 참여. 모집·참여 ID와 7일 뒤 만료 시각을 가진다
--   CAPTURE  RESOLVE:<reserveId>      0  원본 예약의 A7 최초 수령 확정
--   RETURN   RESOLVE:<reserveId>     +1  원본 예약의 반환(철회·모집 취소·미결제 제외·미구매·0원·만료)
--   EARN     EARN:<reserveId>        +1  같은 트랜잭션에서 확정한 원본 예약의 담당자 적립
-- CAPTURE와 RETURN은 같은 작업 키를 써서 한 예약에 둘 중 하나만 생긴다. EARN은 예약당 하나다.
-- 참여 FK를 두지 않아 철회로 참여 행이 지워져도 원장과 키가 남는다. 종료·적립 행은 원본 예약 FK로 모집 맥락을 찾는다.
CREATE TABLE point_ledger (
  id                 BIGINT      NOT NULL AUTO_INCREMENT,
  account_member_id  BIGINT      NOT NULL,
  operation_key      VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  kind               VARCHAR(8)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  delta              BIGINT      NOT NULL,
  source_reserve_id  BIGINT      NULL,
  recruitment_id     BIGINT      NULL,
  participation_id   BIGINT      NULL,
  expires_at         DATETIME(6) NULL,
  reason             VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
  created_at         DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_point_ledger_operation (operation_key),
  -- 회원별 원장·만료 예약 조회와 쓰기 경로의 계정 범위 잠금 조회. 종류 이름순으로 WELCOME이 계정 범위의 마지막이다.
  KEY idx_point_ledger_account_expiry (account_member_id, kind, expires_at, id),
  -- 모집 취소·구매 단계에서 그 모집의 예약을 찾는다.
  KEY idx_point_ledger_recruitment (recruitment_id, kind),
  KEY idx_point_ledger_source (source_reserve_id),
  CONSTRAINT fk_point_ledger_account FOREIGN KEY (account_member_id)
    REFERENCES point_account (member_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_point_ledger_source FOREIGN KEY (source_reserve_id)
    REFERENCES point_ledger (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_point_ledger_recruitment FOREIGN KEY (recruitment_id)
    REFERENCES recruitment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_point_ledger_kind CHECK (kind IN ('WELCOME', 'RESERVE', 'CAPTURE', 'RETURN', 'EARN')),
  CONSTRAINT ck_point_ledger_reason CHECK (reason IS NULL OR reason IN
    ('WITHDRAWN', 'RECRUITMENT_CANCELLED', 'UNPAID_EXCLUDED', 'NOT_PURCHASED', 'ZERO_AMOUNT', 'EXPIRED')),
  -- 종류별 부호·원본 연결·작업 키. CHECK는 UNKNOWN(NULL 비교)이면 통과하므로 NULL 여부를 먼저 명시한다.
  CONSTRAINT ck_point_ledger_shape CHECK (
       (kind = 'WELCOME' AND delta = 5 AND source_reserve_id IS NULL AND recruitment_id IS NULL
        AND participation_id IS NULL AND expires_at IS NULL AND reason IS NULL
        AND operation_key = CONCAT('WELCOME:', account_member_id))
    OR (kind = 'RESERVE' AND delta = -1 AND source_reserve_id IS NULL AND recruitment_id IS NOT NULL
        AND participation_id IS NOT NULL AND expires_at IS NOT NULL AND reason IS NULL
        AND operation_key = CONCAT('RESERVE:', participation_id))
    OR (kind = 'CAPTURE' AND delta = 0 AND source_reserve_id IS NOT NULL AND recruitment_id IS NULL
        AND participation_id IS NULL AND expires_at IS NULL AND reason IS NULL
        AND operation_key = CONCAT('RESOLVE:', source_reserve_id))
    OR (kind = 'RETURN' AND delta = 1 AND source_reserve_id IS NOT NULL AND recruitment_id IS NULL
        AND participation_id IS NULL AND expires_at IS NULL AND reason IS NOT NULL
        AND operation_key = CONCAT('RESOLVE:', source_reserve_id))
    OR (kind = 'EARN' AND delta = 1 AND source_reserve_id IS NOT NULL AND recruitment_id IS NULL
        AND participation_id IS NULL AND expires_at IS NULL AND reason IS NULL
        AND operation_key = CONCAT('EARN:', source_reserve_id)))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
