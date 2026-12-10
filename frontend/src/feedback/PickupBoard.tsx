/**
 * 픽업 정보 보드(Task 10-4). 기존 Task 7 상세 응답(픽업 장소, 예상 복귀 시각, 공지)만 쓰며 새 API·알림은 없다.
 *
 * - 담당자·참여자에게 상세 머리(진행 단계 바로 아래)에서 장소·예상 복귀·관계자 공지를 함께 보인다(설계 §3.3·§9).
 *   게스트·비참여 회원은 공지를 받지 못하므로 보드를 그리지 않는다.
 * - 공지는 수정 시각과 경과 시간을 함께 보인다. 담당자는 여기서 복귀 시각 변경(기존 PATCH)과 공지 편집으로 바로 간다.
 * - "새로 고침"은 상세를 다시 읽는다. 탭 복귀 때의 자동 재조회는 기존 그대로다.
 */
import type { RecruitmentDetail } from '../api/recruitments';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import { minutesLeft, whenSeoul } from '../domain/time';
import f from './feedback.module.css';

/** 담당자 공지 편집 영역의 id. 보드의 "공지 쓰기/수정"이 이 영역으로 이동한다 */
export const NOTICE_EDITOR_ID = 'notice-editor';

/** 예상 복귀까지 남은 시간: "약 40분 뒤", "약 1시간 20분 뒤". 지났으면 null */
function untilText(at: string, now: Date) {
  const min = minutesLeft(at, now);
  if (min <= 0) return null;
  if (min < 60) return `약 ${min}분 뒤`;
  const h = Math.floor(min / 60);
  const m = min % 60;
  return m ? `약 ${h}시간 ${m}분 뒤` : `약 ${h}시간 뒤`;
}

/** 공지 경과 시간: "방금", "12분 전", "3시간 전". 하루가 넘으면 null(날짜가 함께 보인다) */
function agoText(at: string, now: Date) {
  const min = Math.floor((now.getTime() - new Date(at).getTime()) / 60_000);
  if (min < 1) return '방금';
  if (min < 60) return `${min}분 전`;
  if (min < 24 * 60) return `${Math.floor(min / 60)}시간 전`;
  return null;
}

export function focusNoticeEditor() {
  const editor = document.getElementById(NOTICE_EDITOR_ID);
  if (!editor) return;
  // 부드러운 스크롤은 포커스 이동이나 백그라운드 탭에서 중단될 수 있어 바로 이동한다.
  editor.scrollIntoView({ block: 'center' });
  editor.querySelector('textarea')?.focus({ preventScroll: true });
}

export function PickupBoard({ r, now, editable, refreshing, onRefresh, onChangeReturn }: {
  r: RecruitmentDetail;
  now: Date;
  /** 담당자이고 종료 전이라 복귀 시각·공지를 바꿀 수 있는지 */
  editable: boolean;
  refreshing: boolean;
  onRefresh: () => void;
  onChangeReturn: () => void;
}) {
  const st = r.status;
  const cancelled = st === 'CANCELLED';
  const until = untilText(r.expectedReturnAt, now);
  const late = !until && (st === 'CLOSED' || st === 'PURCHASING' || st === 'PURCHASE_CONFIRMED');
  const notice = r.notice;
  const ago = notice ? agoText(notice.updatedAt, now) : null;
  const host = r.viewerRole === 'HOST';

  return (
    <section className={f.board} aria-labelledby="pickup-board-title">
      <header className={f.boardHead}>
        <h2 id="pickup-board-title">픽업 정보</h2>
        <Button size="sm" variant="ghost" onClick={onRefresh} disabled={refreshing} aria-busy={refreshing}>
          {refreshing ? '확인하는 중…' : '새로 고침'}
        </Button>
      </header>

      {!cancelled && (
        <dl className={f.boardRows}>
          <div className={f.boardRow}>
            <dt><Icon name="pin" size={18} />픽업 장소</dt>
            <dd><strong>{r.pickupPlace}</strong></dd>
          </div>
          <div className={f.boardRow}>
            <dt><Icon name="clock" size={18} />예상 복귀</dt>
            <dd>
              <strong>{whenSeoul(r.expectedReturnAt, now)}</strong>
              {until && <span className={f.boardMeta}>{until}</span>}
              {late && <span className={f.boardLate}>예정 시각이 지났어요</span>}
            </dd>
            {editable && (
              <Button size="sm" variant="secondary" icon="edit" onClick={onChangeReturn}>변경</Button>
            )}
          </div>
        </dl>
      )}

      <div className={f.boardNotice}>
        <div className={f.boardNoticeHead}>
          <Icon name="megaphone" size={18} />
          <b>담당자 공지</b>
          {notice && (
            <span className={f.boardStamp}>{whenSeoul(notice.updatedAt, now)} 수정{ago ? ` · ${ago}` : ''}</span>
          )}
          {editable && (
            <Button size="sm" variant="ghost" className={f.boardNoticeAction} onClick={focusNoticeEditor}>
              {notice ? '공지 수정' : '공지 쓰기'}
            </Button>
          )}
        </div>
        {notice ? (
          <p className={f.boardNoticeBody}>{notice.body}</p>
        ) : (
          <p className={f.boardEmpty}>
            {host ? '복귀가 늦어지거나 픽업 위치가 바뀌면 공지로 알려 주세요.' : '아직 공지가 없어요. 담당자가 공지를 올리면 여기에 보여요.'}
          </p>
        )}
      </div>

      {!host && (st === 'PURCHASE_CONFIRMED' || st === 'COMPLETED') && (
        <p className={f.boardHint}>픽업할 때 닉네임과 주문 내역으로 서로 확인해요.</p>
      )}
    </section>
  );
}
