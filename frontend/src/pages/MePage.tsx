/**
 * 내 정보: 인증의 회원 정보(`GET /members/me`), 닉네임 변경, 내 활동 요약, 프로젝트 자료, 로그아웃.
 *
 * - 회원 전용 경로(RequireAuth) 안에서만 표시된다. 회원이 바뀌면(인증 세대) 입력 중인 닉네임을 버린다.
 * - 세션 재확인 중이거나 확인에 실패하면(확인된 session 없음) 이메일·닉네임·요약을 숨기고 확인 중 화면을 보여 준다.
 * - 닉네임 저장에 성공하면 세션을 다시 확인해 앱 전체의 회원 정보를 갱신한다. 그 전에도 저장된 닉네임을 바로 보여 준다.
 * - 작성·참여 요약 숫자는 내 활동 API의 관계별 `counts` 세 값을 더한 값이다(F-1 설계 6장). 세션 확인 중에는 숨긴다.
 * - 기여 포인트(Task 10-1)와 픽업 실적(Task 10-2)은 세션에 묶어 조회하고 탭 복귀 때 다시 읽는다. 기능이 없는 서버면 카드를 숨긴다.
 */
import { useRef, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router';
import { fetchActivityTotal } from '../api/activity';
import { fetchContributionPoints } from '../api/contribution';
import { fetchMyPickupStats } from '../api/pickupStats';
import { changeNickname } from '../api/auth';
import { ApiError, errorMessage } from '../api/client';
import { useApiQuery } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { AuthPending } from '../auth/routes';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { useToast } from '../components/toast';
import { Button, Field } from '../components/ui';
import { MyContributionPoints } from '../feedback/ContributionPoints';
import { MyPickupStats } from '../feedback/PickupStats';
import { NICKNAME_MESSAGE, NICKNAME_RE } from './AuthPages';
import L from './layout.module.css';
import s from './MePage.module.css';

export function MePage() {
  const { generation } = useAuth();
  return <MeView key={generation} />;
}

function MeView() {
  const { member, session, displaySession, logout, revalidate } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();
  const [loggingOut, setLoggingOut] = useState(false);
  const inFlight = useRef(false);
  const hosted = useApiQuery((signal) => fetchActivityTotal('hosted', signal), [], { session, refetchOnVisible: true });
  const joined = useApiQuery((signal) => fetchActivityTotal('joined', signal), [], { session, refetchOnVisible: true });
  const points = useApiQuery((signal) => fetchContributionPoints(signal), [], { session, refetchOnVisible: true });
  const pickupStats = useApiQuery((signal) => fetchMyPickupStats(signal), [], { session, refetchOnVisible: true });

  // 저장 직후 세션 재확인이 끝나기 전에도 바뀐 닉네임을 보여 준다(회원 정보가 저장 전 값일 때만).
  const [saved, setSaved] = useState<{ memberId: number; from: string; to: string } | null>(null);
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState('');
  const [nickError, setNickError] = useState<string>();
  const [saving, setSaving] = useState(false);

  // 세션 재확인 중(탭 복귀·계정 전환 확인)이거나 확인에 실패하면 이전 회원의 프로필·요약을 보여 주지 않는다.
  // 확인이 끝나 session이 다시 생기면 그 회원의 정보로 표시한다(내 활동과 같은 규칙).
  // 탭 복귀 확인 중에는 같은 회원의 화면을 유지한다(displaySession). 계정 전환·확인 실패 때는 가린다.
  if (!displaySession || !member || displaySession.memberId !== member.memberId) return <AuthPending title="내 정보" />;
  const nickname = saved && saved.memberId === member.memberId && saved.from === member.nickname ? saved.to : member.nickname;

  const onLogout = async () => {
    if (inFlight.current) return;
    inFlight.current = true;
    setLoggingOut(true);
    try {
      await logout();
      showToast('로그아웃 완료');
      navigate('/');
    } catch (err) {
      // 실패를 로그아웃 성공처럼 표시하지 않는다.
      showToast(errorMessage(err));
    } finally {
      inFlight.current = false;
      setLoggingOut(false);
    }
  };

  const startEdit = () => {
    setDraft(nickname);
    setNickError(undefined);
    setEditing(true);
  };

  const onSaveNickname = async (e: FormEvent) => {
    e.preventDefault();
    if (inFlight.current) return;
    const next = draft.normalize('NFC');
    if (!next) return setNickError('닉네임을 입력해 주세요');
    if (!NICKNAME_RE.test(next)) return setNickError(NICKNAME_MESSAGE);
    if (next === nickname) return setEditing(false);
    inFlight.current = true;
    setSaving(true);
    setNickError(undefined);
    try {
      const updated = await changeNickname(next);
      setSaved({ memberId: updated.memberId, from: member.nickname, to: updated.nickname });
      setEditing(false);
      showToast('닉네임 변경 완료');
      void revalidate();
    } catch (err) {
      // 규칙 위반·중복은 입력 칸에, 그 밖의 실패(네트워크, 계정 변경)는 입력을 유지한 채 알린다.
      if (err instanceof ApiError && (err.code === 'INVALID_NICKNAME' || err.code === 'DUPLICATE_NICKNAME')) setNickError(err.message);
      else showToast(errorMessage(err));
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  };

  const summary = hosted.data !== undefined && joined.data !== undefined ? `작성 ${hosted.data}, 참여 ${joined.data}` : null;

  return (
    <>
      <MobileHeader title="내 정보" />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <h1 className={L.desktopOnly}>내 정보</h1>
        </header>
        <section className={s.profile}>
          <span className={s.avatar} aria-hidden>
            {nickname.slice(0, 1)}
          </span>
          <div className={s.profileText}>
            <p className={s.nickLabel}>닉네임</p>
            <p className={s.nick}>{nickname}</p>
            <p className={s.email}>{member.email}</p>
          </div>
          {!editing && (
            <Button variant="secondary" size="sm" onClick={startEdit}>
              변경
            </Button>
          )}
        </section>
        {editing && (
          <form className={s.nickForm} onSubmit={onSaveNickname} noValidate>
            <Field
              label="새 닉네임"
              value={draft}
              onChange={(e) => {
                setDraft(e.target.value);
                setNickError(undefined);
              }}
              maxLength={20}
              autoFocus
              disabled={saving}
              error={nickError}
              hint="2~20자, 한글·영문·숫자"
            />
            <div className={s.nickActions}>
              <Button variant="secondary" onClick={() => setEditing(false)} disabled={saving}>
                취소
              </Button>
              <Button type="submit" disabled={saving} aria-busy={saving}>
                {saving ? '저장 중…' : '저장'}
              </Button>
            </div>
          </form>
        )}
        <p className={s.note}>닉네임은 모집글과 픽업 장소에서 다른 사람에게 보입니다. 이메일은 나만 볼 수 있습니다.</p>

        <button type="button" className={s.row} onClick={() => navigate('/me/activity')}>
          <Icon name="activity" />
          <span>내 활동</span>
          {summary && <span className={s.rowMeta}>{summary}</span>}
          <Icon name="chevron" size={18} className={summary ? undefined : s.pushRight} />
        </button>

        <MyContributionPoints query={points} />
        <MyPickupStats query={pickupStats} />

        {/* 프로젝트 자료: public/presentations의 정적 HTML을 새 탭으로 연다(React로 재구현하지 않음). */}
        <section className={s.docs} aria-labelledby="project-docs-title">
          <h2 id="project-docs-title" className={s.sectionTitle}>
            프로젝트 자료
          </h2>
          <a
            className={s.row}
            href={`${import.meta.env.BASE_URL}presentations/midterm.html`}
            target="_blank"
            rel="noopener noreferrer"
          >
            <Icon name="board" />
            <span>중간발표 자료</span>
            <span className={s.rowMeta}>새 탭에서 열기</span>
            <Icon name="chevron" size={18} />
          </a>
        </section>

        <div className={s.logout}>
          <Button variant="secondary" icon="logout" block disabled={loggingOut} aria-busy={loggingOut} onClick={onLogout}>
            {loggingOut ? '로그아웃 중…' : '로그아웃'}
          </Button>
        </div>
      </div>
    </>
  );
}
