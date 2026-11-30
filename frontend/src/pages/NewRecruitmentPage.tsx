import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { ActionBar, MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { CapacityMeter } from '../components/status';
import { Button, Callout, Field, Stepper } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { hm } from '../domain/format';
import { currentUser, editExample, newRecruitmentDefaults } from '../mock/sampleData';
import { LoginRequired } from './NotFoundPage';
import L from './layout.module.css';
import s from './NewRecruitmentPage.module.css';

const REGISTERED_CAFES = [
  { cafeId: 1, name: '빽다방 성남가천대역점', address: '경기도 성남시 수정구 성남대로 1330' },
  { cafeId: 2, name: '메가MGC커피 가천대역점', address: '경기도 성남시 수정구 성남대로 1334 경원프라자 1층 108호' },
  { cafeId: 3, name: '스타벅스 가천대학교점', address: '경기도 성남시 수정구 성남대로 1342' },
];

function getDefaultTimes() {
  const now = new Date();
  const baseMs = now.getTime() + 20 * 60_000;
  const tenMinMs = 10 * 60_000;
  const deadlineDate = new Date(Math.ceil(baseMs / tenMinMs) * tenMinMs);
  const returnDate = new Date(deadlineDate.getTime() + 30 * 60_000);

  const toHHMM = (d: Date) =>
    `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;

  return {
    deadline: toHHMM(deadlineDate),
    returnTime: toHHMM(returnDate),
  };
}
export function NewRecruitmentPage() {
  const [params] = useSearchParams();
  const editId = params.get('edit');
  return <RecruitmentForm key={editId ?? 'new'} editId={editId} />;
}

function RecruitmentForm({ editId }: { editId: string | null }) {
  const demo = useDemo();
  const navigate = useNavigate();
  const target = editId ? demo.recruitments.find((r) => r.id === editId) : undefined;
  const editing = Boolean(target);
  const hasOthers = editing && target?.id === editExample.recruitmentId;

  const [defaults] = useState(() => getDefaultTimes());
  const [title, setTitle] = useState(target?.title ?? newRecruitmentDefaults.title);
  const [cafe, setCafe] = useState(target?.cafe ?? newRecruitmentDefaults.cafe);
  const [place, setPlace] = useState(target?.pickupPlace ?? newRecruitmentDefaults.pickupPlace);
  const [deadline, setDeadline] = useState(target ? hm(target.deadlineAt) : defaults.deadline);
  const [back, setBack] = useState(target ? hm(target.returnAt) : defaults.returnTime);
  const [max, setMax] = useState(target?.maxQuantity ?? newRecruitmentDefaults.maxQuantity);
  const [tried, setTried] = useState(false);

  const [cafeOpen, setCafeOpen] = useState(false);
  const cafeWrapRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const handleOutside = (e: MouseEvent) => {
      if (cafeWrapRef.current && !cafeWrapRef.current.contains(e.target as Node)) {
        setCafeOpen(false);
      }
    };
    document.addEventListener('mousedown', handleOutside);
    return () => document.removeEventListener('mousedown', handleOutside);
  }, []);

  const filteredCafes = useMemo(() => {
    const q = cafe.replace(/\s+/g, '').toLowerCase();
    if (!q) return REGISTERED_CAFES;
    return REGISTERED_CAFES.filter(
      (c) =>
        c.name.replace(/\s+/g, '').toLowerCase().includes(q) ||
        c.address.replace(/\s+/g, '').toLowerCase().includes(q),
    );
  }, [cafe]);

  if (demo.role === 'GUEST') {
    return <LoginRequired title="모집 작성" message="커피를 사러 갈 때 모집글을 올리면 같은 건물 사람들이 주문을 담아요." />;
  }

  const originalDeadline = target ? hm(target.deadlineAt) : null;
  const minMax = target ? target.orderedQuantity : 1;
  const deadlineErr =
    hasOthers && originalDeadline && deadline < originalDeadline
      ? `참여자가 있어 마감 시간은 늘리기만 할 수 있어요 (${originalDeadline} 이후)`
      : undefined;
  const backErr = back <= deadline ? '복귀 시간은 마감 시간보다 뒤여야 해요' : undefined;
  const titleErr = tried && !title.trim() ? '제목을 입력해 주세요' : undefined;
  const cafeErr = tried && !cafe.trim() ? '방문할 카페를 입력해 주세요' : undefined;
  const placeErr = tried && !place.trim() ? '픽업 장소를 입력해 주세요' : undefined;

  const toTodayIso = (hhmm: string) => {
    const [hh, mm] = hhmm.split(':').map(Number);
    const d = new Date();
    d.setHours(hh, mm, 0, 0);
    return d.toISOString();
  };

  const submit = () => {
    setTried(true);
    if (!title.trim() || !cafe.trim() || !place.trim() || deadlineErr || backErr) return;

    if (editing && target) {
      demo.updateRecruitment(target.id, {
        title: title.trim(),
        cafe: cafe.trim(),
        pickupPlace: place.trim(),
        deadlineAt: toTodayIso(deadline),
        returnAt: toTodayIso(back),
        maxQuantity: max,
      });
      demo.showToast('수정 내용을 저장했어요');
      navigate(`/r/${target.id}`);
      return;
    }

    const newId = `r-${Date.now()}`;
    demo.addRecruitment({
      id: newId,
      title: title.trim(),
      cafe: cafe.trim(),
      pickupPlace: place.trim(),
      status: 'OPEN',
      createdAt: new Date().toISOString(),
      deadlineAt: toTodayIso(deadline),
      returnAt: toTodayIso(back),
      orderedQuantity: 0,
      maxQuantity: max,
      host: { id: currentUser.id, nickname: currentUser.nickname },
    });
    demo.showToast('모집을 올렸어요');
    navigate('/');
  };

  return (
    <>
      <MobileHeader back={editing ? `/r/${target!.id}` : '/'} title={editing ? '모집 정보 수정' : '모집 작성'} />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <div>
            <h1 className={L.desktopOnly}>{editing ? '모집 정보 수정' : '모집 작성'}</h1>
            <p>{editing ? target!.title : '어느 카페에 가서 어디로 가져올지 알려 주세요. 올리면 바로 게시판에 보여요.'}</p>
          </div>
        </header>

        {hasOthers && (
          <Callout tone="warn" icon="lock" title={`다른 참여자 ${editExample.otherParticipantCount}명이 주문했어요`}>
            카페와 픽업 장소는 바꿀 수 없고, 마감 시간은 늘리기만 할 수 있어요. 최대 수량은 현재 주문 {target!.orderedQuantity}잔보다 줄일 수 없어요.
          </Callout>
        )}

        <form className={s.form} onSubmit={(e) => e.preventDefault()} noValidate>
          <fieldset className={s.group}>
            <legend>모집 제목</legend>
            <Field
              label="제목"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="예: 4시 수업 전에 메가커피 같이 시켜요"
              maxLength={40}
              error={titleErr}
              hint={`${title.length}/40`}
            />
          </fieldset>

          <fieldset className={s.group}>
            <legend>카페와 픽업 장소</legend>
            <div className={s.route}>
              <div className={s.routeFields}>
<div
                  className={`${s.cafeCombo} ${cafe && !hasOthers ? s.cafeHasClear : ''}`}
                  ref={cafeWrapRef}
                >
                  <Field
                    label="방문할 카페"
                    icon="cup"
                    value={cafe}
                    onFocus={() => {
                      if (!hasOthers) setCafeOpen(true);
                    }}
                    onChange={(e) => {
                      setCafe(e.target.value);
                      if (!hasOthers) setCafeOpen(true);
                    }}
                    placeholder="예: 메가MGC커피 가천대역점"
                    locked={hasOthers ? '참여자가 있어 바꿀 수 없어요' : undefined}
                    error={cafeErr}
                    autoComplete="off"
                  />

                  {cafe && !hasOthers && (
                    <button
                      type="button"
                      className={s.cafeClearBtn}
                      aria-label="선택한 카페 지우기"
                      onClick={() => {
                        setCafe('');
                        setCafeOpen(true);
                      }}
                    >
                      <Icon name="close" size={16} />
                    </button>
                  )}

                  {cafeOpen && !hasOthers && (
                    <ul className={s.cafeDropdown} role="listbox" aria-label="방문할 카페 목록">
                      {filteredCafes.length > 0 ? (
                        filteredCafes.map((item) => {
                          const active = item.name === cafe.trim();
                          return (
                            <li key={item.cafeId}>
                              <button
                                type="button"
                                className={`${s.cafeOption} ${active ? s.cafeOptionActive : ''}`}
                                onClick={() => {
                                  setCafe(item.name);
                                  setCafeOpen(false);
                                }}
                              >
                                <span className={s.cafeOptionName}>{item.name}</span>
                                <span className={s.cafeOptionAddr}>{item.address}</span>
                              </button>
                            </li>
                          );
                        })
                      ) : (
                        <li className={s.cafeEmpty}>일치하는 등록 카페가 없어요 (직접 입력으로 등록 가능)</li>
                      )}
                    </ul>
                  )}
                </div>

                <Field
                  label="픽업 장소"
                  icon="pin"
                  value={place}
                  onChange={(e) => setPlace(e.target.value)}
                  placeholder="예: AI공학관 1층 로비"
                  locked={hasOthers ? '참여자가 있어 바꿀 수 없어요' : undefined}
                  error={placeErr}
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
                value={deadline}
                onChange={(e) => setDeadline(e.target.value)}
                error={deadlineErr}
                hint={hasOthers ? `연장만 가능 (현재 ${originalDeadline})` : '이 시간에 주문이 자동으로 마감돼요'}
                className={s.timeField}
              />
              <Field
                label="예상 복귀"
                type="time"
                value={back}
                onChange={(e) => setBack(e.target.value)}
                error={backErr}
                hint="픽업 장소에 도착하는 시간"
                className={s.timeField}
              />
            </div>
          </fieldset>

          <fieldset className={s.group}>
            <legend>최대 주문 수량</legend>
            <div className={s.maxRow}>
              <div>
                <p className={s.maxText}>담당자 본인 주문을 포함한 전체 잔 수예요.</p>
                <CapacityMeter ordered={target?.orderedQuantity ?? 0} max={max} lead={editing ? undefined : `최대 ${max}잔까지 받아요`} />
              </div>
              <Stepper label="최대 주문 수량" value={max} min={minMax} max={30} onChange={setMax} size="lg" />
            </div>
            {editing && <p className={s.maxHint}>현재 주문 {minMax}잔보다 적게 정할 수 없어요.</p>}
          </fieldset>

          <div className={L.desktopOnly}>
            <div className={s.desktopSubmit}>
              <Button variant="ghost" onClick={() => navigate(-1)}>
                취소
              </Button>
              <Button size="lg" onClick={submit}>
                {editing ? '수정 저장' : '모집 올리기'}
              </Button>
            </div>
          </div>
        </form>
      </div>
      <div className={L.mobileOnly}>
        <ActionBar>
          <Button size="lg" block onClick={submit}>
            {editing ? '수정 저장' : '모집 올리기'}
          </Button>
        </ActionBar>
      </div>
    </>
  );
}