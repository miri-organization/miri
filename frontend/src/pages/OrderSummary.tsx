import type { ReactNode } from 'react';
import { errorMessage } from '../api/client';
import type { HostOrders, MyOrder, OrderContents } from '../api/orders';
import { resultMark } from '../api/purchase';
import type { QueryState } from '../api/useApiQuery';
import { ResultMark } from '../components/status';
import { Button, Callout, Section } from '../components/ui';
import { won } from '../domain/format';
import { orderKey } from '../domain/orderDraft';
import s from './RecruitmentDetailPage.module.css';

function OrderReadError({ error, reload }: { error: unknown; reload: () => void }) {
  return <Callout tone="warn" icon="alert" title="주문을 불러오지 못했어요"
    action={<Button size="sm" variant="secondary" onClick={reload}>주문 다시 조회</Button>}>
    {errorMessage(error)}
  </Callout>;
}

function OrderLines({ order }: { order: OrderContents }) {
  return <>
    <ul className={s.lines}>
      {order.items.map((item) => <li className={s.line} key={item.orderItemId}>
        <div>
          <b>{item.menuName}</b>
          {item.options.length > 0 && <span>{item.options.map((option) => option.optionName).join(', ')}</span>}
          <span>{won(item.unitPrice)} × {item.quantity}</span>
        </div>
        <strong>{won(item.lineAmount)}</strong>
      </li>)}
    </ul>
    <p className={s.orderTotal}>예상 금액 <strong>{won(order.expectedAmount)}</strong> · {order.totalQuantity}잔</p>
  </>;
}

/** 구매 확정 이후 본인의 구매 결과와 요청 금액(구매 정책 8.3). 다른 참여자 정보는 없다 */
function MyPurchaseResult({ order }: { order: MyOrder & { purchase: NonNullable<MyOrder['purchase']> } }) {
  const { purchase } = order;
  const results = new Map(purchase.items.map((item) => [item.orderItemId, item]));
  return <div className={s.purchaseResult}>
    <h3>구매 결과</h3>
    <ul className={s.lines}>
      {order.items.map((item) => {
        const result = results.get(item.orderItemId);
        return <li className={s.line} key={item.orderItemId}>
          <div>
            <b>{item.menuName}</b>
            {item.options.length > 0 && <span>{item.options.map((option) => option.optionName).join(', ')}</span>}
            <span>주문 {item.quantity}잔 · 실제 {result?.actualQuantity ?? '–'}잔</span>
            {result?.shortageReason && <span>사지 못한 이유: {result.shortageReason}</span>}
          </div>
          {result && <ResultMark result={resultMark(result.result)} compact />}
        </li>;
      })}
    </ul>
    <p className={s.orderTotal}>
      {purchase.requestedAmount === null
        ? <>담당자 본인은 요청 금액이 없어요 · 실제 {purchase.totalActualQuantity}잔</>
        : <>요청 금액 <strong>{won(purchase.requestedAmount)}</strong> · 실제 {purchase.totalActualQuantity}잔</>}
    </p>
  </div>;
}

export function MyOrderSection({ query, actions }: { query: QueryState<MyOrder | null>; actions?: ReactNode }) {
  const { data, error, loading, reload } = query;
  return <Section title={data?.purchase ? '내 주문과 구매 결과' : '내 사전 주문'} tone="private">
    {!error && data?.purchase && <MyPurchaseResult order={{ ...data, purchase: data.purchase }} />}
    {error ? <OrderReadError error={error} reload={reload} /> : data ? <OrderLines order={data} />
      : loading ? <p className={s.muted} role="status">내 주문을 불러오고 있어요.</p> : <p className={s.muted}>담은 주문이 없어요.</p>}
    {actions}
  </Section>;
}

export function HostOrderSection({ query, maxQuantity }: { query: QueryState<HostOrders>; maxQuantity: number }) {
  const { data, error, loading, reload } = query;
  return <Section title="모인 주문" tone="host" description={data && !error && !loading ? `모두 ${data.totalQuantity}잔 / 최대 ${maxQuantity}잔 · 예상 금액 ${won(data.expectedAmount)}` : undefined}>
    {loading ? <p className={s.muted} role="status">주문을 모으고 있어요.</p>
      : error ? <OrderReadError error={error} reload={reload} />
      : !data || data.participants.length === 0 ? <p className={s.muted}>모인 주문이 없어요.</p>
      : <div className={s.orderGroups}>
        <div>
          <h3>메뉴·옵션별 합계</h3>
          <ul className={s.lines}>
            {data.menuTotals.map((total) => <li className={s.line} key={orderKey(total.menuId, total.options.map((option) => option.optionId))}>
              <div><b>{total.menuName}</b>{total.options.length > 0 && <span>{total.options.map((option) => option.optionName).join(', ')}</span>}</div>
              <strong>{total.totalQuantity}잔 · {won(total.expectedAmount)}</strong>
            </li>)}
          </ul>
        </div>
        <div>
          <h3>참여자별 주문</h3>
          {data.participants.map((person) => <details className={s.orderPerson} key={person.nickname}>
            <summary>{person.nickname}{person.host ? ' (담당자)' : ''} · {person.totalQuantity}잔 · {won(person.expectedAmount)}</summary>
            <OrderLines order={person} />
          </details>)}
        </div>
      </div>}
  </Section>;
}
