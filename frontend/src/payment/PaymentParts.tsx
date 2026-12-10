import type { ReactNode } from 'react';
import { Icon } from '../components/Icon';
import { won } from '../domain/format';
import { MOCK_SETTLEMENT_LABEL, TEST_PAYMENT_LABEL, type Tone } from './labels';
import s from './payment.module.css';

/** "테스트 결제 · 실제 돈이 나가지 않아요"(정책 10장). 모든 결제 화면에 붙인다 */
export function TestPaymentBadge() {
  return (
    <span className={s.mode}>
      <Icon name="info" size={13} strokeWidth={2.1} />
      {TEST_PAYMENT_LABEL}
    </span>
  );
}

/** "모의 정산 · 실제 지급 없음"(정책 10장). 모든 정산 화면에 붙인다 */
export function MockSettlementBadge() {
  return (
    <span className={`${s.mode} ${s.modeSettle}`}>
      <Icon name="info" size={13} strokeWidth={2.1} />
      {MOCK_SETTLEMENT_LABEL}
    </span>
  );
}

/** 결제 필수 모집 표시(상세 머리) */
export function PaymentRequiredFlag() {
  return (
    <span className={s.mode}>
      <Icon name="check" size={13} strokeWidth={2.1} />
      사전 테스트 결제
    </span>
  );
}

export function StateTag({ tone, children }: { tone: Tone; children: ReactNode }) {
  return <span className={`${s.tag} ${s[`t_${tone}`]}`}>{children}</span>;
}

/** 금액 줄. 값이 null이면 줄을 만들지 않는다 */
export function AmountRows({ rows, check }: { rows: { label: ReactNode; amount: number | null; total?: boolean }[]; check?: ReactNode }) {
  const shown = rows.filter((row) => row.amount !== null);
  if (shown.length === 0) return null;
  return (
    <>
      <dl className={s.amounts}>
        {shown.map((row, index) => (
          <div key={index} className={row.total ? s.total : undefined}>
            <dt>{row.label}</dt>
            <dd>{won(row.amount as number)}</dd>
          </div>
        ))}
      </dl>
      {check && <p className={s.check}>{check}</p>}
    </>
  );
}
