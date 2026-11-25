import { useId, type ReactNode } from 'react';
import type { ComparisonResult, PurchaseResult, RecruitmentStatus } from '../domain/types';
import { COMPARISON_LABEL, RESULT_LABEL, STATUS_FLOW, STATUS_LABEL, STATUS_STEP_LABEL } from '../domain/labels';
import { Icon, type IconName } from './Icon';
import s from './status.module.css';

const statusClass: Record<RecruitmentStatus, string> = {
  OPEN: s.open,
  CLOSED: s.closed,
  PURCHASING: s.purchasing,
  PURCHASE_CONFIRMED: s.confirmed,
  COMPLETED: s.completed,
  CANCELLED: s.cancelled,
};

/** 상태별 모양 기호: 색을 구분하기 어려워도 모양과 글자로 구분된다 */
export function StatusGlyph({ status, size = 12 }: { status: RecruitmentStatus; size?: number }) {
  const common = { width: size, height: size, viewBox: '0 0 12 12', 'aria-hidden': true } as const;
  switch (status) {
    case 'OPEN':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <circle cx="6" cy="6" r="1.9" fill="currentColor" />
        </svg>
      );
    case 'CLOSED':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <path d="M3.4 6h5.2" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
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
          <path d="M3.6 6.2 5.3 7.8 8.5 4.4" fill="none" stroke="var(--text-inverse)" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      );
    case 'COMPLETED':
      return (
        <svg {...common}>
          <rect x="1.4" y="1.4" width="9.2" height="9.2" rx="2.4" fill="currentColor" />
        </svg>
      );
    case 'CANCELLED':
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="4.6" fill="none" stroke="currentColor" strokeWidth="1.6" />
          <path d="M3.2 8.8 8.8 3.2" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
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
      <StatusGlyph status={status} size={size === 'sm' ? 11 : 12} />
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

// ── 진행 단계: 5칸 진행 막대 ──────────────────────────
export function StepProgress({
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
    <div className={`${s.steps} ${statusClass[status]}`}>
      <ol className={s.stepTrack} aria-label="진행 단계">
        {STATUS_FLOW.map((step, i) => {
          const state = cancelled && i > currentIndex ? 'cut' : i < currentIndex ? 'done' : i === currentIndex ? 'current' : 'todo';
          const showCancel = cancelled && i === currentIndex;
          return (
            <li key={step} className={`${s.step} ${s[state]}`} aria-current={state === 'current' ? 'step' : undefined}>
              <span className={s.stepBar} />
              <span className={s.stepLabel}>
                {state === 'current' && <StatusGlyph status={showCancel ? 'CANCELLED' : step} size={12} />}
                {showCancel ? STATUS_STEP_LABEL.CANCELLED : STATUS_STEP_LABEL[step]}
              </span>
            </li>
          );
        })}
      </ol>
      {caption && <p className={s.stepCaption}>{caption}</p>}
    </div>
  );
}

// ── 정원: 남은 수량 우선 + 진행률 바 ─────────────────────
export function CapacityMeter({
  ordered,
  max,
  adding = 0,
  size = 'md',
  lead,
}: {
  ordered: number;
  max: number;
  adding?: number;
  size?: 'md' | 'lg';
  /** 기본 문구("n잔 더 주문 가능") 대신 쓸 문구 */
  lead?: ReactNode;
}) {
  const total = ordered + adding;
  const left = max - total;
  const full = left <= 0;
  const pct = (n: number) => `${Math.max(0, Math.min(100, (n / max) * 100))}%`;
  return (
    <div className={`${s.meter} ${size === 'lg' ? s.meterLg : ''} ${full ? s.meterFull : ''}`}>
      <div className={s.meterRow}>
        <span className={s.meterLead}>
          {lead ??
            (full ? (
              <>
                <Icon name="lock" size={size === 'lg' ? 16 : 14} strokeWidth={2} /> 정원 도달
              </>
            ) : (
              <>
                <b>{left}잔</b> 더 주문 가능
              </>
            ))}
        </span>
        <span className={s.meterCount}>
          <b>{total}</b> / {max}잔
        </span>
      </div>
      <div className={s.bar} role="progressbar" aria-valuemin={0} aria-valuemax={max} aria-valuenow={total} aria-label="주문 수량">
        <span className={s.barFill} style={{ width: pct(ordered) }} />
        {adding > 0 && <span className={s.barAdd} style={{ left: pct(ordered), width: pct(adding) }} />}
      </div>
    </div>
  );
}

// ── 마감·복귀 시각 ────────────────────────────────
export function TimePair({
  deadline,
  back,
  size = 'md',
  deadlineLabel = '모집 마감',
  muted = false,
}: {
  deadline: string;
  back: string;
  size?: 'md' | 'lg';
  deadlineLabel?: string;
  muted?: boolean;
}) {
  return (
    <dl className={`${s.times} ${size === 'lg' ? s.timesLg : ''} ${muted ? s.timesMuted : ''}`}>
      <div>
        <dt>{deadlineLabel}</dt>
        <dd>{deadline}</dd>
      </div>
      <div>
        <dt>예상 복귀</dt>
        <dd>{back}</dd>
      </div>
    </dl>
  );
}

// ── 배지 ─────────────────────────────────────────
const badgeIcon: Partial<Record<string, IconName>> = { soon: 'clock', full: 'lock' };

export function Badge({
  tone,
  children,
}: {
  tone: 'soon' | 'full' | 'recheck' | 'auto' | 'neutral' | 'mine' | 'edited';
  children: ReactNode;
}) {
  const icon = badgeIcon[tone];
  return (
    <span className={`${s.badge} ${s[`b_${tone}`]}`}>
      {icon && <Icon name={icon} size={13} strokeWidth={2.1} />}
      {children}
    </span>
  );
}
