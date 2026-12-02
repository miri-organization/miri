import { useMemo, useState, type ReactNode } from 'react';
import { useParams } from 'react-router';
import { ActionBar, MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { Badge, CapacityMeter, ResultMark, StatusChip, StepProgress, TimePair } from '../components/status';
import { Button, Callout, Field, InfoRow, Section, Segmented } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import {
  cupsOf,
  hm,
  minutesUntil,
  remainLabel,
  resultOf,
  SOON_MINUTES,
  summarizeByMenu,
  whenLabel,
  won,
} from '../domain/format';
import { STATUS_LABEL, USAGE_LABEL } from '../domain/labels';
import type { Order, Recruitment, RecruitmentStatus, Role } from '../domain/types';
import { NotFoundPage } from './NotFoundPage';
import { OrderSheet } from './OrderSheet';
import L from './layout.module.css';
import s from './RecruitmentDetailPage.module.css';

type SheetKind = null | 'order' | 'cancel' | 'close' | 'start' | 'pickup' | 'withdraw';

const PROTO_TOAST = '프로토타입에서는 상태가 바뀌지 않아요. 데모 전환에서 다음 단계를 확인하세요.';

export function RecruitmentDetailPage() {
  const { id } = useParams();
  const demo = useDemo();
  const [sheet, setSheet] = useState<SheetKind>(null);

  const base = demo.recruitments.find((r) => r.id === id);
  const orders = useMemo<Order[]>(() => {
    if (!id) return [];
    if (demo.ordersByRecruitment[id]) return demo.ordersByRecruitment[id];
    const isSampleId = /^r-1\d{2}$/.test(id);
    return isSampleId ? (demo.ordersByRecruitment['r-101'] ?? []) : [];
  }, [id, demo.ordersByRecruitment]);
  if (!base) return <NotFoundPage />;

  const status: RecruitmentStatus = demo.status ?? base.status;
  const r: Recruitment = { ...base, status };
  const role: Role = demo.role;
  const myMemberId = role === 'HOST' ? r.host.id : (r.viewerMemberId ?? 'u-me');
  const myOrder =
    role === 'HOST'
      ? orders.find((o) => o.isHost)
      : role === 'PARTICIPANT'
        ? orders.find((o) => o.member.id === myMemberId)
        : undefined;
  const myCups = myOrder ? cupsOf(myOrder) : 0;
  const left = r.maxQuantity - r.orderedQuantity;
  const full = left <= 0;
  const soon = status === 'OPEN' && minutesUntil(r.deadlineAt) <= SOON_MINUTES;
  const cancelledFrom: RecruitmentStatus = r.id === 'r-103' ? 'CLOSED' : 'OPEN';
  const resultFirst =
    (role === 'PARTICIPANT' || role === 'HOST') && (status === 'PURCHASE_CONFIRMED' || status === 'COMPLETED' || status === 'CANCELLED');

  const statusLabel = status === 'COMPLETED' && r.completionType === 'NO_DRINKS' ? '진행 종료' : STATUS_LABEL[status];

  return (
    <>
      <MobileHeader back="/" title={statusLabel} />
      <div className={`${L.page} ${L.detail}`}>
        <div className={`${L.split} ${resultFirst ? L.asideLast : ''}`}>
          {/* ── 머리: 제목과 진행 단계 ── */}
          <div className={L.splitHead}>
            <header className={s.head}>
              <div className={s.flags}>
                <StatusChip status={status} label={statusLabel} />
                {soon ? <Badge tone="soon">마감 임박</Badge> : status === 'OPEN' && full ? <Badge tone="full">정원 도달</Badge> : null}
                {role === 'HOST' && <Badge tone="mine">내가 담당</Badge>}
                {role === 'PARTICIPANT' && <Badge tone="mine">참여 중 {myCups}잔</Badge>}
              </div>
              <h1 className={s.title}>{r.title}</h1>
              <p className={s.byline}>
                담당 <b>{r.host.nickname}</b>
                <span className={s.sep} aria-hidden />
                {whenLabel(r.createdAt)} 작성
              </p>
            </header>
            <div className={s.runCard}>
              <StepProgress status={status} cancelledFrom={cancelledFrom} caption={runCaption(r, role)} />
            </div>
          </div>

          {/* ── 요약 패널 (PC 오른쪽 고정) ── */}
          <aside className={L.splitAside}>
            <SummaryPanel r={r} left={left} />
            <DetailActions r={r} role={role} full={full} hasOrder={Boolean(myOrder)} onOpen={setSheet} />
          </aside>

          {/* ── 본문: 역할별 섹션 ── */}
          <div className={L.splitBody}>
            <RoleSections r={r} role={role} orders={orders} myOrder={myOrder} />
          </div>
        </div>
      </div>

      <OrderSheet
        open={sheet === 'order'}
        onClose={() => setSheet(null)}
        onSubmit={(submittedItems) => {
          demo.saveMyOrder(r.id, submittedItems, myMemberId);
          if (submittedItems.length === 0) {
            if (role === 'PARTICIPANT') demo.set({ role: 'MEMBER' });
            demo.showToast('참여를 철회했어요');
          } else {
            if (role === 'MEMBER') demo.set({ role: 'PARTICIPANT' });
            demo.showToast('주문을 저장했어요');
          }
        }}
        maxQuantity={r.maxQuantity}
        othersQuantity={r.orderedQuantity - (role === 'PARTICIPANT' || role === 'HOST' ? myCups : 0)}
        initial={myOrder?.items}
        cafe={r.cafe}
      />
      <ConfirmSheets
        kind={sheet}
        onClose={() => setSheet(null)}
        r={r}
        onDone={() => {
          if (sheet === 'withdraw') {
            demo.saveMyOrder(r.id, [], myMemberId);
            demo.showToast('주문을 철회했어요');
          } else {
            demo.showToast(PROTO_TOAST);
          }
        }}
      />
    </>
  );
}

function runCaption(r: Recruitment, role: Role): string {
  switch (r.status) {
    case 'OPEN':
      return `${hm(r.deadlineAt)}에 주문을 마감해요. ${remainLabel(r.deadlineAt)}`;
    case 'CLOSED':
      return role === 'HOST' ? '사전 주문이 확정됐어요. 카페에 도착하면 구매를 시작하세요.' : '주문이 마감됐어요. 담당자가 곧 구매를 시작해요.';
    case 'PURCHASING':
      return role === 'HOST' ? '구매 결과와 요청 금액을 정리한 뒤 확정하세요.' : '담당자가 카페에서 구매하고 있어요.';
    case 'PURCHASE_CONFIRMED':
      return `구매 결과가 확정됐어요. ${hm(r.returnAt)}쯤 픽업 장소로 와 주세요.`;
    case 'COMPLETED':
      return r.completionType === 'NO_DRINKS' ? '전달할 음료 없이 진행을 마쳤어요.' : '모든 음료를 전달하고 모집을 마쳤어요.';
    case 'CANCELLED':
      return '담당자가 모집을 취소했어요.';
  }
}

// ── 요약 패널 ──────────────────────────────────────
function SummaryPanel({ r, left }: { r: Recruitment; left: number }) {
  const open = r.status === 'OPEN';
  return (
    <div className={s.summary}>
      <div className={s.sumCap}>
        <CapacityMeter ordered={r.orderedQuantity} max={r.maxQuantity} size="lg" lead={open ? undefined : '주문 수량 확정'} />
        {open && left <= 0 && <p className={s.sumCapText}>수량을 줄이는 수정은 할 수 있어요.</p>}
      </div>
      <div className={s.sumTimes}>
        <TimePair deadline={hm(r.deadlineAt)} back={hm(r.returnAt)} size="lg" muted={!open} />
        {open && (
          <p className={s.sumLeft}>
            <Icon name="clock" size={15} /> 마감까지 {remainLabel(r.deadlineAt)}
          </p>
        )}
      </div>
      <div className={s.sumInfo}>
        <InfoRow icon="cup" label="카페">
          {r.cafe}
        </InfoRow>
        <InfoRow icon="pin" label="픽업 장소">
          {r.pickupPlace}
        </InfoRow>
      </div>
    </div>
  );
}

// ── 핵심 행동 ─────────────────────────────────────
function DetailActions({
  r,
  role,
  full,
  hasOrder,
  onOpen,
}: {
  r: Recruitment;
  role: Role;
  full: boolean;
  hasOrder: boolean;
  onOpen: (k: SheetKind) => void;
}) {
  const st = r.status;
  if (role === 'GUEST') {
    return st === 'OPEN' ? (
      <ActionBar note="주문은 로그인한 회원만 할 수 있어요.">
        <Button to="/login" size="lg" block>
          로그인하고 주문하기
        </Button>
      </ActionBar>
    ) : (
      <ActionBar>
        <Button size="lg" block disabled>
          마감된 모집이에요
        </Button>
      </ActionBar>
    );
  }
  if (role === 'MEMBER') {
    if (st !== 'OPEN')
      return (
        <ActionBar>
          <Button size="lg" block disabled>
            마감된 모집이에요
          </Button>
        </ActionBar>
      );
    return (
      <ActionBar note={full ? '정원이 다 차서 새로 참여할 수 없어요.' : undefined}>
        <Button size="lg" block icon="plus" disabled={full} onClick={() => onOpen('order')}>
          주문 담기
        </Button>
      </ActionBar>
    );
  }
  if (role === 'PARTICIPANT') {
    if (st === 'OPEN')
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" onClick={() => onOpen('withdraw')}>
            철회
          </Button>
          <Button size="lg" icon="edit" onClick={() => onOpen('order')}>
            내 주문 수정
          </Button>
        </ActionBar>
      );
    if (st === 'CLOSED' || st === 'PURCHASING')
      return (
        <ActionBar note="마감 후에는 주문을 바꿀 수 없어요.">
          <Button size="lg" block disabled>
            구매 결과를 기다리는 중
          </Button>
        </ActionBar>
      );
    return null;
  }
  // HOST
  switch (st) {
    case 'OPEN':
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" onClick={() => onOpen('cancel')}>
            취소
          </Button>
          <Button size="lg" onClick={() => onOpen('close')}>
            지금 마감하기
          </Button>
        </ActionBar>
      );
    case 'CLOSED':
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" onClick={() => onOpen('cancel')}>
            취소
          </Button>
          <Button size="lg" onClick={() => onOpen('start')}>
            구매 시작
          </Button>
        </ActionBar>
      );
    case 'PURCHASING':
      return (
        <ActionBar>
          <Button size="lg" block icon="receipt" to={`/r/${r.id}/purchase`}>
            구매 관리 열기
          </Button>
        </ActionBar>
      );
    case 'PURCHASE_CONFIRMED':
      return (
        <ActionBar note={hasOrder ? '음료를 모두 전달했다면 픽업을 완료하세요.' : undefined}>
          <Button size="lg" block icon="check" onClick={() => onOpen('pickup')}>
            픽업 완료
          </Button>
        </ActionBar>
      );
    default:
      return null;
  }
}

// ── 역할별 섹션 ───────────────────────────────────
function RoleSections({ r, role, orders, myOrder }: { r: Recruitment; role: Role; orders: Order[]; myOrder?: Order }) {
  const st = r.status;

  if (role === 'GUEST' || role === 'MEMBER') {
    return (
      <>
        {st !== 'OPEN' && (
          <Callout tone="muted" icon="lock" title="주문을 더 받지 않는 모집이에요">
            참여자에게만 공지와 구매 결과가 보여요.
          </Callout>
        )}
        <Section title="이렇게 진행돼요">
          <ol className={s.howto}>
            <li>
              <b>마감 전에 주문 담기</b>
              <span>메뉴와 옵션을 직접 적고 수량을 정해요. 마감 전까지 수정하거나 철회할 수 있어요.</span>
            </li>
            <li>
              <b>담당자가 대신 구매</b>
              <span>마감되면 담당자가 카페에서 모인 주문을 한 번에 사요.</span>
            </li>
            <li>
              <b>결과 확인 후 픽업</b>
              <span>실제로 산 수량과 요청 금액을 확인하고 픽업 장소에서 받아요. 결제는 담당자와 직접 해요.</span>
            </li>
          </ol>
        </Section>
        {role === 'GUEST' && st === 'OPEN' && (
          <Callout tone="info" icon="user" title="로그인하면 바로 주문할 수 있어요" action={<Button size="sm" variant="secondary" to="/signup">처음이면 가입하기</Button>}>
            이메일과 닉네임만 있으면 돼요.
          </Callout>
        )}
      </>
    );
  }

  if (role === 'PARTICIPANT') {
    return (
      <>
        {st === 'CANCELLED' && <CancelBlock r={r} />}
        {st === 'COMPLETED' && <CompletedBlock r={r} audience="participant" />}
        {(st === 'PURCHASE_CONFIRMED' || st === 'COMPLETED') && myOrder && <MyResult r={r} order={myOrder} />}
        {(st === 'PURCHASE_CONFIRMED' || st === 'COMPLETED') && <PickupInfo r={r} />}
        <NoticeBlock r={r} editable={false} />
        {myOrder && <MyOrder order={myOrder} locked={st !== 'OPEN'} />}
        {(st === 'CLOSED' || st === 'PURCHASING') && (
          <Callout tone="muted" icon="clock" title="구매 결과는 확정 후에 보여요">
            담당자가 구매를 확정하면 실제로 산 수량, 사지 못한 이유, 요청 금액이 여기에 표시돼요.
          </Callout>
        )}
      </>
    );
  }

  // HOST
  return (
    <>
      {st === 'CANCELLED' && <CancelBlock r={r} />}
      {st === 'COMPLETED' && <CompletedBlock r={r} audience="host" orders={orders} />}
      {st === 'PURCHASING' && (
        <Callout tone="warn" icon="receipt" title="구매를 진행하고 있어요">
          구매 관리에서 실제로 산 수량을 기록하고 참여자별 요청 금액을 입력하세요. 영수증 분석은 선택이에요.
        </Callout>
      )}
      {st === 'PURCHASE_CONFIRMED' && <HostConfirmed orders={orders} />}
      <NoticeBlock r={r} editable={st !== 'COMPLETED' && st !== 'CANCELLED'} />
      <OrderBoard orders={orders} />
      {st === 'OPEN' && (
        <Section title="모집 관리" tone="host">
          <div className={s.manage}>
            <Button variant="ghost" icon="edit" to={`/new?edit=${r.id}`}>
              모집 정보 수정
            </Button>
            <p>다른 참여자가 있으면 카페와 픽업 장소는 바꿀 수 없고, 마감 시간은 늘리기만 할 수 있어요.</p>
          </div>
        </Section>
      )}
    </>
  );
}

function NoticeBlock({ r, editable }: { r: Recruitment; editable: boolean }) {
  const [draft, setDraft] = useState(r.notice?.body ?? '');
  const demo = useDemo();
  return (
    <Section
      title="담당자 공지"
      tone={editable ? 'host' : 'private'}
      aside={r.notice ? <span className={s.stamp}>{whenLabel(r.notice.updatedAt)} 수정</span> : undefined}
    >
      {editable ? (
        <div className={s.noticeEdit}>
          <Field
            label="참여자에게 보이는 공지"
            multiline
            rows={3}
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            placeholder="복귀 시간 변경이나 픽업 위치를 알려 주세요"
            hint="참여자만 볼 수 있어요. 한 번에 하나의 공지만 유지돼요."
          />
          <Button size="sm" variant="secondary" onClick={() => demo.showToast('공지를 저장했어요 (프로토타입: 저장되지 않음)')}>
            공지 저장
          </Button>
        </div>
      ) : r.notice ? (
        <p className={s.notice}>
          <Icon name="megaphone" size={18} />
          {r.notice.body}
        </p>
      ) : (
        <p className={s.muted}>아직 등록된 공지가 없어요.</p>
      )}
    </Section>
  );
}

function MyOrder({ order, locked }: { order: Order; locked: boolean }) {
  return (
    <Section
      title="내 사전 주문"
      tone="private"
      aside={locked ? <Badge tone="neutral"><Icon name="lock" size={12} /> 마감으로 고정</Badge> : <Badge tone="mine">{cupsOf(order)}잔</Badge>}
    >
      <ul className={s.lines}>
        {order.items.map((i) => (
          <li key={i.id} className={s.line}>
            <div>
              <b>{i.menu}</b>
              <span>{i.option || '옵션 없음'}</span>
            </div>
            <span className={s.qty}>{i.quantity}잔</span>
          </li>
        ))}
      </ul>
    </Section>
  );
}

function MyResult({ r, order }: { r: Recruitment; order: Order }) {
  const amount = order.requestedAmount ?? 0;
  const anyBought = order.items.some((i) => (i.actualQuantity ?? 0) > 0);
  return (
    <Section title="내 구매 결과" tone="private" aside={r.confirmedAt ? <span className={s.stamp}>{whenLabel(r.confirmedAt)} 확정</span> : undefined}>
      <ul className={s.results}>
        {order.items.map((i) => {
          const res = resultOf(i);
          return (
            <li key={i.id} className={s.resultRow}>
              <div className={s.resultMain}>
                <div>
                  <b>{i.menu}</b>
                  <span>{i.option}</span>
                </div>
                <ResultMark result={res} />
              </div>
              <div className={s.compareQty}>
                <span>주문 {i.quantity}잔</span>
                <Icon name="chevron" size={14} />
                <span className={s.actualQty}>실제 {i.actualQuantity ?? '–'}잔</span>
              </div>
              {i.shortReason && (
                <p className={s.reason}>
                  <span>사지 못한 이유</span>
                  {i.shortReason}
                </p>
              )}
            </li>
          );
        })}
      </ul>
      <div className={s.amount}>
        <div>
          <span className={s.amountLabel}>요청 금액</span>
          <strong className={s.amountValue}>{won(amount)}</strong>
        </div>
        <p>
          {anyBought
            ? '실제로 산 음료의 할인 전 가격이에요. 송금은 미리 밖에서 담당자와 직접 해 주세요.'
            : '산 음료가 없어 요청 금액이 0원으로 확정됐어요.'}
        </p>
      </div>
      <p className={s.usage}>
        <Icon name="receipt" size={16} />
        {USAGE_LABEL[r.analysisUsage ?? 'NO_RECEIPT']}
      </p>
    </Section>
  );
}

function PickupInfo({ r }: { r: Recruitment }) {
  const noDrinks = r.completionType === 'NO_DRINKS';
  return (
    <Section title="픽업 정보" tone="private">
      <InfoRow icon="pin" label="장소">
        {r.pickupPlace}
      </InfoRow>
      <InfoRow icon="clock" label="복귀 예정">
        {hm(r.returnAt)}
      </InfoRow>
      <InfoRow icon="user" label="담당자">
        {r.host.nickname}
      </InfoRow>
      {!noDrinks && <p className={s.pickupHint}>픽업할 때 닉네임과 주문 내역으로 서로 확인해요.</p>}
    </Section>
  );
}

function CancelBlock({ r }: { r: Recruitment }) {
  return (
    <div className={s.terminal} data-tone="cancel">
      <div className={s.terminalHead}>
        <StatusChip status="CANCELLED" />
        {r.cancelledAt && <span className={s.stamp}>{whenLabel(r.cancelledAt)}</span>}
      </div>
      <h2>모집이 취소됐어요</h2>
      <blockquote className={s.quote}>
        <span>담당자가 남긴 취소 사유</span>
        {r.cancelReason}
      </blockquote>
      <p className={s.muted}>요청 금액은 발생하지 않아요. 같은 카페 모집이 다시 올라오면 게시판에서 참여할 수 있어요.</p>
    </div>
  );
}

function CompletedBlock({ r, audience, orders }: { r: Recruitment; audience: 'host' | 'participant'; orders?: Order[] }) {
  const noDrinks = r.completionType === 'NO_DRINKS';
  const others = orders?.filter((o) => !o.isHost) ?? [];
  return (
    <div className={s.terminal} data-tone={noDrinks ? 'nodrinks' : 'done'}>
      <div className={s.terminalHead}>
        <StatusChip status="COMPLETED" label={noDrinks ? '진행 종료' : '픽업 완료'} />
        {r.completedAt && <span className={s.stamp}>{whenLabel(r.completedAt)}</span>}
      </div>
      {noDrinks ? (
        <>
          <h2>전달할 음료 없이 종료했어요</h2>
          <p>
            {audience === 'host'
              ? `구매한 음료가 담당자 본인 것뿐이라 참여자 ${others.length}명에게 전달할 음료가 없었어요. 참여자의 구매 결과는 미구매, 요청 금액은 0원으로 확정됐어요.`
              : '담당자가 참여자 주문을 구매하지 못해 전달할 음료가 없어요. 요청 금액은 0원이에요.'}
          </p>
          {audience === 'host' && (
            <ul className={s.nodrinkList}>
              {others.map((o) => (
                <li key={o.member.id}>
                  <span>{o.member.nickname}</span>
                  <ResultMark result="NONE" compact />
                  <span className={s.zero}>
                    0원 <Badge tone="auto">자동</Badge>
                  </span>
                </li>
              ))}
            </ul>
          )}
        </>
      ) : (
        <>
          <h2>픽업이 끝났어요</h2>
          <p>모든 음료를 전달하고 모집을 마쳤어요. 이 모집의 구매 결과와 요청 금액은 더 이상 바뀌지 않아요.</p>
        </>
      )}
    </div>
  );
}

function HostConfirmed({ orders }: { orders: Order[] }) {
  const others = orders.filter((o) => !o.isHost);
  const total = others.reduce((sum, o) => sum + (o.requestedAmount ?? 0), 0);
  return (
    <Section title="확정된 구매 결과" tone="host" aside={<span className={s.stamp}>요청 합계 {won(total)}</span>}>
      <ul className={s.confirmList}>
        {orders.map((o) => (
          <li key={o.member.id}>
            <span className={s.who}>
              {o.member.nickname}
              {o.isHost && <Badge tone="mine">나</Badge>}
            </span>
            <span className={s.marks}>
              {o.items.map((i) => (
                <ResultMark key={i.id} result={resultOf(i)} compact />
              ))}
            </span>
            <span className={s.amt}>{o.isHost ? '—' : won(o.requestedAmount ?? 0)}</span>
          </li>
        ))}
      </ul>
    </Section>
  );
}

function OrderBoard({ orders }: { orders: Order[] }) {
  const [view, setView] = useState<'menu' | 'member'>('menu');
  const menus = summarizeByMenu(orders);
  const totalCups = orders.reduce((sum, o) => sum + cupsOf(o), 0);
  return (
    <Section
      title="모인 주문"
      tone="host"
      aside={
        <Segmented
          size="sm"
          label="주문 보기 방식"
          value={view}
          onChange={setView}
          options={[
            { value: 'menu', label: '메뉴별' },
            { value: 'member', label: '참여자별' },
          ]}
        />
      }
      description={`참여자 ${orders.length}명, 모두 ${totalCups}잔. 표기가 다른 메뉴는 따로 합산돼요.`}
    >
      {view === 'menu' ? (
        <ul className={s.lines}>
          {menus.map((m) => (
            <li key={m.key} className={s.line}>
              <div>
                <b>{m.menu}</b>
                <span>
                  {m.option || '옵션 없음'} <em>{m.members.join(', ')}</em>
                </span>
              </div>
              <span className={s.qtyBig}>{m.quantity}</span>
            </li>
          ))}
        </ul>
      ) : (
        <ul className={s.members}>
          {orders.map((o) => (
            <li key={o.member.id}>
              <p className={s.who}>
                {o.member.nickname}
                {o.isHost && <Badge tone="mine">나</Badge>}
                <span className={s.whoCups}>{cupsOf(o)}잔</span>
              </p>
              <ul>
                {o.items.map((i) => (
                  <li key={i.id}>
                    {i.menu} <span>{i.option}</span> <b>×{i.quantity}</b>
                  </li>
                ))}
              </ul>
            </li>
          ))}
        </ul>
      )}
    </Section>
  );
}

// ── 확인 시트들 ───────────────────────────────────────
function ConfirmSheets({ kind, onClose, r, onDone }: { kind: SheetKind; onClose: () => void; r: Recruitment; onDone: () => void }) {
  const [reason, setReason] = useState('');
  const done = () => {
    onDone();
    onClose();
  };
  const content: Partial<Record<Exclude<SheetKind, null>, { title: string; body: ReactNode; cta: ReactNode }>> = {
    close: {
      title: '지금 마감할까요?',
      body: (
        <p className={s.sheetText}>
          마감하면 모든 참여자의 주문이 그대로 확정되고 다시 열 수 없어요. 현재 {r.orderedQuantity}잔이 모였어요.
        </p>
      ),
      cta: (
        <Button block size="lg" onClick={done}>
          마감하기
        </Button>
      ),
    },
    start: {
      title: '구매를 시작할까요?',
      body: <p className={s.sheetText}>카페에 도착했다면 구매를 시작하세요. 시작 후에는 구매 관리 화면에서 실제로 산 수량을 기록해요.</p>,
      cta: (
        <Button block size="lg" onClick={done}>
          구매 시작
        </Button>
      ),
    },
    withdraw: {
      title: '주문을 철회할까요?',
      body: <p className={s.sheetText}>내 주문 품목이 모두 지워지고 참여가 철회돼요. 마감 전이고 정원이 남아 있으면 다시 참여할 수 있어요.</p>,
      cta: (
        <Button block size="lg" variant="danger" onClick={done}>
          주문 철회
        </Button>
      ),
    },
    pickup: {
      title: '픽업을 완료할까요?',
      body: <p className={s.sheetText}>모든 참여자에게 음료를 전달했다면 완료하세요. 완료 후에는 공지와 구매 결과를 바꿀 수 없어요.</p>,
      cta: (
        <Button block size="lg" onClick={done}>
          픽업 완료
        </Button>
      ),
    },
    cancel: {
      title: '모집을 취소할까요?',
      body: (
        <div className={s.sheetStack}>
          <p className={s.sheetText}>취소한 모집은 다시 열 수 없어요. 참여자에게 취소 사유가 보여요.</p>
          <Field
            label="취소 사유"
            multiline
            rows={3}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="예: 카페가 임시 휴무예요"
            hint="필수 입력이에요. 참여자에게 그대로 보여요."
          />
        </div>
      ),
      cta: (
        <Button block size="lg" variant="danger" disabled={!reason.trim()} onClick={done}>
          모집 취소
        </Button>
      ),
    },
  };
  const c = kind && kind !== 'order' ? content[kind] : undefined;
  return (
    <Sheet open={Boolean(c)} onClose={onClose} title={c?.title ?? ''} footer={c?.cta}>
      {c?.body}
    </Sheet>
  );
}