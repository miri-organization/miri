-- Task 10-3. 일반 거래 신고(feedback-improvement-design §3.3, §4-07·08, §5, §6, §8.5).
-- V12(기여 포인트) 다음의 예정 번호다. Task 8 영수증 마이그레이션(V10·V11 예정)이 보류돼 있어 main 통합 순서에 따라
-- 아직 적용되지 않은 마이그레이션의 번호를 다시 정해야 할 수 있다. 적용된 마이그레이션은 수정하지 않는다.
--
-- 양수 정산 몫(settlement)이 생긴 거래의 담당자와 참여자 사이 신고를 접수만 한다. 접수는 정산·A8 미수령 신고·포인트·
-- 픽업 실적을 바꾸지 않는다. 정산 몫·신고자 방향당 한 건이며, 두 역할이 서로 신고하면 각각 한 건이다.
-- 피신고자가 그 거래의 상대방인지는 서비스가 모집 행 잠금 뒤 검증한다. 수정·삭제·심사 기능은 없다(INSERT 전용).
CREATE TABLE trade_report (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  settlement_id BIGINT      NOT NULL,
  reporter_id  BIGINT       NOT NULL,
  reported_id  BIGINT       NOT NULL,
  reason_code  VARCHAR(24)  CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  -- 앞뒤 공백을 제거한 1~300자 일반 텍스트. 줄바꿈·제어 문자 거부는 서비스가 한다.
  detail       VARCHAR(300) NOT NULL,
  created_at   DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_trade_report_settlement_reporter (settlement_id, reporter_id),
  KEY idx_trade_report_reporter (reporter_id),
  KEY idx_trade_report_reported (reported_id),
  CONSTRAINT fk_trade_report_settlement FOREIGN KEY (settlement_id)
    REFERENCES settlement (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_trade_report_reporter FOREIGN KEY (reporter_id)
    REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_trade_report_reported FOREIGN KEY (reported_id)
    REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT ck_trade_report_parties CHECK (reporter_id <> reported_id),
  CONSTRAINT ck_trade_report_reason CHECK (reason_code IN ('NO_SHOW', 'ORDER_MISMATCH', 'INAPPROPRIATE_CONDUCT', 'OTHER')),
  CONSTRAINT ck_trade_report_detail CHECK (CHAR_LENGTH(detail) BETWEEN 1 AND 300)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
