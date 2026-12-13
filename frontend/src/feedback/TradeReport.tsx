/**
 * 일반 거래 신고(Task 10-F, 계약 10-3).
 *
 * - 참여자: 내 결제(A4)에 양수 정산 몫이 있고 구매 확정·완료면 상세에 "거래 신고" 카드를 보인다. `participationId`는 보내지 않는다.
 * - 담당자: 결제 현황(A6)의 양수 정산 행마다 "신고" 버튼. 그 행의 `participationId`를 보낸다.
 * - 미수령 신고("받지 못했어요", A8)와 별개다. 거래 신고는 정산 보류·환불·포인트·실적을 바꾸지 않고 접수만 한다.
 * - 201이면 "신고 접수됨", 409 `TRADE_REPORT_ALREADY_EXISTS`면 "이미 접수됨"으로 바꾼다. 신고 조회 API가 없어 이 표시는 화면을 다시 열면 사라지며,
 *   다시 보내면 서버가 이미 접수됨으로 알려 준다. 요청 하나가 끝날 때까지 다시 보내지 않는다.
 */
import { useEffect, useId, useRef, useState } from 'react';
import { ApiError, isAccountChanged } from '../api/client';
import { isOutcomeUnknown, type MyPayment } from '../api/payments';
import type { RecruitmentDetail } from '../api/recruitments';
import {
  submitTradeReport,
  TRADE_REPORT_ALREADY_EXISTS,
  TRADE_REPORT_DETAIL_MAX,
  TRADE_REPORT_REASONS,
  tradeReportDetailError,
  tradeReportErrorMessage,
  type TradeReportReason,
} from '../api/tradeReports';
import type { QueryState } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { Sheet } from '../components/Sheet';
import { useToast } from '../components/toast';
import { Button, Callout, Field, Section } from '../components/ui';
import { afterConfirm } from '../payment/labels';
import { StateTag } from '../payment/PaymentParts';
import f from './feedback.module.css';

type Outcome = null | 'created' | 'exists';

/** 신고 버튼과 입력 시트. 접수 결과를 버튼 자리에 표시한다 */
export function TradeReportButton({ recruitmentId, participationId, counterpart, reporter, onStale, label = '신고' }: {
  recruitmentId: number;
  /** 담당자가 신고할 참여(A6). 참여자는 넘기지 않는다 */
  participationId?: number;
  /** 상대방 닉네임 */
  counterpart: string;
  reporter: 'host' | 'participant';
  /** 모집 상태나 정산 몫이 바뀌었을 수 있을 때 다시 읽는다 */
  onStale: () => void;
  label?: string;
}) {
  const { session } = useAuth();
  const { showToast } = useToast();
  const groupId = useId();
  const [open, setOpen] = useState(false);
  const [outcome, setOutcome] = useState<Outcome>(null);
  const [reason, setReason] = useState<TradeReportReason | null>(null);
  const [detail, setDetail] = useState('');
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const inFlight = useRef(false);
  const mounted = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  if (outcome) {
    return <StateTag tone={outcome === 'created' ? 'done' : 'muted'}>{outcome === 'created' ? '신고 접수됨' : '이미 접수된 신고'}</StateTag>;
  }

  const detailError = tradeReportDetailError(detail);
  const current = () => mounted.current && Boolean(session?.isCurrent());

  const close = () => {
    if (busy) return;
    setOpen(false);
    setError(null);
  };

  const submit = async () => {
    if (inFlight.current || !session?.isCurrent()) return;
    if (!reason || detailError) {
      setTouched(true);
      return;
    }
    inFlight.current = true;
    setBusy(true);
    setError(null);
    try {
      await submitTradeReport(recruitmentId, reason, detail.trim(), participationId);
      if (!current()) return;
      setOutcome('created');
      setOpen(false);
      showToast('신고 접수 완료');
    } catch (err) {
      if (!current()) return;
      const code = err instanceof ApiError ? err.code : '';
      if (code === TRADE_REPORT_ALREADY_EXISTS) {
        setOutcome('exists');
        setOpen(false);
        showToast('이미 접수된 신고입니다');
        return;
      }
      if (isOutcomeUnknown(err)) {
        // 네트워크 오류 뒤에 다시 보내도 서버에는 한 건만 남는다(중복이면 이미 접수됨).
        setError('신고 접수 결과를 확인하지 못했습니다. 다시 보내도 같은 거래의 신고는 한 번만 접수됩니다.');
        return;
      }
      setError(tradeReportErrorMessage(err));
      if (code !== 'INVALID_INPUT' && (isAccountChanged(err) || (err instanceof ApiError && (err.status === 404 || err.status === 409)))) onStale();
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(false);
    }
  };

  return (
    <>
      <Button size="sm" variant={reporter === 'host' ? 'ghost' : 'secondary'} icon="alert" onClick={() => { setError(null); setOpen(true); }}>
        {label}
      </Button>
      <Sheet open={open} onClose={close}
        title={reporter === 'host' ? `참여자 ${counterpart}님을 신고하시겠습니까?` : `담당자 ${counterpart}님과의 거래를 신고하시겠습니까?`}
        footer={<>
          {error && <Callout tone="danger" icon="alert">{error}</Callout>}
          <Button block size="lg" variant="danger" disabled={busy || (touched && (!reason || Boolean(detailError)))} aria-busy={busy}
            onClick={() => void submit()}>
            {busy ? '접수하는 중…' : '신고 접수'}
          </Button>
        </>}>
        <div className={f.reportBody}>
          <p className={f.reportNote}>
            신고는 기록으로 접수됩니다. 정산·환불·기여 포인트는 바뀌지 않고, 상대방에게 내용이 보이지 않습니다. 접수한 뒤에는 고치거나 취소할 수 없습니다.
          </p>
          {reporter === 'participant' && (
            <p className={f.reportNote}>음료를 받지 못했다면 "받지 못했습니다"(미수령 신고)로 알려야 담당자 몫의 정산이 보류됩니다.</p>
          )}
          <fieldset className={f.reasons} disabled={busy} aria-describedby={touched && !reason ? `${groupId}-e` : undefined}>
            <legend className={f.reasonLegend}>신고 유형</legend>
            {TRADE_REPORT_REASONS.map((option) => (
              <label key={option.value} className={`${f.reason} ${reason === option.value ? f.reasonOn : ''}`}>
                <input type="radio" name={groupId} value={option.value} checked={reason === option.value}
                  onChange={() => setReason(option.value)} />
                <span>
                  <b>{option.label}</b>
                  <small>{option.hint}</small>
                </span>
              </label>
            ))}
            {touched && !reason && <p id={`${groupId}-e`} className={f.reasonError}>신고 유형을 골라 주세요</p>}
          </fieldset>
          <Field label="상세 사유" multiline rows={4} value={detail} disabled={busy}
            placeholder="예: 확정된 내역과 다른 메뉴를 받았습니다"
            error={touched ? detailError : undefined}
            hint={`줄바꿈 없이 ${TRADE_REPORT_DETAIL_MAX}자까지 · ${[...detail.trim()].length}/${TRADE_REPORT_DETAIL_MAX}`}
            onChange={(event) => { setDetail(event.target.value); setTouched(true); }} />
        </div>
      </Sheet>
    </>
  );
}

/** 참여자의 거래 신고 카드. 양수 정산 몫이 있는 구매 확정·완료 모집에서만 보인다 */
export function ParticipantTradeReport({ r, payment, onStale }: {
  r: RecruitmentDetail;
  payment: QueryState<MyPayment | null>;
  onStale: () => void;
}) {
  const settle = payment.data?.paymentRequired ? payment.data.settlement : null;
  if (!settle || settle.amount <= 0 || !afterConfirm(r.status)) return null;
  return (
    <Section title="거래 신고" tone="private">
      <div className={f.inlineAction}>
        <span>담당자와의 거래에 문제가 있었다면 알려 주세요. 정산이나 환불에는 영향이 없습니다.</span>
        <TradeReportButton recruitmentId={r.recruitmentId} counterpart={r.hostNickname} reporter="participant"
          onStale={() => { payment.reload(); onStale(); }} label="담당자 신고" />
      </div>
    </Section>
  );
}
