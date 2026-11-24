import { useId, type ReactNode } from 'react';
import type { ComparisonResult, PurchaseResult, RecruitmentStatus } from '../domain/types';
import { COMPARISON_LABEL, RESULT_LABEL, STATUS_FLOW, STATUS_LABEL, STATUS_STEP_LABEL } from '../domain/labels';
import s from './status.module.css';

const statusClass: Record<RecruitmentStatus, string> = {
  OPEN: s.open,
  CLOSED: s.closed,
  PURCHASING: s.purchasing,
  PURCHASE_CONFIRMED: s.confirmed,
  COMPLETED: s.completed,
  CANCELLED: s.cancelled,
};

/** 상태별 모양 기호: 색을 구분하기 어려워도 모양으로 구분된다 */
export function StatusGlyph({ status, size = 12 }: { status: RecruitmentStatus; size?: number }) {
  const common = { width: size, height: size, viewBox: '0 0 12 12', 'aria-hidden': true } as const;
  switch (status) {
    case 'OPEN':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <circle cx="6" cy="6" r="1.8" fill="currentColor" />
        </svg>
      );
    case 'CLOSED':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <path d="M3.4 6h5.2" stroke="currentColor" strokeWidth="1.8" />
        </svg>
      );
    case 'PURCHASING':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <path d="M6 1.4a4.6 4.6 0 0 1 0 9.2z" fill="currentColor" />
        </svg>
      );
    case 'PURCHASE_CONFIRMED':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="5.4" fill="currentColor" />
          <path d="M3.6 6.2 5.3 7.8 8.5 4.4" fill="none" stroke="var(--c-surface)" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      );
    case 'COMPLETED':
      return (
        <svg {...common}>
          <rect x="1.2" y="1.2" width="9.6" height="9.6" rx="2" fill="currentColor" />
        </svg>
      );
    case 'CANCELLED':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <path d="M3 9 9 3" stroke="currentColor" strokeWidth="1.6" />
        </svg>
      );
  }
}

export function StatusChip({
  status,
  size = 'md',
  label,
}: {
  status: RecruitmentStatus;
  size?: 'sm' | 'md';
  label?: string;
}) {
  return (
    <span className={`${s.chip} ${statusClass[status]} ${size === 'sm' ? s.chipSm : ''}`}>
      <StatusGlyph status={status} size={size === 'sm' ? 10 : 12} />
      {label ?? STATUS_LABEL[status]}
    </span>
  );
}

// ── 구매 결과: 잔 채움 정도 ─────────────────────────
const resultClass: Record<PurchaseResult, string> = {
  UNCONFIRMED: s.rUnknown,
  FULL: s.rFull,
  PARTIAL: s.rPartial,
  NONE: s.rNone,
};

export function CupGlyph({ result, size = 16 }: { result: PurchaseResult; size?: number }) {
  const cup = 'M3 3.5h10l-1.2 10a1 1 0 0 1-1 .9H5.2a1 1 0 0 1-1-.9z';
  const clipId = `cup${useId().replace(/[^a-zA-Z0-9]/g, '')}`;
  return (
    <svg width={size} height={size} viewBox="0 0 16 16" aria-hidden>
      <defs>
        <clipPath id={clipId}>
          <path d={cup} />
        </clipPath>
      </defs>
      {result === 'FULL' && <rect x="0" y="5" width="16" height="11" fill="currentColor" clipPath={`url(#${clipId})`} />}
      {result === 'PARTIAL' && <rect x="0" y="9.4" width="16" height="7" fill="currentColor" clipPath={`url(#${clipId})`} />}
      <path
        d={cup}
        fill="none"
        stroke="currentColor"
        strokeWidth="1.4"
        strokeLinejoin="round"
        strokeDasharray={result === 'UNCONFIRMED' ? '2 1.6' : undefined}
      />
      <path d="M2.2 3.5h11.6" stroke="currentColor" strokeWidth="1.4" strokeLinecap="round" />
      {result === 'NONE' && <path d="M2 14.5 14 2.5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />}
    </svg>
  );
}

export function ResultMark({ result, compact = false }: { result: PurchaseResult; compact?: boolean }) {
  return (
    <span className={`${s.result} ${resultClass[result]} ${compact ? s.resultCompact : ''}`}>
      <CupGlyph result={result} size={compact ? 14 : 16} />
      {RESULT_LABEL[result]}
    </span>
  );
}

// ── AI 비교 결과 ───────────────────────────────────
const compareClass: Record<ComparisonResult, string> = {
  MATCH: s.cMatch,
  MISMATCH: s.cMismatch,
  UNKNOWN: s.cUnknown,
};
const compareSymbol: Record<ComparisonResult, string> = { MATCH: '=', MISMATCH: '≠', UNKNOWN: '?' };

export function CompareMark({ result }: { result: ComparisonResult }) {
  return (
    <span className={`${s.compare} ${compareClass[result]}`}>
      <b aria-hidden>{compareSymbol[result]}</b>
      {COMPARISON_LABEL[result]}
    </span>
  );
}

// ── 진행 단계: 모집에서 픽업까지 한 줄 노선 ─────────────
export function RunLine({
  status,
  cancelledFrom = 'OPEN',
  caption,
}: {
  status: RecruitmentStatus;
  cancelledFrom?: RecruitmentStatus;
  caption?: string;
}) {
  const cancelled = status === 'CANCELLED';
  const currentIndex = STATUS_FLOW.indexOf(cancelled ? cancelledFrom : status);

  return (
    <div className={`${s.run} ${statusClass[status]}`}>
      <ol className={s.runTrack} aria-label="진행 단계">
        {STATUS_FLOW.map((step, i) => {
          const state = i < currentIndex ? 'done' : i === currentIndex ? 'current' : 'todo';
          const showCancel = cancelled && i === currentIndex;
          return (
            <li
              key={step}
              className={`${s.runStep} ${s[state]} ${cancelled && i > currentIndex ? s.cut : ''}`}
              aria-current={state === 'current' ? 'step' : undefined}
            >
              <span className={s.runNode}>
                {showCancel ? <StatusGlyph status="CANCELLED" size={14} /> : state === 'current' ? <StatusGlyph status={step} size={14} /> : null}
              </span>
              <span className={s.runLabel}>{showCancel ? STATUS_STEP_LABEL.CANCELLED : STATUS_STEP_LABEL[step]}</span>
            </li>
          );
        })}
      </ol>
      {caption && <p className={s.runCaption}>{caption}</p>}
    </div>
  );
}

// ── 정원: 잔 슬롯 ─────────────────────────────────
export function CapacityCups({
  ordered,
  max,
  adding = 0,
  size = 'md',
}: {
  ordered: number;
  max: number;
  adding?: number;
  size?: 'md' | 'lg';
}) {
  const full = ordered >= max;
  const useSlots = max <= 16;
  return (
    <div className={`${s.cap} ${size === 'lg' ? s.capLg : ''}`}>
      {useSlots ? (
        <span className={s.slots} aria-hidden>
          {Array.from({ length: max }, (_, i) => (
            <span
              key={i}
              className={`${s.slot} ${i < ordered ? s.slotOn : i < ordered + adding ? s.slotAdd : ''} ${full ? s.slotFull : ''}`}
            />
          ))}
        </span>
      ) : (
        <span className={s.bar} aria-hidden>
          <span style={{ width: `${Math.min(100, (ordered / max) * 100)}%` }} />
        </span>
      )}
      <span className={s.capText}>
        <b>{ordered + adding}</b>/{max}잔
      </span>
    </div>
  );
}

// ── 마감·복귀 시각 쌍 ─────────────────────────────
export function TimePair({
  deadline,
  back,
  emphasis = 'deadline',
  size = 'md',
  deadlineLabel = '마감',
}: {
  deadline: string;
  back: string;
  emphasis?: 'deadline' | 'none';
  size?: 'md' | 'lg';
  deadlineLabel?: string;
}) {
  return (
    <dl className={`${s.times} ${size === 'lg' ? s.timesLg : ''}`}>
      <div className={emphasis === 'deadline' ? s.timeStrong : ''}>
        <dt>{deadlineLabel}</dt>
        <dd>{deadline}</dd>
      </div>
      <span className={s.timeArrow} aria-hidden />
      <div>
        <dt>복귀</dt>
        <dd>{back}</dd>
      </div>
    </dl>
  );
}

// ── 배지 ─────────────────────────────────────────
export function Badge({
  tone,
  children,
}: {
  tone: 'soon' | 'full' | 'recheck' | 'auto' | 'neutral' | 'mine' | 'edited';
  children: ReactNode;
}) {
  return <span className={`${s.badge} ${s[`b_${tone}`]}`}>{children}</span>;
}
