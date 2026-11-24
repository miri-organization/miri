import { useEffect, useRef, useState } from 'react';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { CapacityCups } from '../components/status';
import { Button, Callout, Field, IconButton, Stepper } from '../components/ui';
import { menuPlaceholders } from '../mock/sampleData';
import s from './OrderSheet.module.css';

interface DraftItem {
  key: number;
  menu: string;
  option: string;
  quantity: number;
}

let seq = 0;
const blank = (): DraftItem => ({ key: ++seq, menu: '', option: '', quantity: 1 });

/**
 * 주문 입력 시트: 복수 품목, 메뉴·옵션 자유 입력, 수량 스테퍼, 남은 정원 표시.
 * 저장은 프로토타입에서 실제로 반영되지 않는다.
 */
export function OrderSheet({
  open,
  onClose,
  onSubmit,
  maxQuantity,
  othersQuantity,
  initial,
  cafe,
}: {
  open: boolean;
  onClose: () => void;
  onSubmit: (message: string) => void;
  maxQuantity: number;
  /** 내 주문을 제외한 다른 사람들의 주문 수량 */
  othersQuantity: number;
  initial?: { menu: string; option: string; quantity: number }[];
  cafe: string;
}) {
  const editing = Boolean(initial?.length);
  const [items, setItems] = useState<DraftItem[]>([blank()]);

  const initialRef = useRef(initial);
  initialRef.current = initial;
  useEffect(() => {
    const init = initialRef.current;
    if (open) setItems(init?.length ? init.map((i) => ({ ...i, key: ++seq })) : [blank()]);
  }, [open]);

  const mine = items.reduce((sum, i) => sum + i.quantity, 0);
  const allowed = maxQuantity - othersQuantity; // 내가 담을 수 있는 최대
  const left = allowed - mine;
  const filled = items.filter((i) => i.menu.trim()).length;
  const withdrawing = editing && items.length === 0;

  const update = (key: number, patch: Partial<DraftItem>) =>
    setItems((list) => list.map((i) => (i.key === key ? { ...i, ...patch } : i)));

  const submitLabel = withdrawing ? '참여 철회' : editing ? `주문 수정 저장 (${mine}잔)` : `주문 담기 (${mine}잔)`;

  return (
    <Sheet
      open={open}
      onClose={onClose}
      title={editing ? '내 주문 수정' : '주문 담기'}
      subtitle={`${cafe}에서 사 올 메뉴를 적어 주세요. 마감 전까지 고칠 수 있어요.`}
      footer={
        <div className={s.footer}>
          <div className={s.footCap}>
            <CapacityCups ordered={othersQuantity} max={maxQuantity} adding={mine} />
            <span className={left < 0 ? s.over : s.leftText}>
              {left < 0 ? `${-left}잔 초과` : `담은 뒤 ${left}잔 남음`}
            </span>
          </div>
          <Button
            block
            size="lg"
            variant={withdrawing ? 'danger' : 'primary'}
            disabled={!withdrawing && (filled !== items.length || left < 0)}
            onClick={() => {
              onSubmit(withdrawing ? '참여를 철회했어요 (프로토타입: 저장되지 않음)' : '주문을 담았어요 (프로토타입: 저장되지 않음)');
              onClose();
            }}
          >
            {submitLabel}
          </Button>
        </div>
      }
    >
      <div className={s.capNote}>
        <Icon name="info" size={16} />
        <span>
          전체 정원 {maxQuantity}잔 중 다른 참여자가 {othersQuantity}잔을 담았어요. 내 주문은 최대 <b>{allowed}잔</b>까지 담을 수 있어요.
        </span>
      </div>

      <ol className={s.items}>
        {items.map((item, idx) => (
          <li key={item.key} className={s.item}>
            <div className={s.itemHead}>
              <span className={s.itemNo}>품목 {idx + 1}</span>
              <IconButton icon="trash" label={`품목 ${idx + 1} 삭제`} onClick={() => setItems((l) => l.filter((i) => i.key !== item.key))} />
            </div>
            <div className={s.itemFields}>
              <Field
                label="메뉴"
                placeholder={menuPlaceholders.menu}
                value={item.menu}
                onChange={(e) => update(item.key, { menu: e.target.value })}
                maxLength={40}
              />
              <Field
                label="옵션"
                placeholder={menuPlaceholders.option}
                value={item.option}
                onChange={(e) => update(item.key, { option: e.target.value })}
                maxLength={60}
                hint="없으면 비워 두세요"
              />
            </div>
            <div className={s.qtyRow}>
              <span>수량</span>
              <Stepper
                label={`품목 ${idx + 1} 수량`}
                value={item.quantity}
                min={1}
                max={item.quantity + Math.max(0, left)}
                onChange={(q) => update(item.key, { quantity: q })}
              />
            </div>
          </li>
        ))}
      </ol>

      {withdrawing && (
        <Callout tone="danger" icon="alert" title="모든 품목을 지웠어요">
          이대로 저장하면 이 모집 참여가 철회돼요. 마감 전이면 다시 참여할 수 있어요.
        </Callout>
      )}

      <button type="button" className={s.add} onClick={() => setItems((l) => [...l, blank()])} disabled={left <= 0}>
        <Icon name="plus" size={18} />
        {left <= 0 ? '남은 정원이 없어 품목을 더 담을 수 없어요' : '품목 추가'}
      </button>
    </Sheet>
  );
}
