-- 구매. 기존 테이블에 컬럼을 추가한다(모집 정책 R10, 참여·주문 정책 P6). 모두 NULL이거나 기본값이 있어 기존 행에 적용된다.
-- 구매 결과(정상·일부·미구매), 자동 0원, "전달할 음료 없음"은 저장하지 않고 수량에서 계산한다(구매 정책 G3).
-- CHECK의 NULL 비교는 UNKNOWN이라 통과하므로 시각 순서는 앞선 시각이 있음을 함께 검사한다.

ALTER TABLE recruitment
  ADD COLUMN purchase_started_at DATETIME(6) NULL AFTER closed_at,
  ADD COLUMN confirmed_at        DATETIME(6) NULL AFTER purchase_started_at,
  ADD COLUMN completed_at        DATETIME(6) NULL AFTER confirmed_at,
  ADD CONSTRAINT ck_recruitment_purchase_times
    CHECK ((status IN ('OPEN', 'CLOSED')
            AND purchase_started_at IS NULL AND confirmed_at IS NULL AND completed_at IS NULL)
        OR (status = 'PURCHASING'
            AND purchase_started_at IS NOT NULL AND confirmed_at IS NULL AND completed_at IS NULL)
        OR (status = 'PURCHASE_CONFIRMED'
            AND purchase_started_at IS NOT NULL AND confirmed_at IS NOT NULL AND completed_at IS NULL)
        OR (status = 'COMPLETED'
            AND purchase_started_at IS NOT NULL AND confirmed_at IS NOT NULL AND completed_at IS NOT NULL)
        OR (status = 'CANCELLED' AND confirmed_at IS NULL AND completed_at IS NULL)),
  ADD CONSTRAINT ck_recruitment_purchase_time_order
    CHECK ((confirmed_at IS NULL OR (purchase_started_at IS NOT NULL AND confirmed_at >= purchase_started_at))
       AND (completed_at IS NULL OR (confirmed_at IS NOT NULL AND completed_at >= confirmed_at)));

-- 요청 금액은 담당자가 직접 입력한다(G2). NULL은 미입력이며 담당자는 항상 NULL이다(I7, 서비스가 보장).
ALTER TABLE participation
  ADD COLUMN requested_amount        INT     NULL AFTER member_id,
  ADD COLUMN amount_recheck_required BOOLEAN NOT NULL DEFAULT FALSE AFTER requested_amount,
  ADD CONSTRAINT ck_participation_requested_amount
    CHECK (requested_amount IS NULL OR (requested_amount >= 0 AND requested_amount <= 1000000)),
  ADD CONSTRAINT ck_participation_amount_recheck
    CHECK (amount_recheck_required = FALSE OR requested_amount IS NOT NULL);

-- 실제 구매 수량은 NULL(미확인)과 0(미구매)을 구분한다(PUR-18). 사유 누락은 확정 시점에 검사한다(논리 설계 4장).
ALTER TABLE order_item
  ADD COLUMN actual_quantity INT          NULL AFTER quantity,
  ADD COLUMN shortage_reason VARCHAR(100) NULL AFTER actual_quantity,
  ADD CONSTRAINT ck_order_item_actual_quantity
    CHECK (actual_quantity IS NULL OR (actual_quantity >= 0 AND actual_quantity <= quantity)),
  ADD CONSTRAINT ck_order_item_shortage_reason
    CHECK (shortage_reason IS NULL OR (actual_quantity IS NOT NULL AND actual_quantity < quantity));
