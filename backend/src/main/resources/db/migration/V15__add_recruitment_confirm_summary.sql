-- Task 8-5b. 구매 확정 요약(Task 8-2 계약서 §1 "8-5의 기존 recruitment 보강").
-- 확정 전에는 둘 다 NULL, 확정 시 둘 다 설정한다. AI 활용 확정만 AI_ASSISTED + USED다.
-- 상태와 묶은 CHECK는 두지 않는다. 확정 요약은 확정 트랜잭션이 설정하고, 상태 전이는 기존 V4·V6 CHECK가 지킨다.

ALTER TABLE recruitment
  ADD COLUMN confirm_path   VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER confirmed_at,
  ADD COLUMN analysis_usage VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER confirm_path;

-- 기존 확정·완료 건은 수동 확정이다. 영수증 슬롯이 없으면 NO_RECEIPT, 등록 이력이 있으면 NOT_USED(계약서의 두 값 정의).
UPDATE recruitment r
SET r.confirm_path = 'MANUAL',
    r.analysis_usage = CASE
      WHEN EXISTS (SELECT 1 FROM receipt rc WHERE rc.recruitment_id = r.id) THEN 'NOT_USED'
      ELSE 'NO_RECEIPT'
    END
WHERE r.status IN ('PURCHASE_CONFIRMED', 'COMPLETED');

-- 한쪽만 NULL이면 비교가 UNKNOWN이 되어 CHECK를 통과하므로 NOT NULL을 명시한다.
ALTER TABLE recruitment
  ADD CONSTRAINT ck_recruitment_confirm_summary CHECK (
    (confirm_path IS NULL AND analysis_usage IS NULL)
    OR (confirm_path IS NOT NULL AND analysis_usage IS NOT NULL AND (
      (confirm_path = 'MANUAL' AND analysis_usage IN ('NO_RECEIPT', 'NOT_USED'))
      OR (confirm_path = 'AI_ASSISTED' AND analysis_usage = 'USED'))));
