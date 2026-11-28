-- 담당자 공지. 모집글당 현재 공지 하나만 두고 마지막 등록·수정 시각을 함께 저장한다(NTC-05·06).
-- 기존 행은 둘 다 NULL이다. 공지 내용 규칙(1~500자, 줄바꿈 LF만)은 서버가 검증한다(공지·내 활동 정책 2장).

ALTER TABLE recruitment
  ADD COLUMN notice_body       VARCHAR(500) NULL AFTER cancelled_at,
  ADD COLUMN notice_updated_at DATETIME(6)  NULL AFTER notice_body,
  ADD CONSTRAINT ck_recruitment_notice
    CHECK ((notice_body IS NULL AND notice_updated_at IS NULL)
        OR (notice_body IS NOT NULL AND notice_updated_at IS NOT NULL));
