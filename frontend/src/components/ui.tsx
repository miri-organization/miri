import { useId, type ButtonHTMLAttributes, type InputHTMLAttributes, type ReactNode } from 'react';
import { Link } from 'react-router';
import { Icon, type IconName } from './Icon';
import s from './ui.module.css';

// ── 버튼 ─────────────────────────────────────────
type Variant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'quiet';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant;
  size?: 'md' | 'sm' | 'lg';
  block?: boolean;
  icon?: IconName;
  to?: string;
}

export function Button({ variant = 'primary', size = 'md', block, icon, to, className, children, ...rest }: ButtonProps) {
  const cls = `${s.btn} ${s[variant]} ${s[`size_${size}`]} ${block ? s.block : ''} ${className ?? ''}`;
  const inner = (
    <>
      {icon && <Icon name={icon} size={size === 'sm' ? 16 : 18} />}
      <span>{children}</span>
    </>
  );
  if (to) {
    return (
      <Link to={to} className={cls}>
        {inner}
      </Link>
    );
  }
  return (
    <button type="button" className={cls} {...rest}>
      {inner}
    </button>
  );
}

export function IconButton({
  icon,
  label,
  className,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { icon: IconName; label: string }) {
  return (
    <button type="button" className={`${s.iconBtn} ${className ?? ''}`} aria-label={label} title={label} {...rest}>
      <Icon name={icon} size={20} />
    </button>
  );
}

// ── 입력 필드 ─────────────────────────────────────
interface FieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'size'> {
  label: string;
  hint?: ReactNode;
  error?: string;
  locked?: string;
  multiline?: boolean;
  rows?: number;
  suffix?: ReactNode;
  icon?: IconName;
}

export function Field({ label, hint, error, locked, multiline, rows = 3, suffix, icon, className, ...rest }: FieldProps) {
  const id = useId();
  const describedBy = error || hint || locked ? `${id}-d` : undefined;
  const disabled = rest.disabled || Boolean(locked);
  const control = multiline ? (
    <textarea
      id={id}
      rows={rows}
      className={s.input}
      aria-invalid={Boolean(error)}
      aria-describedby={describedBy}
      disabled={disabled}
      value={rest.value as string}
      defaultValue={rest.defaultValue as string}
      placeholder={rest.placeholder}
      onChange={rest.onChange as never}
    />
  ) : (
    <input id={id} className={s.input} aria-invalid={Boolean(error)} aria-describedby={describedBy} {...rest} disabled={disabled} />
  );
  return (
    <div className={`${s.field} ${error ? s.hasError : ''} ${locked ? s.isLocked : ''} ${className ?? ''}`}>
      <label htmlFor={id} className={s.label}>
        {label}
        {locked && (
          <span className={s.lockTag}>
            <Icon name="lock" size={13} /> 변경 불가
          </span>
        )}
      </label>
      <div className={s.control}>
        {icon && <Icon name={icon} size={18} className={s.controlIcon} />}
        {control}
        {suffix && <span className={s.suffix}>{suffix}</span>}
      </div>
      {(error || locked || hint) && (
        <p id={describedBy} className={error ? s.error : s.hint}>
          {error ? (
            <>
              <Icon name="alert" size={14} /> {error}
            </>
          ) : (
            (locked ?? hint)
          )}
        </p>
      )}
    </div>
  );
}

// ── 수량 스테퍼 ───────────────────────────────────
export function Stepper({
  value,
  onChange,
  min = 0,
  max = 99,
  size = 'md',
  label,
  unknown = false,
}: {
  value: number | null;
  onChange: (next: number) => void;
  min?: number;
  max?: number;
  size?: 'md' | 'lg';
  label: string;
  unknown?: boolean;
}) {
  const v = value ?? 0;
  return (
    <div className={`${s.stepper} ${size === 'lg' ? s.stepperLg : ''} ${unknown ? s.stepperUnknown : ''}`} role="group" aria-label={label}>
      <button type="button" onClick={() => onChange(Math.max(min, v - 1))} disabled={!unknown && v <= min} aria-label={`${label} 줄이기`}>
        <Icon name="minus" size={size === 'lg' ? 22 : 18} strokeWidth={2.2} />
      </button>
      <output aria-live="polite">{unknown ? '–' : v}</output>
      <button type="button" onClick={() => onChange(unknown ? max : Math.min(max, v + 1))} disabled={!unknown && v >= max} aria-label={`${label} 늘리기`}>
        <Icon name="plus" size={size === 'lg' ? 22 : 18} strokeWidth={2.2} />
      </button>
    </div>
  );
}

// ── 세그먼트 탭 ───────────────────────────────────
export function Segmented<T extends string>({
  value,
  options,
  onChange,
  label,
  size = 'md',
}: {
  value: T;
  options: { value: T; label: ReactNode }[];
  onChange: (v: T) => void;
  label: string;
  size?: 'md' | 'sm';
}) {
  return (
    <div className={`${s.seg} ${size === 'sm' ? s.segSm : ''}`} role="tablist" aria-label={label}>
      {options.map((o) => (
        <button
          key={o.value}
          type="button"
          role="tab"
          aria-selected={o.value === value}
          className={o.value === value ? s.segOn : ''}
          onClick={() => onChange(o.value)}
        >
          {o.label}
        </button>
      ))}
    </div>
  );
}

/** 밑줄형 탭 (화면 내 상위 구분) */
export function Tabs<T extends string>({
  value,
  options,
  onChange,
  label,
}: {
  value: T;
  options: { value: T; label: string; count?: number }[];
  onChange: (v: T) => void;
  label: string;
}) {
  return (
    <div className={s.tabs} role="tablist" aria-label={label}>
      {options.map((o) => (
        <button
          key={o.value}
          type="button"
          role="tab"
          aria-selected={o.value === value}
          className={o.value === value ? s.tabOn : ''}
          onClick={() => onChange(o.value)}
        >
          {o.label}
          {o.count !== undefined && <span className={s.tabCount}>{o.count}</span>}
        </button>
      ))}
    </div>
  );
}

// ── 섹션 ─────────────────────────────────────────
export function Section({
  title,
  aside,
  children,
  id,
  tone = 'plain',
  description,
}: {
  title: ReactNode;
  aside?: ReactNode;
  children: ReactNode;
  id?: string;
  tone?: 'plain' | 'host' | 'private';
  description?: ReactNode;
}) {
  return (
    <section className={`${s.section} ${s[`tone_${tone}`]}`} id={id}>
      <header className={s.sectionHead}>
        <h2>{title}</h2>
        {aside && <div className={s.sectionAside}>{aside}</div>}
      </header>
      {description && <p className={s.sectionDesc}>{description}</p>}
      {children}
    </section>
  );
}

// ── 안내 상자 ─────────────────────────────────────
export function Callout({
  tone = 'info',
  icon,
  title,
  children,
  action,
}: {
  tone?: 'info' | 'warn' | 'danger' | 'success' | 'muted';
  icon?: IconName;
  title?: ReactNode;
  children?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className={`${s.callout} ${s[`c_${tone}`]}`} role={tone === 'danger' ? 'alert' : undefined}>
      {icon && <Icon name={icon} size={18} className={s.calloutIcon} />}
      <div className={s.calloutBody}>
        {title && <p className={s.calloutTitle}>{title}</p>}
        {children && <div className={s.calloutText}>{children}</div>}
        {action && <div className={s.calloutAction}>{action}</div>}
      </div>
    </div>
  );
}

/** 정보 행 (라벨 + 값) */
export function InfoRow({ icon, label, children }: { icon: IconName; label: string; children: ReactNode }) {
  return (
    <div className={s.infoRow}>
      <Icon name={icon} size={18} className={s.infoIcon} />
      <span className={s.infoLabel}>{label}</span>
      <span className={s.infoValue}>{children}</span>
    </div>
  );
}
