/**
 * 영수증 사진 선택 → 자르기 → 보내기 전 확인 → 등록(교체).
 * 자른 영역만 새 JPEG로 보낸다. 같은 사진을 다시 보내면(응답 유실 등) 같은 멱등 키와 기준 리비전을 써서 두 번 등록되지 않는다.
 */
import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react';
import { ApiError, errorMessage } from '../api/client';
import { newIdempotencyKey } from '../api/receipt';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { Button, Callout } from '../components/ui';
import {
  canvasBlob,
  clampRect,
  cropToJpeg,
  formatBytes,
  ImageInputError,
  isWholeImage,
  loadWorkImage,
  rotateWork,
  START_RECT,
  type CroppedImage,
  type CropRect,
  type WorkImage,
} from './imageCrop';
import type { Outcome, UploadAttempt } from './useReceipt';
import s from './Receipt.module.css';

type Step = 'pick' | 'crop' | 'preview';

/**
 * 등록 시트의 진행 상태. 구매 관리 화면(PurchaseView)이 들고 있어, 같은 계정으로 탭에 돌아와 세션을 다시 확인하는 동안
 * 화면이 잠시 바뀌어도 고른 사진과 자르기 영역이 남는다. 계정이 바뀌면 PurchaseView가 새로 만들어져 함께 버려진다.
 */
export function useCaptureStore() {
  const [open, setOpen] = useState(false);
  const [step, setStep] = useState<Step>('pick');
  const [work, setWork] = useState<WorkImage | null>(null);
  const [rect, setRect] = useState<CropRect>(START_RECT);
  /** 담당자가 영역을 직접 옮기거나 줄였는지. 시작 영역 그대로는 자를 수 없다 */
  const [adjusted, setAdjusted] = useState(false);
  /** 보낼 이미지에 품목만 있는지 담당자가 확인했는지 */
  const [confirmed, setConfirmed] = useState(false);
  const [result, setResult] = useState<CroppedImage | null>(null);
  const [attempt, setAttempt] = useState<UploadAttempt | null>(null);
  const [error, setError] = useState<string | null>(null);
  /** 처음부터 다시 연다 */
  const start = () => {
    setStep('pick');
    setWork(null);
    setRect(START_RECT);
    setAdjusted(false);
    setConfirmed(false);
    setResult(null);
    setAttempt(null);
    setError(null);
    setOpen(true);
  };
  return {
    open, setOpen, step, setStep, work, setWork, rect, setRect, adjusted, setAdjusted, confirmed, setConfirmed,
    result, setResult, attempt, setAttempt, error, setError, start,
  };
}

export type CaptureStore = ReturnType<typeof useCaptureStore>;

export function ReceiptCapture({
  store,
  onClose,
  replacing,
  replaceWarning,
  expectedRevision,
  onUpload,
  busy,
}: {
  store: CaptureStore;
  onClose: () => void;
  /** 이미 등록한 이미지가 있는지(교체) */
  replacing: boolean;
  /** 교체하면 사라지는 것에 대한 안내 */
  replaceWarning: string | null;
  /** 등록·교체 기준 리비전(현재 `lastRevision`) */
  expectedRevision: number;
  onUpload: (attempt: UploadAttempt) => Promise<Outcome<unknown>>;
  busy: boolean;
}) {
  const {
    open, step, setStep, work, setWork, rect, setRect, adjusted, setAdjusted, confirmed, setConfirmed,
    result, setResult, attempt, setAttempt, error, setError,
  } = store;
  const [workUrl, setWorkUrl] = useState<string | null>(null);
  const [resultUrl, setResultUrl] = useState<string | null>(null);
  const [working, setWorking] = useState(false);
  const input = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!work) {
      setWorkUrl(null);
      return;
    }
    let url: string | null = null;
    let cancelled = false;
    void canvasBlob(work.canvas, 'image/jpeg', 0.85).then((blob) => {
      if (cancelled) return;
      url = URL.createObjectURL(blob);
      setWorkUrl(url);
    }, () => !cancelled && setError('사진을 보여 주지 못했어요. 다른 사진을 골라 주세요.'));
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, [work]);

  useEffect(() => {
    if (!result) {
      setResultUrl(null);
      return;
    }
    const url = URL.createObjectURL(result.blob);
    setResultUrl(url);
    return () => URL.revokeObjectURL(url);
  }, [result]);

  const pick = async (file: File | undefined) => {
    if (!file) return;
    setError(null);
    setWorking(true);
    try {
      const next = await loadWorkImage(file);
      setWork(next);
      setRect(START_RECT);
      setAdjusted(false);
      setStep('crop');
    } catch (e) {
      setError(e instanceof ImageInputError ? e.message : '이 사진은 열 수 없어요. JPEG나 PNG 사진을 골라 주세요.');
    } finally {
      setWorking(false);
      if (input.current) input.current.value = '';
    }
  };

  const crop = async () => {
    if (!work || !canCrop) return;
    setError(null);
    setWorking(true);
    try {
      const next = await cropToJpeg(work, rect);
      setResult(next);
      setConfirmed(false);
      // 새로 자른 사진은 새 요청이다. 같은 사진의 재전송만 같은 키를 쓴다.
      setAttempt({ blob: next.blob, key: newIdempotencyKey(), expectedRevision });
      setStep('preview');
    } catch (e) {
      setError(e instanceof ImageInputError ? e.message : '사진을 자르지 못했어요. 다시 시도해 주세요.');
    } finally {
      setWorking(false);
    }
  };

  const rotate = (direction: 1 | -1) => {
    if (!work) return;
    setWork(rotateWork(work, direction));
    setRect(START_RECT);
    setAdjusted(false);
  };

  const whole = isWholeImage(rect);
  const canCrop = adjusted && !whole;
  const changeRect = (next: CropRect) => {
    setRect(next);
    setAdjusted(true);
  };

  const submit = async () => {
    if (!attempt || !confirmed) return;
    setError(null);
    const outcome = await onUpload(attempt);
    if (outcome.ok) return;
    if (outcome.error === null) return;
    const e = outcome.error;
    // 처리 여부를 모르는 실패(네트워크·서버 응답 확인 실패)만 같은 키로 다시 보낼 수 있다. 서버가 거절했으면 새로 자르게 한다.
    const unknown = e instanceof ApiError && (e.isNetworkError || e.code === 'UNEXPECTED_RESPONSE' || e.status >= 500);
    if (e instanceof ApiError && e.code === 'RECEIPT_REVISION_CONFLICT') {
      setError('다른 곳에서 영수증이 먼저 바뀌었어요. 화면을 확인한 뒤 다시 등록해 주세요.');
    } else {
      setError(errorMessage(e));
    }
    if (!unknown) setAttempt((current) => (current ? { ...current, key: newIdempotencyKey(), expectedRevision } : current));
  };

  const title = step === 'pick' ? (replacing ? '영수증 교체' : '영수증 등록') : step === 'crop' ? '품목 부분 자르기' : '보내기 전에 확인';
  const footer = step === 'pick' ? undefined : step === 'crop' ? (
    <div className={s.btns}>
      <Button variant="secondary" disabled={working} onClick={() => input.current?.click()}>다른 사진</Button>
      <Button icon="crop" disabled={working || !canCrop} aria-busy={working} onClick={() => void crop()}>
        {working ? '자르는 중…' : '이 부분으로 자르기'}
      </Button>
    </div>
  ) : (
    <div className={s.btns}>
      <Button variant="secondary" disabled={busy} onClick={() => setStep('crop')}>다시 자르기</Button>
      <Button disabled={busy || !attempt || !confirmed} aria-busy={busy} onClick={() => void submit()}>
        {busy ? '보내는 중…' : replacing ? '이 사진으로 교체' : '등록하기'}
      </Button>
    </div>
  );

  return (
    <Sheet open={open} onClose={() => !busy && onClose()} variant="modal" title={title}
      subtitle="영수증과 분석 결과는 담당자에게만 보여요." footer={footer}>
      <input ref={input} type="file" accept="image/*" hidden onChange={(e) => void pick(e.target.files?.[0])} />
      <ol className={s.steps} aria-label="등록 단계">
        <li className={step === 'pick' ? s.stepOn : s.stepDone}>사진</li>
        <li className={step === 'crop' ? s.stepOn : step === 'preview' ? s.stepDone : ''}>자르기</li>
        <li className={step === 'preview' ? s.stepOn : ''}>확인</li>
      </ol>
      {error && <Callout tone="danger" icon="alert">{error}</Callout>}

      {step === 'pick' && (
        <div className={s.pick}>
          <Icon name="receipt" size={32} />
          <p>영수증 전체가 보이게 찍은 사진을 골라 주세요. 다음 단계에서 품목 부분만 잘라 보내요.</p>
          {replacing && replaceWarning && <Callout tone="warn" icon="alert">{replaceWarning}</Callout>}
          <Button icon="camera" disabled={working} aria-busy={working} onClick={() => input.current?.click()}>
            {working ? '사진을 여는 중…' : '사진 선택'}
          </Button>
          <small>JPEG·PNG 등 사진 파일. 보낼 때 5MB 이하 JPEG로 줄여요.</small>
        </div>
      )}

      {step === 'crop' && work && (
        <div className={s.cropWrap}>
          <Callout tone="warn" icon="alert">
            품목명과 수량만 남게 잘라 주세요. 카드번호, 승인번호, 전화번호가 들어가지 않게 해 주세요.
          </Callout>
          {workUrl ? (
            <Cropper src={workUrl} aspect={work.width / work.height} rect={rect} onChange={changeRect} />
          ) : (
            <div className={s.cropLoading} role="status">사진을 준비하고 있어요</div>
          )}
          <div className={s.cropTools}>
            <Button size="sm" variant="ghost" onClick={() => rotate(-1)}>왼쪽으로 돌리기</Button>
            <Button size="sm" variant="ghost" onClick={() => rotate(1)}>오른쪽으로 돌리기</Button>
          </div>
          <p className={s.cropHint}><Icon name="hand" size={16} /> 모서리를 끌어 크기를, 안쪽을 끌어 위치를 바꿔요.</p>
          {!adjusted && <p className={`${s.check} ${s.checkBad}`}>품목 부분에 맞게 영역을 직접 옮기거나 줄여 주세요.</p>}
          {adjusted && whole && <p className={`${s.check} ${s.checkBad}`}>사진 전체는 보낼 수 없어요. 품목 부분만 남게 줄여 주세요.</p>}
        </div>
      )}

      {step === 'preview' && result && (
        <div className={s.previewWrap}>
          {resultUrl && <img className={s.previewImg} src={resultUrl} alt="보낼 영수증 이미지" />}
          <p className={s.previewMeta}>{result.width}×{result.height} · {formatBytes(result.blob.size)}</p>
          <Callout tone="info" icon="info" title="이 이미지만 보내요">
            개인정보가 보이면 다시 잘라 주세요. 자르기만으로 모든 개인정보가 지워진다고 보장하지는 않아요.
          </Callout>
          {replacing && replaceWarning && <Callout tone="warn" icon="alert">{replaceWarning}</Callout>}
          <label className={s.confirmCheck}>
            <input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
            <span>품목명과 수량만 보이고 카드번호·승인번호·전화번호 같은 정보는 보이지 않는 것을 확인했어요.</span>
          </label>
        </div>
      )}
    </Sheet>
  );
}

type Drag = { mode: 'move' | 'nw' | 'ne' | 'sw' | 'se'; startX: number; startY: number; start: CropRect; width: number; height: number };

/** 자르기 영역 조절. 포인터 이벤트로 마우스·터치를 함께 처리한다 */
function Cropper({ src, aspect, rect, onChange }: { src: string; aspect: number; rect: CropRect; onChange: (rect: CropRect) => void }) {
  const stage = useRef<HTMLDivElement>(null);
  const drag = useRef<Drag | null>(null);

  const begin = (mode: Drag['mode']) => (e: ReactPointerEvent) => {
    const box = stage.current?.getBoundingClientRect();
    if (!box) return;
    e.preventDefault();
    e.stopPropagation();
    (e.currentTarget as Element).setPointerCapture(e.pointerId);
    drag.current = { mode, startX: e.clientX, startY: e.clientY, start: rect, width: box.width, height: box.height };
  };

  const move = (e: ReactPointerEvent) => {
    const d = drag.current;
    if (!d) return;
    const dx = (e.clientX - d.startX) / d.width;
    const dy = (e.clientY - d.startY) / d.height;
    const r = d.start;
    if (d.mode === 'move') {
      onChange(clampRect({ ...r, x: r.x + dx, y: r.y + dy }));
      return;
    }
    let { x, y, w, h } = r;
    const right = r.x + r.w;
    const bottom = r.y + r.h;
    if (d.mode === 'nw' || d.mode === 'sw') {
      x = Math.min(Math.max(0, r.x + dx), right - 0.08);
      w = right - x;
    } else {
      w = Math.min(Math.max(0.08, r.w + dx), 1 - r.x);
    }
    if (d.mode === 'nw' || d.mode === 'ne') {
      y = Math.min(Math.max(0, r.y + dy), bottom - 0.08);
      h = bottom - y;
    } else {
      h = Math.min(Math.max(0.08, r.h + dy), 1 - r.y);
    }
    onChange(clampRect({ x, y, w, h }));
  };

  const end = () => { drag.current = null; };
  const pct = (v: number) => `${v * 100}%`;

  return (
    <div className={s.cropStage}>
      <div ref={stage} className={s.cropImageBox} style={{ aspectRatio: String(aspect), width: `min(100%, calc(62vh * ${aspect.toFixed(4)}))` }}>
        <img src={src} alt="자를 영수증 사진" draggable={false} />
        <div
          className={s.cropFrame}
          style={{ left: pct(rect.x), top: pct(rect.y), width: pct(rect.w), height: pct(rect.h) }}
          aria-label="자르기 영역"
          onPointerDown={begin('move')}
          onPointerMove={move}
          onPointerUp={end}
          onPointerCancel={end}
        >
          {(['nw', 'ne', 'sw', 'se'] as const).map((corner) => (
            <span key={corner} className={`${s.handle} ${s[`h_${corner}`]}`}
              onPointerDown={begin(corner)} onPointerMove={move} onPointerUp={end} onPointerCancel={end} />
          ))}
        </div>
      </div>
    </div>
  );
}
