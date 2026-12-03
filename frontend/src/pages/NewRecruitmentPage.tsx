import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { fetchCafes, type CafeItem } from '../api/cafes';
import { ApiError, errorMessage, isAccountChanged } from '../api/client';
import {
  createRecruitment,
  fetchRecruitment,
  parseRecruitmentId,
  updateRecruitment,
  type RecruitmentDetail,
  type RecruitmentRequest,
} from '../api/recruitments';
import { useApiQuery, useNow } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { ActionBar, MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { CapacityMeter } from '../components/status';
import { useToast } from '../components/toast';
import { Button, Callout, Field, Stepper } from '../components/ui';
import { addHours, defaultTimes, hmSeoul, isHm, nextOccurrence, toSeoulIso, whenSeoul } from '../domain/time';
import L from './layout.module.css';
import s from './NewRecruitmentPage.module.css';

/** 회원 전용 경로(RequireAuth) 안에서만 표시된다. `?edit=ID`면 수정 화면이다. */
export function NewRecruitmentPage() {
  const [params] = useSearchParams();
  const editParam = params.get('edit');
  if (editParam === null) return <RecruitmentForm key="new" />;
  return <EditLoader key={editParam} editParam={editParam} />;
}

/** 수정: 실제 상세로 초안을 만든다. 담당자·모집 중일 때만 편집할 수 있다(서버가 최종 판단). */
function EditLoader({ editParam }: { editParam: string }) {
  const { member } = useAuth();
  const id = parseRecruitmentId(editParam);
  const query = useApiQuery((signal) => (id === null ? Promise.reject(notFound()) : fetchRecruitment(id, signal)), [id, member?.memberId]);

  if (query.loading && !query.data) return <FormMessage icon="clock" title="모집 정보를 불러오고 있어요" />;
  if (query.error || !query.data) {
    const missing = query.error instanceof ApiError && query.error.code === 'RECRUITMENT_NOT_FOUND';
    return (
      <FormMessage
        icon="alert"
        title={missing ? '찾는 모집이 없어요' : '모집 정보를 불러오지 못했어요'}
        body={missing ? undefined : errorMessage(query.error)}
        onRetry={missing ? undefined : query.reload}
        back="/"
      />
    );
  }
  const r = query.data;
  if (r.viewerRole !== 'HOST') {
    return <FormMessage icon="lock" title="담당자만 모집 정보를 바꿀 수 있어요" back={`/r/${r.recruitmentId}`} />;
  }
  if (r.status !== 'OPEN') {
    return <FormMessage icon="lock" title="모집 중일 때만 정보를 바꿀 수 있어요" body="마감 후에는 공지와 예상 복귀 시각만 바꿀 수 있어요." back={`/r/${r.recruitmentId}`} />;
  }
  return <RecruitmentForm key={r.recruitmentId} target={r} onConflict={query.reload} />;
}

function notFound() {
  return new ApiError(404, 'RECRUITMENT_NOT_FOUND', '모집글을 찾을 수 없습니다.');
}

function FormMessage({
  icon,
  title,
  body,
  back,
  onRetry,
}: {
  icon: 'clock' | 'alert' | 'lock';
  title: string;
  body?: string;
  back?: string;
  onRetry?: () => void;
}) {
  return (
    <>
      <MobileHeader back={back ?? '/'} title="모집 정보 수정" />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty} role={icon === 'clock' ? 'status' : undefined}>
          <Icon name={icon} size={28} />
          <h2>{title}</h2>
          {body && <p>{body}</p>}
          {onRetry && (
            <Button variant="secondary" onClick={onRetry}>
              다시 시도
            </Button>
          )}
          {back && !onRetry && icon !== 'clock' && (
            <Button variant="secondary" to={back}>
              돌아가기
            </Button>
          )}
        </div>
      </div>
    </>
  );
}

type FieldKey = 'title' | 'cafe' | 'place' | 'deadline' | 'back' | 'max';
type FieldErrors = Partial<Record<FieldKey, string>>;

/** 서버 오류 코드 → 입력 칸 */
const ERROR_FIELD: Record<string, FieldKey> = {
  INVALID_RECRUITMENT_TITLE: 'title',
  INVALID_CAFE: 'cafe',
  CAFE_CANNOT_BE_CHANGED: 'cafe',
  INVALID_PICKUP_PLACE: 'place',
  RECRUITMENT_HAS_PARTICIPANTS: 'place',
  INVALID_DEADLINE: 'deadline',
  DEADLINE_CANNOT_BE_SHORTENED: 'deadline',
  INVALID_EXPECTED_RETURN: 'back',
  INVALID_MAX_QUANTITY: 'max',
  MAX_QUANTITY_BELOW_ORDERED: 'max',
};

/** 코드 포인트 수(서버와 같은 기준) */
const length = (v: string) => [...v].length;

function RecruitmentForm({ target, onConflict }: { target?: RecruitmentDetail; onConflict?: () => void }) {
  const navigate = useNavigate();
  const { showToast } = useToast();
  const editing = Boolean(target);
  const now = useNow(15_000);

  // 시각의 기준값: 수정은 서버 원본, 작성은 기본값(현재+20분을 10분 단위로 올림, 복귀는 +30분)
  const [baseline] = useState(() => {
    if (target) return { deadline: new Date(target.deadlineAt), back: new Date(target.expectedReturnAt) };
    const d = defaultTimes(new Date());
    return { deadline: d.deadline, back: d.expectedReturn };
  });

  const [title, setTitle] = useState(target?.title ?? '');
  const [cafeQuery, setCafeQuery] = useState(target?.cafe.name ?? '');
  const [cafeId, setCafeId] = useState<number | null>(target?.cafe.cafeId ?? null);
  const [place, setPlace] = useState(target?.pickupPlace ?? '');
  const [deadlineHm, setDeadlineHm] = useState(hmSeoul(baseline.deadline));
  const [backHm, setBackHm] = useState(hmSeoul(baseline.back));
  const [deadlineTouched, setDeadlineTouched] = useState(false);
  const [backTouched, setBackTouched] = useState(false);
  const [max, setMax] = useState(target?.maxQuantity ?? 6);
  const [tried, setTried] = useState(false);
  const [serverErrors, setServerErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const inFlight = useRef(false);

  const ordered = target?.orderedQuantity ?? 0;
  // 주문이 있으면 카페를 바꿀 수 없다(정책 M7). 다른 참여자 기준 제한은 저장할 때 서버가 확인한다.
  const cafeLocked = editing && ordered > 0;

  // 마감은 현재 이후의 가장 가까운 HH:MM, 복귀는 마감 이후의 가장 가까운 HH:MM.
  // 손대지 않은 값은 기준값을 그대로 쓴다. 수정에서 복귀를 손대지 않으면 마감만 바꿔도 서버 원본(날짜·초 포함)을 유지하고,
  // 새 마감과 맞지 않으면 옮기지 않고 다시 정하도록 안내한다. 작성에서는 복귀가 마감을 따라간다.
  const deadlineAt = !deadlineTouched ? baseline.deadline : isHm(deadlineHm) ? nextOccurrence(deadlineHm, now) : null;
  const keepOriginalBack = !backTouched && (editing || !deadlineTouched);
  const backAt = keepOriginalBack ? baseline.back : deadlineAt && isHm(backHm) ? nextOccurrence(backHm, deadlineAt) : null;
  const backConflictHint = editing && !backTouched ? ' 마감 시각을 바꿨다면 예상 복귀 시각도 다시 정해 주세요.' : '';

  const local: FieldErrors = {};
  if (!title.trim()) local.title = '제목을 입력해 주세요';
  else if (length(title.trim()) > 40) local.title = '제목은 40자까지 쓸 수 있어요';
  if (cafeId === null) local.cafe = cafeQuery.trim() ? '목록에서 카페를 골라 주세요' : '방문할 카페를 골라 주세요';
  if (!place.trim()) local.place = '픽업 장소를 입력해 주세요';
  else if (length(place.trim()) > 60) local.place = '픽업 장소는 60자까지 쓸 수 있어요';
  if (!deadlineAt) local.deadline = '마감 시각을 입력해 주세요';
  else if (deadlineAt.getTime() <= now.getTime()) local.deadline = '마감 시각이 지났어요. 다시 정해 주세요';
  else if (deadlineAt.getTime() > addHours(now, 24).getTime()) local.deadline = '마감은 지금부터 24시간 안으로 정해 주세요';
  if (!backAt) local.back = '예상 복귀 시각을 입력해 주세요';
  else if (deadlineAt && backAt.getTime() <= deadlineAt.getTime()) local.back = `복귀 시각은 마감 시각보다 뒤여야 해요.${backConflictHint}`;
  else if (deadlineAt && backAt.getTime() > addHours(deadlineAt, 24).getTime()) local.back = `복귀는 마감부터 24시간 안으로 정해 주세요.${backConflictHint}`;

  // 입력 중에는 시각 오류만 바로 보여 주고, 나머지는 제출을 시도한 뒤 보여 준다.
  const shown = (key: FieldKey) => serverErrors[key] ?? (tried || key === 'deadline' || key === 'back' ? local[key] : undefined);

  const clearServerError = (key: FieldKey) =>
    setServerErrors((prev) => (prev[key] ? { ...prev, [key]: undefined } : prev));

  const submit = async () => {
    if (inFlight.current) return;
    setTried(true);
    setFormError(null);
    if (Object.values(local).some(Boolean) || !deadlineAt || !backAt || cafeId === null) return;

    const request: RecruitmentRequest = {
      title: title.trim(),
      cafeId,
      pickupPlace: place.trim(),
      // 손대지 않은 원본 값은 서버 값 그대로 보낸다(날짜·오프셋 보존).
      deadlineAt: target && !deadlineTouched ? target.deadlineAt : toSeoulIso(deadlineAt),
      expectedReturnAt: target && !backTouched ? target.expectedReturnAt : toSeoulIso(backAt),
      maxQuantity: max,
    };

    inFlight.current = true;
    setSubmitting(true);
    try {
      const saved = target ? await updateRecruitment(target.recruitmentId, request) : await createRecruitment(request);
      showToast(target ? '수정 내용을 저장했어요' : '모집을 올렸어요');
      navigate(`/r/${saved.recruitmentId}`, { replace: true });
    } catch (err) {
      const field = err instanceof ApiError ? ERROR_FIELD[err.code] : undefined;
      if (field) {
        setServerErrors({ [field]: errorMessage(err) });
        // 409는 최신 상태(주문 수량 등)를 다시 읽어 사용자가 다시 판단하게 한다.
        if (err instanceof ApiError && err.status === 409) onConflict?.();
      } else if (isAccountChanged(err)) {
        setFormError(errorMessage(err));
      } else if (err instanceof ApiError && (err.code === 'RECRUITMENT_NOT_OPEN' || err.code === 'ACCESS_DENIED' || err.code === 'RECRUITMENT_NOT_FOUND')) {
        setFormError(errorMessage(err));
        onConflict?.();
      } else if (!target && err instanceof ApiError && (err.isNetworkError || err.status >= 500)) {
        // 작성 결과가 불명확하면 중복 작성을 막기 위해 먼저 확인하게 한다.
        setFormError(`${errorMessage(err)} 모집이 올라갔는지 게시판이나 내 활동에서 먼저 확인해 주세요.`);
      } else {
        setFormError(errorMessage(err));
      }
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }
  };

  const heading = editing ? '모집 정보 수정' : '모집 작성';
  const back = editing ? `/r/${target!.recruitmentId}` : '/';
  const deadlineHint = deadlineAt && !local.deadline ? `${whenSeoul(deadlineAt, now)}에 주문이 자동으로 마감돼요` : '지금부터 24시간 안으로 정해요';
  const backHint = backAt && !local.back ? `${whenSeoul(backAt, now)} 픽업 장소 도착 예정` : '픽업 장소에 도착하는 시간';

  return (
    <>
      <MobileHeader back={back} title={heading} />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <div>
            <h1 className={L.desktopOnly}>{heading}</h1>
            <p>{editing ? target!.title : '어느 카페에 가서 어디로 가져올지 알려 주세요. 올리면 바로 게시판에 보여요.'}</p>
          </div>
        </header>

        {editing && ordered > 0 && (
          <Callout tone="warn" icon="lock" title={`주문이 ${ordered}잔 모였어요`}>
            카페는 바꿀 수 없고, 최대 수량은 {ordered}잔보다 줄일 수 없어요. 다른 참여자가 있으면 픽업 장소를 바꾸거나 마감을 앞당길 수 없어요.
          </Callout>
        )}
        {formError && (
          <Callout tone="danger" icon="alert" title={editing ? '저장하지 못했어요' : '모집을 올리지 못했어요'}>
            {formError}
          </Callout>
        )}

        <form
          className={s.form}
          onSubmit={(e) => {
            e.preventDefault();
            void submit();
          }}
          noValidate
        >
          <fieldset className={s.group}>
            <legend>모집 제목</legend>
            <Field
              label="제목"
              value={title}
              onChange={(e) => {
                setTitle(e.target.value);
                clearServerError('title');
              }}
              placeholder="예: 4시 수업 전에 메가커피 같이 시켜요"
              maxLength={40}
              error={shown('title')}
              hint={`${length(title)}/40`}
            />
          </fieldset>

          <fieldset className={s.group}>
            <legend>카페와 픽업 장소</legend>
            <div className={s.route}>
              <div className={s.routeFields}>
                <CafeCombobox
                  query={cafeQuery}
                  selectedId={cafeId}
                  locked={cafeLocked}
                  error={shown('cafe')}
                  onQueryChange={(q) => {
                    setCafeQuery(q);
                    // 입력을 바꾸면 선택을 해제한다. 목록에서 고른 카페만 제출할 수 있다.
                    setCafeId(null);
                    clearServerError('cafe');
                  }}
                  onSelect={(cafe) => {
                    setCafeQuery(cafe.name);
                    setCafeId(cafe.cafeId);
                    clearServerError('cafe');
                  }}
                  original={target?.cafe}
                />
                <Field
                  label="픽업 장소"
                  icon="pin"
                  value={place}
                  onChange={(e) => {
                    setPlace(e.target.value);
                    clearServerError('place');
                  }}
                  placeholder="예: AI공학관 1층 로비"
                  maxLength={60}
                  error={shown('place')}
                />
              </div>
            </div>
          </fieldset>

          <fieldset className={s.group}>
            <legend>시간</legend>
            <div className={s.timeGrid}>
              <Field
                label="주문 마감"
                type="time"
                value={deadlineHm}
                onChange={(e) => {
                  setDeadlineHm(e.target.value);
                  setDeadlineTouched(true);
                  clearServerError('deadline');
                  clearServerError('back');
                }}
                error={shown('deadline')}
                hint={deadlineHint}
                className={s.timeField}
              />
              <Field
                label="예상 복귀"
                type="time"
                value={backHm}
                onChange={(e) => {
                  setBackHm(e.target.value);
                  setBackTouched(true);
                  clearServerError('back');
                }}
                error={shown('back')}
                hint={backHint}
                className={s.timeField}
              />
            </div>
          </fieldset>

          <fieldset className={s.group}>
            <legend>최대 주문 수량</legend>
            <div className={s.maxRow}>
              <div>
                <p className={s.maxText}>담당자 본인 주문을 포함한 전체 잔 수예요.</p>
                <CapacityMeter ordered={ordered} max={max} lead={editing ? undefined : `최대 ${max}잔까지 받아요`} />
              </div>
              <Stepper
                label="최대 주문 수량"
                value={max}
                min={Math.max(1, ordered)}
                max={30}
                onChange={(v) => {
                  setMax(v);
                  clearServerError('max');
                }}
                size="lg"
              />
            </div>
            {shown('max') ? (
              <p className={s.maxHint} role="alert">
                {shown('max')}
              </p>
            ) : (
              editing && ordered > 0 && <p className={s.maxHint}>현재 주문 {ordered}잔보다 적게 정할 수 없어요.</p>
            )}
          </fieldset>

          <div className={L.desktopOnly}>
            <div className={s.desktopSubmit}>
              <Button variant="ghost" onClick={() => navigate(back)}>
                취소
              </Button>
              <Button size="lg" type="submit" disabled={submitting} aria-busy={submitting}>
                {submitting ? '저장하는 중…' : editing ? '수정 저장' : '모집 올리기'}
              </Button>
            </div>
          </div>
        </form>
      </div>
      <div className={L.mobileOnly}>
        <ActionBar>
          <Button size="lg" block onClick={() => void submit()} disabled={submitting} aria-busy={submitting}>
            {submitting ? '저장하는 중…' : editing ? '수정 저장' : '모집 올리기'}
          </Button>
        </ActionBar>
      </div>
    </>
  );
}

/** 공백·대소문자를 무시한 검색 */
const normalize = (v: string) => v.replace(/\s+/g, '').toLowerCase();

/**
 * 방문할 카페 콤보박스. 검색어와 선택된 cafeId를 따로 가진다.
 * 목록은 판매 중인 지점(GET /api/cafes)만 보여 주고 자유 입력은 제출하지 않는다.
 * 수정 중인 모집의 기존 카페가 판매 중단이면 목록에 없지만 원래 ID를 그대로 유지할 수 있다.
 */
function CafeCombobox({
  query,
  selectedId,
  locked,
  error,
  onQueryChange,
  onSelect,
  original,
}: {
  query: string;
  selectedId: number | null;
  locked: boolean;
  error?: string;
  onQueryChange: (q: string) => void;
  onSelect: (cafe: CafeItem) => void;
  original?: { cafeId: number; name: string; active: boolean };
}) {
  const cafes = useApiQuery((signal) => fetchCafes(signal), []);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const wrapRef = useRef<HTMLDivElement>(null);
  const listId = useId();

  useEffect(() => {
    const onOutside = (e: MouseEvent) => {
      if (wrapRef.current && !wrapRef.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', onOutside);
    return () => document.removeEventListener('mousedown', onOutside);
  }, []);

  const options = useMemo(() => {
    const all = cafes.data ?? [];
    // 이미 고른 카페는 검색어가 그 이름이므로 전체 목록을 보여 준다.
    const q = selectedId !== null ? '' : normalize(query);
    if (!q) return all;
    return all.filter((c) => normalize(c.name).includes(q) || (c.address !== null && normalize(c.address).includes(q)));
  }, [cafes.data, query, selectedId]);

  const choose = (cafe: CafeItem) => {
    onSelect(cafe);
    setOpen(false);
  };

  const onKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if (locked) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setOpen(true);
      setActive((i) => Math.min(i + 1, Math.max(options.length - 1, 0)));
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setActive((i) => Math.max(i - 1, 0));
    } else if (e.key === 'Enter') {
      // 폼 제출 대신 강조된 항목을 고른다.
      if (open && options[active]) {
        e.preventDefault();
        choose(options[active]);
      }
    } else if (e.key === 'Escape') {
      setOpen(false);
    }
  };

  const inactiveOriginal = original && !original.active && selectedId === original.cafeId;
  const hint = locked
    ? undefined
    : inactiveOriginal
      ? '판매가 중단된 카페예요. 이 카페를 유지하거나 다른 카페로 바꿀 수 있어요.'
      : cafes.error
        ? `카페 목록을 불러오지 못했어요. ${errorMessage(cafes.error)}`
        : '등록된 카페 중에서 골라요';

  return (
    <div className={`${s.cafeCombo} ${query && !locked ? s.cafeHasClear : ''}`} ref={wrapRef}>
      <Field
        label="방문할 카페"
        icon="cup"
        value={query}
        role="combobox"
        aria-expanded={open && !locked}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={open && options[active] ? `${listId}-${options[active].cafeId}` : undefined}
        onFocus={() => !locked && setOpen(true)}
        onChange={(e) => {
          onQueryChange(e.target.value);
          setActive(0);
          setOpen(true);
        }}
        onKeyDown={onKeyDown}
        placeholder="카페 이름이나 주소로 검색"
        locked={locked ? '주문이 있어 바꿀 수 없어요' : undefined}
        error={error}
        hint={hint}
        autoComplete="off"
      />

      {query && !locked && (
        <button
          type="button"
          className={s.cafeClearBtn}
          aria-label="선택한 카페 지우기"
          onClick={() => {
            onQueryChange('');
            setActive(0);
            setOpen(true);
          }}
        >
          <Icon name="close" size={16} />
        </button>
      )}

      {open && !locked && (
        <ul className={s.cafeDropdown} role="listbox" id={listId} aria-label="방문할 카페 목록">
          {cafes.loading && !cafes.data ? (
            <li className={s.cafeEmpty}>카페 목록을 불러오고 있어요</li>
          ) : cafes.error && !cafes.data ? (
            <li className={s.cafeEmpty}>
              카페 목록을 불러오지 못했어요.{' '}
              <button type="button" onClick={cafes.reload}>
                다시 시도
              </button>
            </li>
          ) : options.length > 0 ? (
            options.map((item, i) => (
              <li
                key={item.cafeId}
                id={`${listId}-${item.cafeId}`}
                role="option"
                aria-selected={item.cafeId === selectedId}
                className={`${s.cafeOption} ${i === active || item.cafeId === selectedId ? s.cafeOptionActive : ''}`}
                // 입력 칸의 blur보다 먼저 고르도록 mousedown에서 처리한다.
                onMouseDown={(e) => {
                  e.preventDefault();
                  choose(item);
                }}
                onMouseEnter={() => setActive(i)}
              >
                <span className={s.cafeOptionName}>{item.name}</span>
                {item.address && <span className={s.cafeOptionAddr}>{item.address}</span>}
              </li>
            ))
          ) : (
            <li className={s.cafeEmpty}>
              {(cafes.data ?? []).length === 0 ? '등록된 카페가 없어요' : '일치하는 등록 카페가 없어요'}
            </li>
          )}
        </ul>
      )}
    </div>
  );
}
