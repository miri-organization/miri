/**
 * 영수증·AI 모달 (담당자 전용)
 * 크롭(정적) → 전송 전 확인 → 분석 상태 5종 → 비교 결과 검토 → 확인 방법 선택
 * 분석 결과는 sampleData의 고정 예시이며 실제 AI 호출은 없다.
 */
import { useEffect, useState, type ReactNode } from 'react';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { Badge, CompareMark } from '../components/status';
import { Button, Callout, Field } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { menuKey } from '../domain/format';
import { ANALYSIS_LABEL } from '../domain/labels';
import type { AnalysisState, ComparisonResult, ConfirmPath, ExtractedLine } from '../domain/types';
import { groupExplanationExample, ordersByRecruitment, receiptAnalysis, receiptPaper } from '../mock/sampleData';
import s from './ReceiptModal.module.css';

type Step = 'crop' | 'preview' | 'status';
const STATES: AnalysisState[] = ['NOT_REGISTERED', 'READY', 'ANALYZING', 'DONE', 'FAILED'];

interface Review {
  reuse?: string;
  note?: string;
  group?: boolean;
}

const menuOptions = (() => {
  const keys = new Map<string, string>();
  for (const o of ordersByRecruitment['r-101']) for (const i of o.items) keys.set(menuKey(i.menu, i.option), `${i.menu} (${i.option})`);
  return [...keys.entries()];
})();
const orderedByKey = (() => {
  const m = new Map<string, number>();
  for (const o of ordersByRecruitment['r-101']) for (const i of o.items) m.set(menuKey(i.menu, i.option), (m.get(menuKey(i.menu, i.option)) ?? 0) + i.quantity);
  return m;
})();

export function ReceiptModal({
  open,
  onClose,
  reasons,
  currentPath,
  onApply,
}: {
  open: boolean;
  onClose: () => void;
  reasons: string[];
  currentPath: ConfirmPath | null;
  onApply: (path: ConfirmPath, unexplained: number) => void;
}) {
  const demo = useDemo();
  const [step, setStep] = useState<Step>('status');
  const [lines, setLines] = useState<ExtractedLine[]>(receiptAnalysis.lines);
  const [reviews, setReviews] = useState<Record<string, Review>>({});
  const [groupNote, setGroupNote] = useState(groupExplanationExample);
  const [groupIds, setGroupIds] = useState<string[]>([]);
  const [editing, setEditing] = useState<string | null>(null);
  const [path, setPath] = useState<ConfirmPath>(currentPath ?? 'AI');
  const [showMatches, setShowMatches] = useState(false);

  useEffect(() => {
    if (open) {
      setStep(demo.analysis === 'NOT_REGISTERED' ? 'crop' : 'status');
      setPath(currentPath ?? (demo.analysis === 'DONE' ? 'AI' : 'MANUAL'));
    }
    // 열 때만 초기화한다
  }, [open]);

  const needs = lines.filter((l) => l.result !== 'MATCH');
  const isExplained = (l: ExtractedLine) => {
    const r = reviews[l.id];
    if (groupIds.includes(l.id) && groupNote.trim()) return true;
    return Boolean(r?.reuse || r?.note?.trim());
  };
  const unexplained = needs.filter((l) => !isExplained(l)).length;
  const done = demo.analysis === 'DONE';
  const aiAllowed = done;

  const recompare = (l: ExtractedLine): ComparisonResult => {
    if (!l.matchedKey) return l.quantity === null ? 'UNKNOWN' : 'MISMATCH';
    if (l.quantity === null) return 'UNKNOWN';
    const onReceipt = lines.filter((x) => x.matchedKey === l.matchedKey && x.id !== l.id).reduce((n, x) => n + (x.quantity ?? 0), 0) + l.quantity;
    return onReceipt === (orderedByKey.get(l.matchedKey) ?? 0) ? 'MATCH' : 'MISMATCH';
  };

  const footer =
    step === 'crop' ? (
      <div className={s.btns}>
        <Button variant="secondary" onClick={() => demo.showToast('프로토타입: 사진 선택은 동작하지 않아요')}>
          다른 사진
        </Button>
        <Button onClick={() => setStep('preview')} icon="crop">
          이 영역으로 자르기
        </Button>
      </div>
    ) : step === 'preview' ? (
      <div className={s.btns}>
        <Button variant="secondary" onClick={() => setStep('crop')}>
          다시 자르기
        </Button>
        <Button
          onClick={() => {
            demo.set({ analysis: 'ANALYZING' });
            setStep('status');
          }}
        >
          등록하고 분석 요청
        </Button>
      </div>
    ) : (
      <div className={s.choose}>
        <div className={s.choices} role="radiogroup" aria-label="구매 확인 방법">
          <label className={`${s.choice} ${path === 'AI' ? s.choiceOn : ''} ${!aiAllowed ? s.choiceOff : ''}`}>
            <input type="radio" name="path" checked={path === 'AI'} disabled={!aiAllowed} onChange={() => setPath('AI')} />
            <span>
              <b>AI 결과 사용</b>
              <small>{aiAllowed ? (unexplained ? `설명이 필요한 항목 ${unexplained}건이 남았어요` : '모든 항목을 확인했어요') : '분석 완료 후 고를 수 있어요'}</small>
            </span>
          </label>
          <label className={`${s.choice} ${path === 'MANUAL' ? s.choiceOn : ''}`}>
            <input type="radio" name="path" checked={path === 'MANUAL'} onChange={() => setPath('MANUAL')} />
            <span>
              <b>수동 확인</b>
              <small>AI 결과 없이 직접 확인해요</small>
            </span>
          </label>
        </div>
        <Button block size="lg" onClick={() => onApply(path, path === 'AI' ? unexplained : 0)}>
          {path === 'AI' ? 'AI 결과로 확인하기' : '수동으로 확인하기'}
        </Button>
      </div>
    );

  return (
    <Sheet
      open={open}
      onClose={onClose}
      variant="modal"
      wide
      title={step === 'crop' ? '품목 영역 자르기' : step === 'preview' ? '보내기 전에 확인' : '영수증 분석'}
      subtitle={step === 'status' ? '영수증과 분석 결과는 담당자에게만 보여요.' : '자른 영역만 전송되고 원본 사진은 저장하지 않아요.'}
      footer={footer}
    >
      {step !== 'status' && (
        <ol className={s.steps} aria-label="등록 단계">
          <li className={step === 'crop' ? s.stepOn : s.stepDone}>자르기</li>
          <li className={step === 'preview' ? s.stepOn : ''}>확인</li>
          <li>분석</li>
        </ol>
      )}

      {step === 'crop' && (
        <div className={s.cropWrap}>
          <Callout tone="warn" icon="alert">
            품목명과 수량만 남게 잘라 주세요. 카드번호, 승인번호, 전화번호가 들어가지 않게 해 주세요.
          </Callout>
          <div className={s.cropStage}>
            <ReceiptPaper />
            <div className={s.cropFrame} aria-label="자르기 영역">
              <span className={s.h1} />
              <span className={s.h2} />
              <span className={s.h3} />
              <span className={s.h4} />
            </div>
          </div>
          <p className={s.cropHint}>
            <Icon name="hand" size={16} /> 모서리를 끌어 영역을 조정해요 (프로토타입에서는 고정)
          </p>
        </div>
      )}

      {step === 'preview' && (
        <div className={s.previewWrap}>
          <div className={s.preview}>
            <ReceiptItems />
          </div>
          <Callout tone="info" icon="info" title="이 이미지만 전송돼요">
            개인정보가 보이면 다시 잘라 주세요. 자르기만으로 모든 개인정보가 지워진다고 보장하지는 않아요.
          </Callout>
        </div>
      )}

      {step === 'status' && (
        <div className={s.statusWrap}>
          <ol className={s.stateTrack} aria-label="분석 상태">
            {STATES.map((st) => (
              <li key={st} className={`${demo.analysis === st ? s.stateOn : ''} ${s[`st_${st}`]}`} aria-current={demo.analysis === st ? 'true' : undefined}>
                {ANALYSIS_LABEL[st]}
              </li>
            ))}
          </ol>

          {demo.analysis === 'NOT_REGISTERED' && (
            <StatePanel icon="receipt" title="아직 영수증을 등록하지 않았어요" text="영수증 없이도 수동 확인으로 구매를 확정할 수 있어요.">
              <Button variant="secondary" icon="camera" onClick={() => setStep('crop')}>
                영수증 사진 선택
              </Button>
            </StatePanel>
          )}
          {demo.analysis === 'READY' && (
            <StatePanel icon="receipt" title="영수증을 등록했어요" text={`분석은 ${receiptAnalysis.callLimit - receiptAnalysis.callsUsed}회 더 요청할 수 있어요.`}>
              <div className={s.inline}>
                <Button icon="sparkle" onClick={() => demo.set({ analysis: 'ANALYZING' })}>
                  분석 요청
                </Button>
                <Button variant="ghost" onClick={() => setStep('crop')}>
                  영수증 교체
                </Button>
              </div>
            </StatePanel>
          )}
          {demo.analysis === 'ANALYZING' && (
            <StatePanel icon="sparkle" title="영수증을 읽고 있어요" text="보통 10초 안에 끝나요. 기다리지 않고 수동 확인으로 바로 진행해도 돼요.">
              <div className={s.progress} role="progressbar" aria-label="분석 진행 중">
                <span />
              </div>
            </StatePanel>
          )}
          {demo.analysis === 'FAILED' && (
            <StatePanel icon="alert" tone="danger" title="영수증 글자를 읽지 못했어요" text="사진이 흐리거나 기울어졌을 수 있어요. 다시 분석하거나 수동으로 확인하세요.">
              <div className={s.inline}>
                <Button variant="secondary" onClick={() => demo.set({ analysis: 'ANALYZING' })}>
                  다시 분석 (1회 남음)
                </Button>
                <Button variant="ghost" onClick={() => setStep('crop')}>
                  영수증 교체
                </Button>
              </div>
            </StatePanel>
          )}

          {done && (
            <div className={s.review}>
              <div className={s.counts}>
                {(['MATCH', 'MISMATCH', 'UNKNOWN'] as ComparisonResult[]).map((r) => (
                  <div key={r} className={s[`cnt_${r}`]}>
                    <CompareMark result={r} />
                    <b>{lines.filter((l) => l.result === r).length}</b>
                  </div>
                ))}
              </div>
              <p className={s.reviewNote}>
                AI 결과는 참고용이에요. 실제 구매 수량은 자동으로 바뀌지 않아요. 고친 내용은 AI를 다시 부르지 않고 바로 다시 비교해요.
              </p>

              {/* 확인 불가 공통 설명 */}
              {lines.some((l) => l.result === 'UNKNOWN') && (
                <div className={s.group}>
                  <p className={s.groupTitle}>
                    <CompareMark result="UNKNOWN" /> 같은 원인이면 한 번에 설명해요
                  </p>
                  <Field label="공통 설명" value={groupNote} onChange={(e) => setGroupNote(e.target.value)} placeholder="예: 영수증 인쇄가 흐려요" />
                  <div className={s.groupPick}>
                    <span>적용할 항목</span>
                    {lines
                      .filter((l) => l.result === 'UNKNOWN')
                      .map((l) => (
                        <label key={l.id} className={s.pick}>
                          <input
                            type="checkbox"
                            checked={groupIds.includes(l.id)}
                            onChange={(e) => setGroupIds((ids) => (e.target.checked ? [...ids, l.id] : ids.filter((x) => x !== l.id)))}
                          />
                          {l.rawName}
                        </label>
                      ))}
                  </div>
                </div>
              )}

              <ul className={s.lines}>
                {needs.map((l) => (
                  <ReviewLine
                    key={l.id}
                    line={l}
                    explained={isExplained(l)}
                    groupApplied={groupIds.includes(l.id) && Boolean(groupNote.trim())}
                    review={reviews[l.id] ?? {}}
                    reasons={reasons}
                    editing={editing === l.id}
                    onEdit={() => setEditing(editing === l.id ? null : l.id)}
                    onReview={(r) => setReviews((all) => ({ ...all, [l.id]: { ...all[l.id], ...r } }))}
                    onSave={(patch) => {
                      setLines((all) =>
                        all.map((x) => {
                          if (x.id !== l.id) return x;
                          const next = { ...x, ...patch, edited: true };
                          return { ...next, result: recompare(next), detail: '담당자가 고친 결과로 다시 비교했어요' };
                        }),
                      );
                      setEditing(null);
                    }}
                  />
                ))}
              </ul>

              <button type="button" className={s.matchToggle} onClick={() => setShowMatches((v) => !v)} aria-expanded={showMatches}>
                일치한 항목 {lines.filter((l) => l.result === 'MATCH').length}건 {showMatches ? '접기' : '보기'}
                <Icon name="down" size={16} />
              </button>
              {showMatches && (
                <ul className={s.matchList}>
                  {lines
                    .filter((l) => l.result === 'MATCH')
                    .map((l) => (
                      <li key={l.id}>
                        <CompareMark result="MATCH" />
                        <span>{l.rawName}</span>
                        <b>{l.quantity}</b>
                        {l.edited && <Badge tone="edited">수정됨</Badge>}
                      </li>
                    ))}
                </ul>
              )}
            </div>
          )}
        </div>
      )}
    </Sheet>
  );
}

function StatePanel({
  icon,
  title,
  text,
  children,
  tone,
}: {
  icon: 'receipt' | 'sparkle' | 'alert';
  title: string;
  text: string;
  children?: ReactNode;
  tone?: 'danger';
}) {
  return (
    <div className={`${s.statePanel} ${tone === 'danger' ? s.stateDanger : ''}`}>
      <Icon name={icon} size={28} />
      <h3>{title}</h3>
      <p>{text}</p>
      {children}
    </div>
  );
}

function ReviewLine({
  line,
  explained,
  groupApplied,
  review,
  reasons,
  editing,
  onEdit,
  onReview,
  onSave,
}: {
  line: ExtractedLine;
  explained: boolean;
  groupApplied: boolean;
  review: Review;
  reasons: string[];
  editing: boolean;
  onEdit: () => void;
  onReview: (r: Review) => void;
  onSave: (patch: Pick<ExtractedLine, 'rawName' | 'quantity' | 'matchedKey'>) => void;
}) {
  const [name, setName] = useState(line.rawName);
  const [qty, setQty] = useState(line.quantity === null ? '' : String(line.quantity));
  const [key, setKey] = useState(line.matchedKey ?? '');
  const matched = menuOptions.find(([k]) => k === line.matchedKey)?.[1];

  return (
    <li className={`${s.line} ${explained ? s.lineOk : s.lineNeed}`}>
      <div className={s.lineHead}>
        <CompareMark result={line.result} />
        {line.edited && <Badge tone="edited">수정됨</Badge>}
        <span className={s.lineState}>
          {explained ? (
            <>
              <Icon name="check" size={14} /> 설명됨
            </>
          ) : (
            '설명 필요'
          )}
        </span>
      </div>
      <div className={s.lineBody}>
        <div className={s.raw}>
          <span>영수증</span>
          <b>{line.rawName}</b>
          <em>{line.quantity ?? '?'}잔</em>
        </div>
        <Icon name="chevron" size={16} className={s.arrow} />
        <div className={s.raw}>
          <span>사전 주문</span>
          <b>{matched ?? '매칭 없음'}</b>
          {line.matchedKey && <em>{orderedByKey.get(line.matchedKey)}잔</em>}
        </div>
      </div>
      {line.detail && <p className={s.detail}>{line.detail}</p>}

      {editing ? (
        <div className={s.editBox}>
          <Field label="품목명" value={name} onChange={(e) => setName(e.target.value)} />
          <Field label="수량" inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value.replace(/[^0-9]/g, ''))} />
          <label className={s.selectField}>
            <span>매칭할 사전 주문</span>
            <select value={key} onChange={(e) => setKey(e.target.value)}>
              <option value="">주문에 없는 품목</option>
              {menuOptions.map(([k, label]) => (
                <option key={k} value={k}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <div className={s.inline}>
            <Button size="sm" onClick={() => onSave({ rawName: name, quantity: qty === '' ? null : Number(qty), matchedKey: key || null })}>
              고치고 다시 비교
            </Button>
            <Button size="sm" variant="ghost" onClick={onEdit}>
              취소
            </Button>
          </div>
        </div>
      ) : (
        <>
          {groupApplied ? (
            <p className={s.applied}>
              <Icon name="check" size={14} /> 공통 설명 적용됨
            </p>
          ) : (
            <div className={s.explain}>
              {reasons.length > 0 && line.result === 'MISMATCH' && (
                <div className={s.reuse}>
                  <span>구매 수량에 적은 이유로 설명</span>
                  <div className={s.reuseChips}>
                    {reasons.map((r) => (
                      <button
                        key={r}
                        type="button"
                        className={review.reuse === r ? s.reuseOn : ''}
                        onClick={() => onReview({ reuse: review.reuse === r ? undefined : r })}
                      >
                        {r}
                      </button>
                    ))}
                  </div>
                </div>
              )}
              {!review.reuse && (
                <Field
                  label="직접 설명"
                  value={review.note ?? ''}
                  onChange={(e) => onReview({ note: e.target.value })}
                  placeholder={line.matchedKey ? '예: 카운터에서 수량을 잘못 찍었어요' : '예: 담당자가 따로 산 음료예요'}
                />
              )}
            </div>
          )}
          <button type="button" className={s.editLink} onClick={onEdit}>
            <Icon name="edit" size={14} /> 추출 결과 고치기
          </button>
        </>
      )}
    </li>
  );
}

function ReceiptPaper() {
  return (
    <div className={s.paper} aria-label="영수증 예시">
      <p className={s.store}>{receiptPaper.store}</p>
      {receiptPaper.meta.map((m) => (
        <p key={m} className={s.meta}>
          {m}
        </p>
      ))}
      <hr />
      <ReceiptItems />
      <hr />
      {receiptPaper.payment.map((m) => (
        <p key={m} className={s.meta}>
          {m}
        </p>
      ))}
    </div>
  );
}

function ReceiptItems() {
  return (
    <table className={s.items}>
      <tbody>
        {receiptPaper.items.map((i) => (
          <tr key={i.name}>
            <td>{i.name}</td>
            <td>{i.qty ?? '■'}</td>
            <td>{i.price}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
