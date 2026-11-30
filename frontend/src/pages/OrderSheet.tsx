import { useEffect, useMemo, useRef, useState } from 'react';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { CapacityMeter } from '../components/status';
import { Button, Callout, IconButton, Stepper } from '../components/ui';
import { findMenusByCafeName, type CatalogMenu } from '../mock/cafeCatalog';
import { menuPlaceholders } from '../mock/sampleData';
import s from './OrderSheet.module.css';

const OPTION_CHIPS = ['샷 추가', '얼음 적게', '얼음 없게', '시럽 적게'] as const;
const ICE_OPTIONS = ['얼음 적게', '얼음 없게'];

interface DraftItem {
  key: number;
  menu: string;
  selectedOptions: string[];
  extraText: string;
  quantity: number;
}

let seq = 0;
const blank = (): DraftItem => ({
  key: ++seq,
  menu: '',
  selectedOptions: [],
  extraText: '',
  quantity: 1,
});

function parseOptionString(optionStr: string): { selectedOptions: string[]; extraText: string } {
  if (!optionStr.trim() || optionStr.trim() === '기본') {
    return { selectedOptions: [], extraText: '' };
  }
  const parts = optionStr
    .split(',')
    .map((p) => p.trim())
    .filter(Boolean);

  const selectedOptions: string[] = [];
  const rest: string[] = [];

  for (const part of parts) {
    const normalized = part.replace(/\s+/g, '');
    const matched = OPTION_CHIPS.find((chip) => chip.replace(/\s+/g, '') === normalized);
    if (matched) {
      if (!selectedOptions.includes(matched)) selectedOptions.push(matched);
    } else {
      rest.push(part);
    }
  }
  return { selectedOptions, extraText: rest.join(', ') };
}

export function formatOptionString(item: Pick<DraftItem, 'selectedOptions' | 'extraText'>): string {
  const combined = [...item.selectedOptions];
  if (item.extraText.trim()) combined.push(item.extraText.trim());
  return combined.join(', ');
}

function CafeMenuCombobox({
  value,
  menus,
  onChange,
}: {
  value: string;
  menus: CatalogMenu[];
  onChange: (next: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const wrapRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const handleOutside = (e: MouseEvent) => {
      if (wrapRef.current && !wrapRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', handleOutside);
    return () => document.removeEventListener('mousedown', handleOutside);
  }, []);

  const filtered = useMemo(() => {
    const q = value.replace(/\s+/g, '').toLowerCase();
    if (!q) return menus;
    return menus.filter((m) => {
      const nameMatch = m.name.replace(/\s+/g, '').toLowerCase().includes(q);
      const catMatch = m.category.replace(/\s+/g, '').toLowerCase().includes(q);
      const aliasMatch = m.aliases.some((a) => a.replace(/\s+/g, '').toLowerCase().includes(q));
      return nameMatch || catMatch || aliasMatch;
    });
  }, [menus, value]);

  const exactMatch = menus.some((m) => m.name.trim() === value.trim());

  return (
    <div className={s.menuWrap} ref={wrapRef}>
      <input
        type="text"
        className={s.menuInput}
        placeholder={menuPlaceholders.menu}
        value={value}
        maxLength={40}
        autoComplete="off"
        onFocus={() => setOpen(true)}
        onChange={(e) => {
          onChange(e.target.value);
          setOpen(true);
        }}
      />
      {value && (
        <button
          type="button"
          className={s.menuClear}
          aria-label="메뉴 입력 지우기"
          onClick={() => {
            onChange('');
            setOpen(true);
          }}
        >
          <Icon name="close" size={14} />
        </button>
      )}

      {open && (
        <ul className={s.menuDropdown} role="listbox" aria-label="카페 메뉴 목록">
          {filtered.map((item) => (
            <li key={item.menuId}>
              <button
                type="button"
                className={`${s.menuDropItem} ${item.name === value.trim() ? s.menuDropItemActive : ''}`}
                onClick={() => {
                  onChange(item.name);
                  setOpen(false);
                }}
              >
                <span>{item.name}</span>
                <span className={s.menuDropCat}>{item.category}</span>
              </button>
            </li>
          ))}

          {value.trim() && !exactMatch && (
            <li>
              <button type="button" className={s.menuDropCustom} onClick={() => setOpen(false)}>
                <Icon name="plus" size={14} />
                <span>&lsquo;{value.trim()}&rsquo; 직접 입력으로 사용</span>
              </button>
            </li>
          )}
        </ul>
      )}
    </div>
  );
}

/**
 * 주문 입력 시트: 카페별 메뉴 콤보박스 + 멀티 셀렉트 옵션 칩 4종 + 수량 스테퍼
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
  onSubmit: (items: { menu: string; option: string; quantity: number }[]) => void;
  maxQuantity: number;
  othersQuantity: number;
  initial?: { menu: string; option: string; quantity: number }[];
  cafe: string;
}) {
  const editing = Boolean(initial?.length);
  const [items, setItems] = useState<DraftItem[]>([blank()]);

  const cafeMenus = useMemo(() => findMenusByCafeName(cafe), [cafe]);

  const initialRef = useRef(initial);
  initialRef.current = initial;
  useEffect(() => {
    const init = initialRef.current;
    if (open) {
      setItems(
        init?.length
          ? init.map((i) => ({
              key: ++seq,
              menu: i.menu,
              quantity: i.quantity,
              ...parseOptionString(i.option),
            }))
          : [blank()],
      );
    }
  }, [open]);

  const mine = items.reduce((sum, i) => sum + i.quantity, 0);
  const allowed = maxQuantity - othersQuantity;
  const left = allowed - mine;
  const filled = items.filter((i) => i.menu.trim()).length;
  const withdrawing = editing && items.length === 0;

  const update = (key: number, patch: Partial<DraftItem>) =>
    setItems((list) => list.map((i) => (i.key === key ? { ...i, ...patch } : i)));

  const toggleOptionChip = (key: number, chip: string) => {
    setItems((list) =>
      list.map((i) => {
        if (i.key !== key) return i;
        const already = i.selectedOptions.includes(chip);
        if (already) {
          return { ...i, selectedOptions: i.selectedOptions.filter((o) => o !== chip) };
        }
        // '얼음 적게'와 '얼음 없게'는 상호 배타 처리
        const base = ICE_OPTIONS.includes(chip)
          ? i.selectedOptions.filter((o) => !ICE_OPTIONS.includes(o))
          : i.selectedOptions;
        return { ...i, selectedOptions: [...base, chip] };
      }),
    );
  };

  const submitLabel = withdrawing ? '참여 철회' : editing ? `주문 수정 저장 (${mine}잔)` : `주문 담기 (${mine}잔)`;

  return (
    <Sheet
      open={open}
      onClose={onClose}
      title={editing ? '내 주문 수정' : '주문 담기'}
      subtitle={`${cafe}에서 사 올 메뉴를 선택해 주세요. 마감 전까지 고칠 수 있어요.`}
      footer={
        <div className={s.footer}>
          <CapacityMeter
            ordered={othersQuantity}
            max={maxQuantity}
            adding={mine}
            lead={
              <span className={left < 0 ? s.over : s.leftText}>
                {left < 0 ? `정원보다 ${-left}잔 많아요` : `담으면 ${left}잔 남아요`}
              </span>
            }
          />
          <Button
            block
            size="lg"
            variant={withdrawing ? 'danger' : 'primary'}
            disabled={!withdrawing && (filled !== items.length || left < 0)}
            onClick={() => {
              const payload = items
                .filter((i) => i.menu.trim())
                .map((i) => ({
                  menu: i.menu.trim(),
                  option: formatOptionString(i),
                  quantity: i.quantity,
                }));
              onSubmit(payload);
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
              <IconButton
                icon="trash"
                label={`품목 ${idx + 1} 삭제`}
                onClick={() => setItems((l) => l.filter((i) => i.key !== item.key))}
              />
            </div>

            <div className={s.itemFields}>
              <div>
                <label className={s.fieldLabel}>메뉴</label>
                <CafeMenuCombobox
                  value={item.menu}
                  menus={cafeMenus}
                  onChange={(nextMenu) => update(item.key, { menu: nextMenu })}
                />
              </div>

              <div>
                <label className={s.fieldLabel}>옵션</label>
                <div className={s.chipList} role="group" aria-label="음료 옵션 선택">
                  {OPTION_CHIPS.map((chip) => {
                    const active = item.selectedOptions.includes(chip);
                    return (
                      <button
                        key={chip}
                        type="button"
                        aria-pressed={active}
                        className={`${s.chip} ${active ? s.chipSelected : ''}`}
                        onClick={() => toggleOptionChip(item.key, chip)}
                      >
                        {active && <Icon name="check" size={14} />}
                        {chip}
                      </button>
                    );
                  })}
                </div>
                <p className={s.chipHint}>
                  {item.selectedOptions.length > 0
                    ? `선택됨: ${item.selectedOptions.join(', ')}`
                    : '원하는 옵션을 여러 개 고를 수 있어요 (없으면 비워 두세요)'}
                </p>
              </div>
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