/**
 * 구매 관리 (담당자 · 구매 진행 중)
 * ① 메뉴별 합산 ② 영수증·AI ③ 실제 구매 수량 ④ 참여자별 요청 금액 ⑤ 확정
 * 화면 조작은 동작하지만 확정·검증 정책은 이후 기능 단계에서 구현한다.
 * 아래 '남은 일' 목록은 화면 표시용으로만 계산한다.
 */
import { useMemo, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router';
import { ActionBar, MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { Badge, CupGlyph, ResultMark, StatusChip } from '../components/status';
import { Button, Callout, Field, Section, Segmented, Stepper } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { cupsOf, resultOf, summarizeByMenu, won } from '../domain/format';
import { ANALYSIS_LABEL, RESULT_LABEL, STATUS_LABEL } from '../domain/labels';
import type { ConfirmPath, Order, PurchaseResult } from '../domain/types';
import { ordersByRecruitment, receiptAnalysis, recruitments } from '../mock/sampleData';
import { NotFoundPage } from './NotFoundPage';
import { PendingFeature } from './PendingFeature';
import { ReceiptModal } from './ReceiptModal';
import L from './layout.module.css';
import s from './PurchasePage.module.css';

const clone = (orders: Order[]): Order[] => orders.map((o) => ({ ...o, items: o.items.map((i) => ({ ...i })) }));

interface Blocker {
  id: string;
  text: string;
  target: string;
}

/** 구매 관리(F-5에서 구매 API로 연결). 그 전에는 저장되지 않는 구매 결과·성공 안내를 보여 주지 않는다. */
export function PurchasePage() {
  const { id } = useParams();
  return (
    <PendingFeature
      title="구매 관리"
      heading="구매 관리는 준비 중이에요"
      message="실제 구매 수량·요청 금액 기록과 구매 확정은 구매 연동(F-5) 이후에 사용할 수 있어요."
      back={id ? `/r/${id}` : '/'}
      backLabel="모집 상세로"
    />
  );
}

/** 기존 프로토타입(샘플 데이터, 저장하지 않음). F-5에서 실제 API로 옮긴다. */
export function PurchasePagePrototype() {
  const { id } = useParams();
  const demo = useDemo();
  const base = recruitments.find((r) => r.id === id);
  const [orders, setOrders] = useState<Order[]>(() => clone((id && ordersByRecruitment[id]) || ordersByRecruitment['r-101']));
  const [view, setView] = useState<'menu' | 'member'>('menu');
  const [receiptOpen, setReceiptOpen] = useState(false);
  const [path, setPath] = useState<ConfirmPath | null>(null);
  const [unexplained, setUnexplained] = useState(receiptAnalysis.lines.filter((l) => l.result !== 'MATCH').length);
  const [bulkAsk, setBulkAsk] = useState(false);
  const [finalAsk, setFinalAsk] = useState(false);
  const [checked, setChecked] = useState(false);
  const [blockersOpen, setBlockersOpen] = useState(false);

  const menus = useMemo(() => summarizeByMenu(orders), [orders]);
  if (!base) return <NotFoundPage />;
  const status = demo.status ?? 'PURCHASING';

  if (demo.role !== 'HOST' || status !== 'PURCHASING') {
    return (
      <>
        <MobileHeader back={`/r/${base.id}`} title="구매 관리" />
        <div className={`${L.page} ${L.narrow}`}>
          <div className={L.empty}>
            <Icon name="lock" size={28} />
            <h2>{demo.role !== 'HOST' ? '구매 담당자만 볼 수 있어요' : `${STATUS_LABEL[status]} 상태에서는 구매 관리를 열 수 없어요`}</h2>
            <p>구매 관리는 담당자가 구매 진행 중일 때만 사용해요.</p>
            <Button to={`/r/${base.id}`} variant="secondary">
              모집 상세로
            </Button>
          </div>
        </div>
      </>
    );
  }

  // ── 표시용 집계 ──
  const allItems = orders.flatMap((o) => o.items);
  const counts = allItems.reduce<Record<PurchaseResult, number>>(
    (acc, i) => ({ ...acc, [resultOf(i)]: acc[resultOf(i)] + 1 }),
    { UNCONFIRMED: 0, FULL: 0, PARTIAL: 0, NONE: 0 },
  );
  const exceptions = allItems.filter((i) => i.actualQuantity !== null && i.actualQuantity < i.quantity).length;
  const missingReason = allItems.filter((i) => i.actualQuantity !== null && i.actualQuantity < i.quantity && !i.shortReason?.trim()).length;
  const others = orders.filter((o) => !o.isHost);
  const isAutoZero = (o: Order) => o.items.every((i) => i.actualQuantity === 0);
  const missingAmount = others.filter((o) => !isAutoZero(o) && o.requestedAmount === null).length;
  const recheck = others.filter((o) => !isAutoZero(o) && o.amountNeedsRecheck).length;
  const anyBought = allItems.some((i) => (i.actualQuantity ?? 0) > 0);
  const allRecordedZero = allItems.every((i) => i.actualQuantity === 0);
  const totalAmount = others.reduce((sum, o) => sum + (isAutoZero(o) ? 0 : (o.requestedAmount ?? 0)), 0);

  const blockers: Blocker[] = [];
  if (counts.UNCONFIRMED) blockers.push({ id: 'u', text: `구매 수량을 확인하지 않은 품목 ${counts.UNCONFIRMED}개`, target: 'sec-actual' });
  if (missingReason) blockers.push({ id: 'r', text: `적게 산 이유가 비어 있는 품목 ${missingReason}개`, target: 'sec-actual' });
  if (missingAmount) blockers.push({ id: 'a', text: `요청 금액을 입력하지 않은 참여자 ${missingAmount}명`, target: 'sec-amount' });
  if (recheck) blockers.push({ id: 'c', text: `구매 수량이 바뀌어 금액을 다시 확인할 참여자 ${recheck}명`, target: 'sec-amount' });
  if (!path) blockers.push({ id: 'p', text: '구매 확인 방법을 골라 주세요 (AI 결과 사용 또는 수동 확인)', target: 'sec-receipt' });
  if (path === 'AI' && unexplained > 0) blockers.push({ id: 'x', text: `설명이 필요한 AI 비교 항목 ${unexplained}건`, target: 'sec-receipt' });
  if (allRecordedZero) blockers.push({ id: 'z', text: '산 음료가 하나도 없어요. 확정 대신 모집을 취소해야 해요', target: 'sec-confirm' });

  // ── 조작 ──
  const setQty = (orderIdx: number, itemId: string, q: number) =>
    setOrders((list) =>
      list.map((o, idx) => {
        if (idx !== orderIdx) return o;
        const wasZero = isAutoZero(o);
        const items = o.items.map((i) => (i.id === itemId ? { ...i, actualQuantity: q } : i));
        const next = { ...o, items };
        if (o.isHost) return next;
        const nowZero = items.every((i) => i.actualQuantity === 0);
        if (nowZero) return { ...next, requestedAmount: 0, amountNeedsRecheck: false };
        if (wasZero) return { ...next, requestedAmount: null, amountNeedsRecheck: false };
        return { ...next, amountNeedsRecheck: o.requestedAmount !== null ? true : o.amountNeedsRecheck };
      }),
    );
  const setReason = (orderIdx: number, itemId: string, text: string) =>
    setOrders((list) =>
      list.map((o, idx) =>
        idx === orderIdx ? { ...o, items: o.items.map((i) => (i.id === itemId ? { ...i, shortReason: text } : i)) } : o,
      ),
    );
  const setAmount = (orderIdx: number, v: string) =>
    setOrders((list) =>
      list.map((o, idx) =>
        idx === orderIdx
          ? { ...o, requestedAmount: v === '' ? null : Math.max(0, Math.floor(Number(v.replace(/[^0-9]/g, '')) || 0)), amountNeedsRecheck: false }
          : o,
      ),
    );
  const applyAll = () => {
    setOrders((list) =>
      list.map((o) => ({
        ...o,
        items: o.items.map((i) => ({ ...i, actualQuantity: i.quantity })),
        requestedAmount: o.isHost ? null : isAutoZero(o) ? null : o.requestedAmount,
        amountNeedsRecheck: !o.isHost && o.requestedAmount !== null && !isAutoZero(o) ? true : false,
      })),
    );
    setBulkAsk(false);
    demo.showToast('주문대로 모두 반영했어요. 다르게 산 품목만 고쳐 주세요.');
  };
  const goto = (target: string) => document.getElementById(target)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  const reasons = [...new Set(allItems.map((i) => i.shortReason?.trim()).filter((x): x is string => Boolean(x)))];

  return (
    <>
      <MobileHeader back={`/r/${base.id}`} title="구매 관리" />
      <div className={L.page}>
        <div className={L.split}>
          <div className={L.splitHead}>
            <header className={s.head}>
              <div className={s.flags}>
                <StatusChip status="PURCHASING" />
                <Link to={`/r/${base.id}`} className={s.backLink}>
                  모집 상세 보기
                </Link>
              </div>
              <h1 className={s.title}>구매 관리</h1>
              <p className={s.sub}>
                {base.cafe}에서 실제로 산 음료를 기록하고 참여자별 요청 금액을 정한 뒤 확정해요.
              </p>
            </header>
          </div>

          <div className={L.splitBody}>
            {/* ① 메뉴별 합산 */}
            <Section
              id="sec-sum"
              title={<StepTitle n={1}>주문할 메뉴</StepTitle>}
              aside={
                <Segmented
                  size="sm"
                  label="합산 보기"
                  value={view}
                  onChange={setView}
                  options={[
                    { value: 'menu', label: '메뉴별' },
                    { value: 'member', label: '참여자별' },
                  ]}
                />
              }
              description={`마감 시점 사전 주문 ${allItems.reduce((n, i) => n + i.quantity, 0)}잔. 카운터에서 이 목록을 보며 주문하세요.`}
            >
              {view === 'menu' ? (
                <ul className={s.menuList}>
                  {menus.map((m) => (
                    <li key={m.key}>
                      <span className={s.menuQty}>{m.quantity}</span>
                      <div>
                        <b>{m.menu}</b>
                        <span>{m.option || '옵션 없음'}</span>
                      </div>
                      <em>{m.members.join(', ')}</em>
                    </li>
                  ))}
                </ul>
              ) : (
                <ul className={s.memberList}>
                  {orders.map((o) => (
                    <li key={o.member.id}>
                      <p>
                        {o.member.nickname} {o.isHost && <Badge tone="mine">나</Badge>}
                        <span>{cupsOf(o)}잔</span>
                      </p>
                      {o.items.map((i) => (
                        <div key={i.id}>
                          {i.menu} <span>{i.option}</span> <b>×{i.quantity}</b>
                        </div>
                      ))}
                    </li>
                  ))}
                </ul>
              )}
            </Section>

            {/* ② 영수증·AI */}
            <Section id="sec-receipt" title={<StepTitle n={2}>영수증으로 확인 (선택)</StepTitle>}>
              <div className={s.receiptCard}>
                <div className={s.receiptIcon}>
                  <Icon name="receipt" size={26} />
                </div>
                <div className={s.receiptBody}>
                  <p className={s.receiptState}>
                    <AnalysisDot state={demo.analysis} />
                    {ANALYSIS_LABEL[demo.analysis]}
                    <span>
                      분석 {receiptAnalysis.callsUsed}/{receiptAnalysis.callLimit}회 사용
                    </span>
                  </p>
                  <p className={s.receiptText}>
                    {demo.analysis === 'NOT_REGISTERED'
                      ? '품목과 수량 부분만 잘라 올리면 사전 주문과 비교해 드려요. 없어도 확정할 수 있어요.'
                      : demo.analysis === 'DONE'
                        ? `일치 ${receiptAnalysis.lines.filter((l) => l.result === 'MATCH').length}건, 불일치 ${receiptAnalysis.lines.filter((l) => l.result === 'MISMATCH').length}건, 확인 불가 ${receiptAnalysis.lines.filter((l) => l.result === 'UNKNOWN').length}건`
                        : demo.analysis === 'FAILED'
                          ? '분석하지 못했어요. 다시 분석하거나 수동으로 확인하세요.'
                          : demo.analysis === 'ANALYZING'
                            ? '분석 중이에요. 기다리지 않고 수동으로 확인해도 돼요.'
                            : '등록한 영수증을 아직 분석하지 않았어요.'}
                  </p>
                </div>
                <Button size="sm" variant="secondary" onClick={() => setReceiptOpen(true)}>
                  {demo.analysis === 'NOT_REGISTERED' ? '영수증 등록' : '결과 보기'}
                </Button>
              </div>
              <div className={s.pathRow}>
                <span>확인 방법</span>
                {path ? (
                  <b className={path === 'AI' ? s.pathAi : s.pathManual}>
                    {path === 'AI' ? 'AI 결과 사용' : '수동 확인'}
                    {path === 'AI' && unexplained > 0 && <Badge tone="recheck">설명 필요 {unexplained}건</Badge>}
                  </b>
                ) : (
                  <b className={s.pathNone}>아직 고르지 않음</b>
                )}
                <Button size="sm" variant="quiet" onClick={() => setPath('MANUAL')} disabled={path === 'MANUAL'}>
                  수동 확인으로 진행
                </Button>
              </div>
            </Section>

            {/* ③ 실제 구매 수량 */}
            <Section
              id="sec-actual"
              title={<StepTitle n={3}>실제로 산 수량</StepTitle>}
              description="요청한 메뉴와 옵션 그대로 산 잔 수만 적어요. 다른 메뉴로 바꿔 산 음료는 반영하지 않아요."
            >
              <div className={s.bulk}>
                <Button block variant="ghost" icon="check" onClick={() => (exceptions > 0 ? setBulkAsk(true) : applyAll())}>
                  주문대로 모두 샀어요
                </Button>
                <div className={s.legend} aria-label="구매 결과 범례">
                  {(['UNCONFIRMED', 'FULL', 'PARTIAL', 'NONE'] as PurchaseResult[]).map((r) => (
                    <span key={r}>
                      <CupGlyph result={r} size={14} /> {RESULT_LABEL[r]} <b>{counts[r]}</b>
                    </span>
                  ))}
                </div>
              </div>

              <div className={s.actualGroups}>
                {orders.map((o, oi) => (
                  <div key={o.member.id} className={s.actualGroup}>
                    <p className={s.groupWho}>
                      {o.member.nickname} {o.isHost && <Badge tone="mine">나</Badge>}
                    </p>
                    {o.items.map((i) => {
                      const res = resultOf(i);
                      const short = i.actualQuantity !== null && i.actualQuantity < i.quantity;
                      return (
                        <div key={i.id} className={`${s.itemRow} ${s[`r_${res}`]}`}>
                          <div className={s.itemTop}>
                            <div className={s.itemName}>
                              <b>{i.menu}</b>
                              <span>{i.option}</span>
                              <span className={s.ordered}>주문 {i.quantity}잔</span>
                            </div>
                            <ResultMark result={res} compact />
                          </div>
                          <div className={s.itemCtrl}>
                            <Stepper
                              size="lg"
                              label={`${i.menu} 실제 구매 수량`}
                              value={i.actualQuantity}
                              unknown={i.actualQuantity === null}
                              min={0}
                              max={i.quantity}
                              onChange={(q) => setQty(oi, i.id, q)}
                            />
                            <span className={s.ofText}>/ {i.quantity}잔</span>
                          </div>
                          {short && (
                            <Field
                              label={i.actualQuantity === 0 ? '사지 못한 이유' : `${i.quantity - (i.actualQuantity ?? 0)}잔을 사지 못한 이유`}
                              value={i.shortReason ?? ''}
                              onChange={(e) => setReason(oi, i.id, e.target.value)}
                              placeholder="예: 품절, 재료 소진"
                              error={!i.shortReason?.trim() ? '참여자에게 보이는 이유를 적어 주세요' : undefined}
                              className={s.reasonField}
                            />
                          )}
                        </div>
                      );
                    })}
                  </div>
                ))}
              </div>
            </Section>

            {/* ④ 참여자별 요청 금액 */}
            <Section
              id="sec-amount"
              title={<StepTitle n={4}>참여자별 요청 금액</StepTitle>}
              description="실제로 산 음료의 할인 전 판매가로 적어요. 송금은 미리 밖에서 직접 주고받아요."
            >
              <ul className={s.amountList}>
                {orders.map((o, oi) => {
                  if (o.isHost)
                    return (
                      <li key={o.member.id} className={s.amountRow}>
                        <div className={s.amountWho}>
                          <b>{o.member.nickname}</b> <Badge tone="mine">나</Badge>
                          <span>담당자 본인은 요청 금액이 없어요</span>
                        </div>
                      </li>
                    );
                  const auto = isAutoZero(o);
                  return (
                    <li key={o.member.id} className={`${s.amountRow} ${o.amountNeedsRecheck && !auto ? s.amountRecheck : ''}`}>
                      <div className={s.amountWho}>
                        <b>{o.member.nickname}</b>
                        <span className={s.amountMarks}>
                          {o.items.map((i) => (
                            <CupGlyph key={i.id} result={resultOf(i)} size={14} />
                          ))}
                          {o.items.reduce((n, i) => n + (i.actualQuantity ?? 0), 0)}/{cupsOf(o)}잔
                        </span>
                      </div>
                      {auto ? (
                        <div className={s.autoZero}>
                          <Icon name="lock" size={14} />
                          <span>0원</span>
                          <Badge tone="auto">자동</Badge>
                        </div>
                      ) : (
                        <div className={s.amountInput}>
                          <input
                            inputMode="numeric"
                            aria-label={`${o.member.nickname} 요청 금액`}
                            placeholder="금액"
                            value={o.requestedAmount === null ? '' : o.requestedAmount.toLocaleString('ko-KR')}
                            onChange={(e) => setAmount(oi, e.target.value)}
                          />
                          <span>원</span>
                        </div>
                      )}
                      {auto && <p className={s.amountNote}>모든 품목을 사지 못해 0원으로 정해졌어요. 수량을 고치면 다시 입력할 수 있어요.</p>}
                      {o.amountNeedsRecheck && !auto && (
                        <div className={s.recheckRow}>
                          <Badge tone="recheck">재확인 필요</Badge>
                          <span>구매 수량이 바뀌었어요.</span>
                          <button type="button" onClick={() => setAmount(oi, String(o.requestedAmount ?? ''))}>
                            이 금액이 맞아요
                          </button>
                        </div>
                      )}
                    </li>
                  );
                })}
              </ul>
            </Section>
          </div>

          {/* ⑤ 확정 패널 */}
          <aside className={L.splitAside}>
            <section id="sec-confirm" className={s.confirm}>
              <h2 className={s.confirmTitle}>
                <StepTitle n={5}>확정</StepTitle>
              </h2>
              <dl className={s.tally}>
                {(['FULL', 'PARTIAL', 'NONE', 'UNCONFIRMED'] as PurchaseResult[]).map((r) => (
                  <div key={r} className={s[`t_${r}`]}>
                    <dt>
                      <CupGlyph result={r} size={14} /> {RESULT_LABEL[r]}
                    </dt>
                    <dd>{counts[r]}</dd>
                  </div>
                ))}
              </dl>
              <div className={s.totalRow}>
                <span>요청 금액 합계</span>
                <b>{won(totalAmount)}</b>
              </div>

              <div className={`${s.blockers} ${blockersOpen ? s.blockersOpen : ''}`}>
                <button type="button" className={s.blockersToggle} onClick={() => setBlockersOpen((v) => !v)} aria-expanded={blockersOpen}>
                  {blockers.length ? (
                    <>
                      <Icon name="alert" size={16} /> 확정 전에 남은 일 {blockers.length}가지
                    </>
                  ) : (
                    <>
                      <Icon name="check" size={16} /> 확정할 준비가 됐어요
                    </>
                  )}
                  {blockers.length > 0 && <Icon name="down" size={16} className={s.chev} />}
                </button>
                {blockers.length > 0 && (
                  <ul className={s.blockerList}>
                    {blockers.map((b) => (
                      <li key={b.id}>
                        <button type="button" onClick={() => goto(b.target)}>
                          {b.text}
                          <Icon name="chevron" size={14} />
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <ActionBar
                note={
                  <button type="button" className={s.barNote} onClick={() => goto('sec-confirm')}>
                    {blockers.length ? `확정 전에 남은 일 ${blockers.length}가지` : '확정할 준비가 됐어요'}
                    <span>합계 {won(totalAmount)}</span>
                  </button>
                }
              >
                <Button size="lg" block disabled={blockers.length > 0} onClick={() => setFinalAsk(true)}>
                  구매 확정
                </Button>
              </ActionBar>

              <div className={s.cancelBox}>
                <p>산 음료가 하나도 없나요?</p>
                <Button size="sm" variant="quiet" disabled={anyBought} onClick={() => demo.showToast('프로토타입에서는 상태가 바뀌지 않아요.')}>
                  모집 취소
                </Button>
                {anyBought && <span>실제 구매가 기록되어 있어 취소할 수 없어요.</span>}
              </div>
            </section>
          </aside>
        </div>
      </div>

      <ReceiptModal
        open={receiptOpen}
        onClose={() => setReceiptOpen(false)}
        reasons={reasons}
        currentPath={path}
        onApply={(p, n) => {
          setPath(p);
          setUnexplained(n);
          setReceiptOpen(false);
          demo.showToast(p === 'AI' ? 'AI 결과로 확인하기로 했어요' : '수동으로 확인하기로 했어요');
        }}
      />

      <Sheet
        open={bulkAsk}
        onClose={() => setBulkAsk(false)}
        title="예외 결과를 덮어쓸까요?"
        footer={
          <div className={s.sheetBtns}>
            <Button variant="secondary" onClick={() => setBulkAsk(false)}>
              그대로 두기
            </Button>
            <Button onClick={applyAll}>모두 정상 구매로</Button>
          </div>
        }
      >
        <p className={s.sheetText}>
          적게 사거나 사지 못한 품목 {exceptions}개가 있어요. 모두 주문 수량대로 산 것으로 바꾸고, 금액을 입력한 참여자는 다시 확인해야 해요.
        </p>
      </Sheet>

      <Sheet
        open={finalAsk}
        onClose={() => setFinalAsk(false)}
        title="구매를 확정할까요?"
        subtitle="확정 후에는 구매 결과와 요청 금액을 바꿀 수 없어요."
        footer={
          <Button
            block
            size="lg"
            disabled={!checked}
            onClick={() => {
              setFinalAsk(false);
              demo.showToast('프로토타입에서는 상태가 바뀌지 않아요. 데모 전환에서 다음 단계를 확인하세요.');
            }}
          >
            구매 확정
          </Button>
        }
      >
        <div className={s.finalSum}>
          <p>
            정상 {counts.FULL}, 일부 {counts.PARTIAL}, 미구매 {counts.NONE}
          </p>
          <p>
            요청 금액 합계 <b>{won(totalAmount)}</b>
          </p>
          <p>확인 방법: {path === 'AI' ? 'AI 결과 사용' : '수동 확인'}</p>
        </div>
        <label className={s.check}>
          <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          <span>AI 결과와 상관없이 실제로 산 음료와 수량을 직접 확인했어요.</span>
        </label>
        <Callout tone="muted" icon="info">
          미리는 실제 구매나 송금을 검증하지 않아요. 참여자에게는 각자의 구매 결과와 요청 금액만 보여요.
        </Callout>
      </Sheet>
    </>
  );
}

function StepTitle({ n, children }: { n: number; children: ReactNode }) {
  return (
    <span className={s.stepTitle}>
      <span className={s.stepNo}>{n}</span>
      {children}
    </span>
  );
}

function AnalysisDot({ state }: { state: string }) {
  return <span className={`${s.aDot} ${s[`a_${state}`]}`} aria-hidden />;
}
