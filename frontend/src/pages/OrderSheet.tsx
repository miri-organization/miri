import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { fetchCafeMenus, fetchMenu, type CafeMenuSummary, type MenuOptionGroup } from '../api/cafes';
import { ApiError, errorMessage, isAbortError } from '../api/client';
import type { MyOrder, OrderItem, OrderLineRequest } from '../api/orders';
import { useApiQuery } from '../api/useApiQuery';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { CapacityMeter } from '../components/status';
import { Button, Callout, IconButton, Stepper } from '../components/ui';
import { won } from '../domain/format';
import { evaluateOrder, orderItemKey, orderKey, type OrderDraftLine } from '../domain/orderDraft';
import { INSUFFICIENT_POINTS_MESSAGE, isInsufficientPoints } from '../api/contribution';
import { OrderPointNotice, type OrderPointGuide } from '../feedback/ContributionPoints';
import s from './OrderSheet.module.css';

type MenuChoice = CafeMenuSummary & { category: string };
const newLine = (key: number): OrderDraftLine => ({ key, menuId: null, menuName: '', optionIds: [], quantity: 1, menu: null, applyDefaults: false });
const orderVersion = (order: MyOrder | null) => order?.items.map(({ orderItemId, quantity }) => `${orderItemId}:${quantity}`).join(',') ?? '';

export function OrderSheet({
  open, cafe, order, orderedQuantity, maxQuantity, blocked, pointGuide, onClose, onWithdraw, onSubmit,
}: {
  open: boolean;
  cafe: { cafeId: number; name: string; active: boolean };
  order: MyOrder | null;
  orderedQuantity: number;
  maxQuantity: number;
  blocked: boolean;
  /** 결제 필수 모집의 새 참여에서만 넘긴다(기여 포인트 1P 예약 안내). 기존 주문 수정에는 보이지 않는다 */
  pointGuide?: OrderPointGuide | null;
  onClose: () => void;
  onWithdraw: () => void;
  onSubmit: (items: OrderLineRequest[]) => Promise<void>;
}) {
  const [original] = useState(order);
  const nextKey = useRef((original?.items.length ?? 0) + 1);
  const [items, setItems] = useState<OrderDraftLine[]>(() => original?.items.map((item, key) => ({
    ...newLine(key), menuId: item.menuId, menuName: item.menuName, quantity: item.quantity,
    optionIds: item.options.map((option) => option.optionId),
  })) ?? [newLine(0)]);
  const catalog = useApiQuery((signal) => fetchCafeMenus(cafe.cafeId, signal), [cafe.cafeId], { enabled: open && cafe.active });
  const menus = catalog.error ? [] : catalog.data?.categories.flatMap((category) => category.menus.map((menu) => ({ ...menu, category: category.name }))) ?? [];
  const [busy, setBusy] = useState(false);
  const [catalogVersion, setCatalogVersion] = useState(0);
  const inFlight = useRef(false);
  const [error, setError] = useState<unknown>(null);
  const orderChanged = orderVersion(original) !== orderVersion(order);
  const evaluation = evaluateOrder(items, original?.items ?? [], cafe.active);
  const others = Math.max(0, orderedQuantity - (original?.totalQuantity ?? 0));
  const allowed = maxQuantity - others;
  const left = allowed - evaluation.quantity;
  const withdrawing = original !== null && items.length === 0;
  const points = original === null ? pointGuide ?? null : null;
  const pointsShort = points?.kind === 'ready' && points.short;
  const update = (key: number, change: (line: OrderDraftLine) => OrderDraftLine) => {
    setItems((current) => current.map((line) => line.key === key ? change(line) : line));
  };

  const submit = async () => {
    if (blocked || orderChanged || inFlight.current || (pointsShort && !withdrawing)) return;
    if (withdrawing) {
      onWithdraw();
      return;
    }
    if (!evaluation.valid || evaluation.items.length === 0 || left < 0) return;
    inFlight.current = true;
    setBusy(true);
    setError(null);
    try {
      await onSubmit(evaluation.items);
    } catch (e) {
      setError(e);
      if (e instanceof ApiError && ['CAFE_NOT_ORDERABLE', 'INVALID_MENU', 'INVALID_MENU_OPTION', 'INVALID_OPTION_SELECTION'].includes(e.code)) {
        setItems((lines) => lines.map((line) => ({ ...line, menu: null })));
        setCatalogVersion((version) => version + 1);
        catalog.reload();
      }
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  };

  return (
    <Sheet open={open} onClose={() => { if (!inFlight.current) onClose(); }} title={original ? '내 주문 수정' : '주문 담기'}
      subtitle={`${cafe.name} 메뉴를 골라 주세요.`}
      footer={
        <div className={s.footer}>
          <CapacityMeter ordered={others} max={maxQuantity} adding={evaluation.quantity}
            lead={<span className={left < 0 ? s.over : s.leftText}>{left < 0 ? `정원보다 ${-left}잔 많아요` : `담으면 ${left}잔 남아요`}</span>} />
          <div className={s.footCap}><span>예상 금액</span><strong>{evaluation.valid ? won(evaluation.amount) : '—'}</strong></div>
          {orderChanged && <Callout tone="warn" icon="alert">다른 곳에서 내 주문을 바꿨어요. 시트를 닫고 최신 주문을 다시 열어 주세요.</Callout>}
          {Boolean(error) && !(pointsShort && isInsufficientPoints(error)) && (
            <Callout tone="danger" icon="alert" title="주문을 저장하지 못했어요">
              {isInsufficientPoints(error) ? INSUFFICIENT_POINTS_MESSAGE : errorMessage(error)}
            </Callout>
          )}
          <Button block size="lg" variant={withdrawing ? 'danger' : 'primary'} aria-busy={busy}
            disabled={blocked || busy || orderChanged || (!withdrawing && (pointsShort || !evaluation.valid || items.length === 0 || left < 0))}
            onClick={() => void submit()}>
            {busy ? '저장하는 중…' : withdrawing ? '주문 철회' : original ? `주문 수정 저장 (${evaluation.quantity}잔)` : `주문 담기 (${evaluation.quantity}잔)`}
          </Button>
        </div>
      }>
      <p className={s.capNote}><Icon name="info" size={16} /><span>전체 정원 {maxQuantity}잔 중 다른 참여자가 {others}잔을 담았어요. 내 주문은 최대 <b>{allowed}잔</b>까지 담을 수 있어요.</span></p>
      {points && <div className={s.pointNotice}><OrderPointNotice guide={points} /></div>}
      {!cafe.active && <Callout tone="warn" title="카페의 판매가 중단됐어요">기존 조합의 수량을 유지하거나 줄일 수 있어요.</Callout>}
      {catalog.loading && <p role="status">메뉴를 불러오고 있어요.</p>}
      {Boolean(catalog.error) && <Callout tone="warn" title="메뉴 목록을 불러오지 못했어요" action={<Button size="sm" onClick={catalog.reload}>목록 다시 조회</Button>}>{errorMessage(catalog.error)}</Callout>}
      {catalog.data && !catalog.error && menus.length === 0 && <p>판매 중인 메뉴가 없어요.</p>}
      <fieldset className={s.editor} disabled={busy || blocked || orderChanged} aria-label="주문 품목">
        <ol className={s.items}>
          {items.map((item, index) => {
            const price = evaluation.lines.get(item.key)!;
            const saved = original?.items.find((line) => orderItemKey(line) === orderKey(item.menuId ?? 0, item.optionIds));
            return (
              <li key={item.key} className={s.item} data-order-line>
                <div className={s.itemHead}>
                  <span className={s.itemNo}>품목 {index + 1}</span>
                  <IconButton icon="trash" label={`품목 ${index + 1} 삭제`} onClick={() => setItems((list) => list.filter((line) => line.key !== item.key))} />
                </div>
                <MenuCombobox item={item} menus={menus} disabled={!cafe.active || (menus.length === 0 && item.menuId !== null)}
                  onType={(menuName) => update(item.key, (line) => ({ ...newLine(line.key), quantity: line.quantity, menuName }))}
                  onChoose={(menu) => update(item.key, (line) => line.menuId === menu.menuId ? line
                    : { ...newLine(line.key), quantity: line.quantity, menuId: menu.menuId, menuName: menu.name, applyDefaults: true })} />
                {item.menuId !== null && <LineOptions key={item.menuId} item={item} menuId={item.menuId} cafeId={cafe.cafeId} cafeActive={cafe.active}
                  saved={saved} original={original?.items.find((line) => line.menuId === item.menuId)} catalogVersion={catalogVersion}
                  update={(change) => update(item.key, change)} />}
                {price.issue && item.menuName && <p className={s.problem}>{price.issue}</p>}
                <div className={s.qtyRow}>
                  <span>{price.unitPrice === null ? '수량' : `${won(price.unitPrice)} × ${item.quantity} · ${won(price.unitPrice * item.quantity)}`}</span>
                  <Stepper label={`품목 ${index + 1} 수량`} value={item.quantity}
                    max={item.quantity + Math.min(Math.max(0, left), price.increaseLimit)}
                    onChange={(quantity) => update(item.key, (line) => ({ ...line, quantity }))} />
                </div>
              </li>
            );
          })}
        </ol>
        {evaluation.hasDuplicates && <p className={s.note}>같은 메뉴와 옵션 조합은 한 품목으로 합쳐 저장해요.</p>}
        {withdrawing && <p className={s.note}>품목을 모두 지웠어요. 주문을 없애려면 철회해 주세요.</p>}
        <button type="button" className={s.add} onClick={() => {
          const line = newLine(nextKey.current++);
          setItems((list) => [...list, line]);
        }}
          disabled={left <= 0 || menus.length === 0}>
          <Icon name="plus" size={18} /> 품목 추가
        </button>
      </fieldset>
    </Sheet>
  );
}

function MenuCombobox({ item, menus, disabled, onType, onChoose }: {
  item: OrderDraftLine; menus: MenuChoice[]; disabled: boolean; onType: (value: string) => void; onChoose: (menu: MenuChoice) => void;
}) {
  const id = useId();
  const [open, setOpen] = useState(false);
  const [highlighted, setHighlighted] = useState(-1);
  const listRef = useRef<HTMLUListElement>(null);
  // 목록은 스크롤되는 시트 본문 안에 있어 본문 아래쪽을 넘는 부분이 잘려 하단 고정 영역에 가려진다.
  // 열려 있는 동안 목록(메뉴 로딩·검색으로 길이가 바뀜)이나 본문 크기가 바뀌면 넘친 만큼 본문을 스크롤해 목록 전체를 보인다.
  useEffect(() => {
    const list = listRef.current;
    if (!open || !list) return;
    let found = list.parentElement;
    while (found && !/(auto|scroll)/.test(getComputedStyle(found).overflowY)) found = found.parentElement;
    if (!found) return;
    const scroller = found;
    const reveal = () => {
      const hidden = list.getBoundingClientRect().bottom + 8 - scroller.getBoundingClientRect().bottom;
      if (hidden > 0) scroller.scrollTop += hidden;
    };
    reveal();
    const observer = new ResizeObserver(reveal);
    observer.observe(list);
    observer.observe(scroller);
    return () => observer.disconnect();
  }, [open]);
  const q = item.menuId === null ? item.menuName.replace(/\s+/g, '').toLowerCase() : '';
  const filtered = menus.filter((menu) => `${menu.name} ${menu.category}`.replace(/\s+/g, '').toLowerCase().includes(q));
  const active = highlighted >= 0 && highlighted < filtered.length ? `${id}-${highlighted}` : undefined;
  const select = (menu: MenuChoice) => {
    onChoose(menu);
    setOpen(false);
    setHighlighted(-1);
  };

  const onKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape' && open) {
      e.stopPropagation();
      setOpen(false);
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      setOpen(true);
      const next = e.key === 'ArrowDown' ? Math.min(highlighted + 1, filtered.length - 1) : Math.max(0, highlighted - 1);
      setHighlighted(next);
      document.getElementById(`${id}-${next}`)?.scrollIntoView({ block: 'nearest' });
    } else if (e.key === 'Enter' && open && active) {
      e.preventDefault();
      select(filtered[highlighted]);
    }
  };

  return (
    <div>
      <label className={s.fieldLabel} htmlFor={id}>메뉴</label>
      <div className={s.menuWrap} onBlur={(e) => { if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false); }}>
        <input id={id} type="text" role="combobox" aria-autocomplete="list" aria-expanded={open} aria-controls={`${id}-list`}
          aria-activedescendant={open ? active : undefined} autoComplete="off" className={s.menuInput} placeholder="메뉴 이름 검색"
          disabled={disabled} value={item.menuName} onFocus={() => setOpen(true)} onKeyDown={onKeyDown}
          onChange={(e) => { onType(e.target.value); setHighlighted(-1); setOpen(true); }} />
        {/* 스크롤바·여백을 누를 때 포커스가 시트(tabIndex=-1)로 옮겨 가 목록이 닫히지 않게 입력 칸에 포커스를 유지한다. */}
        {open && <ul ref={listRef} id={`${id}-list`} className={s.menuDropdown} role="listbox" aria-label="카페 메뉴 목록"
          onMouseDown={(e) => e.preventDefault()}>
          {filtered.length === 0 && <li className={s.note} role="presentation">검색 결과가 없어요.</li>}
          {filtered.map((menu, index) => (
            <li key={menu.menuId} role="presentation">
              <button id={`${id}-${index}`} type="button" role="option" tabIndex={-1} data-menu-id={menu.menuId}
                aria-selected={item.menuId === menu.menuId} className={`${s.menuDropItem} ${index === highlighted ? s.menuDropItemActive : ''}`}
                onMouseDown={(e) => e.preventDefault()} onClick={() => select(menu)}>
                <span>{menu.name}</span><span className={s.menuDropCat}>{menu.category} · {won(menu.basePrice)}</span>
              </button>
            </li>
          ))}
        </ul>}
      </div>
    </div>
  );
}

function LineOptions({ item, menuId, cafeId, cafeActive, saved, original, catalogVersion, update }: {
  item: OrderDraftLine; menuId: number; cafeId: number; cafeActive: boolean; saved?: OrderItem; original?: OrderItem;
  catalogVersion: number;
  update: (change: (line: OrderDraftLine) => OrderDraftLine) => void;
}) {
  const [error, setError] = useState<unknown>(null);
  const [version, setVersion] = useState(0);
  const updateRef = useRef(update);
  updateRef.current = update;
  useEffect(() => {
    const controller = new AbortController();
    if (!cafeActive) {
      updateRef.current((line) => line.menu ? { ...line, menu: null } : line);
      return;
    }
    setError(null);
    fetchMenu(menuId, controller.signal).then((menu) => {
      if (controller.signal.aborted || menu.cafeId !== cafeId || menu.menuId !== menuId) return;
      updateRef.current((line) => {
        if (line.menuId !== menuId) return line;
        const defaults = menu.optionGroups.flatMap((g) => g.options.filter((o) => o.isDefault).slice(0, g.maxSelect).map((o) => o.optionId));
        return { ...line, menu, optionIds: line.applyDefaults ? defaults : line.optionIds, applyDefaults: false };
      });
    }, (cause) => {
      if (controller.signal.aborted || isAbortError(cause)) return;
      setError(cause);
      updateRef.current((line) => line.menuId === menuId ? { ...line, menu: null } : line);
    });
    return () => controller.abort();
  }, [cafeActive, cafeId, menuId, version, catalogVersion]);

  if (!item.menu) {
    if (!cafeActive || error instanceof ApiError && error.code === 'MENU_NOT_FOUND') {
      return <p className={s.note}>판매 중단된 메뉴예요.{saved && ` 기존 옵션 ${saved.options.map((o) => o.optionName).join(', ') || '없음'} · 유지 또는 수량 감소 가능`}</p>;
    }
    if (error) return <p className={s.note}>옵션을 확인하지 못했어요. <Button size="sm" variant="secondary" onClick={() => setVersion((v) => v + 1)}>옵션 다시 조회</Button></p>;
    return <p className={s.note} role="status">옵션을 불러오고 있어요.</p>;
  }

  const liveOptions = new Set(item.menu.optionGroups.flatMap((g) => g.options.map((o) => o.optionId)));
  const retired = item.optionIds.filter((id) => !liveOptions.has(id));
  const toggle = (group: MenuOptionGroup, id: number) => update((line) => {
    if (line.optionIds.includes(id)) return { ...line, optionIds: line.optionIds.filter((option) => option !== id) };
    const groupIds = new Set(group.options.map((option) => option.optionId));
    const ids = group.maxSelect === 1 ? line.optionIds.filter((option) => !groupIds.has(option)) : line.optionIds;
    return { ...line, optionIds: [...ids, id] };
  });

  return (
    <div className={s.options}>
      {item.menu.optionGroups.length === 0 && retired.length === 0 && <p className={s.note}>옵션이 없는 메뉴예요.</p>}
      {item.menu.optionGroups.map((group) => {
        const selected = group.options.filter((option) => item.optionIds.includes(option.optionId)).length;
        return <fieldset className={s.optionGroup} key={group.groupId}>
          <legend className={s.fieldLabel}>{group.name} <small>{group.minSelect > 0 ? `필수 ${group.minSelect}개 이상 · ` : '선택 · '}최대 {group.maxSelect}개</small></legend>
          <div className={s.chipList}>
            {group.options.map((option) => {
              const chosen = item.optionIds.includes(option.optionId);
              return <button key={option.optionId} type="button" aria-pressed={chosen} data-option-id={option.optionId}
                className={`${s.chip} ${chosen ? s.chipSelected : ''}`}
                disabled={!chosen && group.maxSelect > 1 && selected >= group.maxSelect} onClick={() => toggle(group, option.optionId)}>
                {option.name}{option.extraPrice > 0 && ` +${won(option.extraPrice)}`}
              </button>;
            })}
          </div>
        </fieldset>;
      })}
      {retired.map((id) => (
        <div className={s.note} key={id}>
          {saved?.options.find((option) => option.optionId === id)?.optionName ?? original?.options.find((option) => option.optionId === id)?.optionName ?? '저장한 옵션'} 판매 중단
          <Button size="sm" variant="ghost" onClick={() => update((line) => ({ ...line, optionIds: line.optionIds.filter((option) => option !== id) }))}>옵션 제거</Button>
        </div>
      ))}
      {saved && <p className={s.note}>기존 주문의 한 잔 가격 {won(saved.unitPrice)}이 유지돼요.</p>}
    </div>
  );
}
