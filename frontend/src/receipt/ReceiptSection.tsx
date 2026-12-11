/**
 * 구매 관리의 영수증 구역(선택). 영수증 등록·교체, AI 분석 요청과 진행 상태, 결과 요약과 검토 열기,
 * 영수증 수량을 실제 구매 수량 입력 칸에 채우기를 담당한다. 영수증 없이도, 분석이 실패해도 수동 확정은 그대로 된다.
 */
import { useEffect, useState } from 'react';
import { errorMessage } from '../api/client';
import { isActiveAnalysis } from '../api/receipt';
import type { PurchaseItemInput, PurchaseSheet } from '../api/purchase';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { useToast } from '../components/toast';
import { Button, Callout, Section } from '../components/ui';
import { FAILURE_TEXT, INVALIDATION_TEXT, prefillPlan, reviewTally, type PrefillPlan } from './analysisModel';
import { AnalysisReview, receiptErrorText, Summary } from './AnalysisReview';
import { ReceiptCapture, type CaptureStore } from './ReceiptCapture';
import type { ReceiptState } from './useReceipt';
import s from './Receipt.module.css';

const dateTime = new Intl.DateTimeFormat('ko-KR', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' });
const formatAt = (at: string) => dateTime.format(new Date(at));

export function ReceiptSection({ state, capture, sheet, saveItems, purchaseLocked, onPrefill }: {
  state: ReceiptState;
  /** 등록 시트 진행 상태(화면이 잠시 바뀌어도 남도록 구매 관리 화면이 들고 있다) */
  capture: CaptureStore;
  /** 구매 시트. 취소된 모집은 시트가 없어(null) 보관 중인 영수증과 분석 결과를 볼 수만 있다 */
  sheet: PurchaseSheet | null;
  saveItems: (inputs: PurchaseItemInput[]) => Promise<PurchaseSheet | null>;
  purchaseLocked: boolean;
  /** 영수증 기준 실제 구매 수량을 입력 칸에 채운다(저장은 담당자가 한다) */
  onPrefill: (plan: PrefillPlan) => void;
}) {
  const { showToast } = useToast();
  const [reviewOpen, setReviewOpen] = useState(false);
  const [viewer, setViewer] = useState(false);
  const { receipt, analysis, active, live } = state;
  const editing = sheet?.status === 'PURCHASING';
  const busy = state.busy !== null || purchaseLocked;
  const snapshot = analysis?.result?.current;
  // 충돌 뒤 최신 결과를 다 읽을 때까지는 수정·검토를 열지 않는다
  const canEdit = editing && Boolean(receipt?.analysisEditable) && !state.resyncing;
  // 이미지가 만료·교체돼 사라지면 확대 보기도 닫는다(다음 이미지에서 저절로 열리지 않게)
  const hasImage = Boolean(state.imageUrl);
  useEffect(() => {
    if (!hasImage) setViewer(false);
  }, [hasImage]);

  // 확정 이후 영수증이 없으면 구역을 숨긴다(활용 여부는 확정 패널이 보여 준다)
  if (sheet && !editing && receipt && !receipt.image) return null;

  const title = <>영수증으로 확인 <span className={s.muted}>(선택)</span></>;
  if (!receipt) {
    return (
      <Section id="sec-receipt" title={title}>
        {state.error
          ? <Callout tone="danger" icon="alert">{errorMessage(state.error)} <Button size="sm" variant="ghost" onClick={state.reloadAll}>다시 시도</Button></Callout>
          : <p className={s.muted} role="status">영수증 정보를 불러오고 있어요.</p>}
      </Section>
    );
  }

  if (state.replacing) {
    // 교체는 끝났고 새 영수증 정보를 아직 읽지 못했다. 이전 영수증의 이미지·분석은 보이지 않는다.
    return (
      <Section id="sec-receipt" title={title}>
        {state.error
          ? <Callout tone="danger" icon="alert">영수증은 바꿨지만 새 영수증 정보를 불러오지 못했어요. <Button size="sm" variant="ghost" onClick={state.reloadAll}>다시 불러오기</Button></Callout>
          : <p className={s.muted} role="status">새 영수증을 반영하고 있어요.</p>}
      </Section>
    );
  }

  const image = receipt.image;
  const latest = receipt.latestAttempt;
  const status = live && latest && live.analysisId === latest.analysisId ? live.status : latest?.status;
  // 상세는 끝났는데 영수증 정보를 아직 다시 읽지 못한 동안
  const finished = Boolean(active && live && live.analysisId === active.analysisId && !isActiveAnalysis(live.status));
  const remaining = receipt.remainingCalls;
  const available = Boolean(image) && state.imageAvailable;
  const canAnalyze = editing && available && !active && remaining > 0;
  const tally = snapshot ? reviewTally(snapshot) : null;

  const uploadDone = async (attempt: Parameters<ReceiptState['upload']>[0]) => {
    const outcome = await state.upload(attempt);
    if (outcome.ok) {
      capture.setOpen(false);
      showToast(image ? '영수증을 바꿨어요. 새 영수증으로 다시 분석해 주세요.' : '영수증을 등록했어요');
    }
    return outcome;
  };

  const analyze = async () => {
    const outcome = await state.analyze();
    if (outcome.ok) showToast('분석을 요청했어요. 끝나면 이 화면에 결과가 보여요.');
  };

  const prefill = () => {
    if (!snapshot || !sheet) return;
    const plan = prefillPlan(sheet, snapshot);
    onPrefill(plan);
  };

  const replaceWarning = receipt.effectiveAnalysisId || active
    ? '교체하면 지금 영수증의 분석 결과와 검토 내용은 더 이상 쓰지 않아요. 새 영수증은 다시 분석해야 해요.'
    : null;

  return (
    <Section id="sec-receipt" title={title}
      description={editing ? '영수증 사진을 올리면 AI가 사전 주문과 비교해 줘요. 결과는 참고용이고 구매 확정은 직접 해요.' : undefined}>
      <div className={s.box}>
        {!image ? (
          editing ? (
            <div className={s.empty}>
              <p>등록한 영수증이 없어요. 영수증 없이도 직접 확인해 확정할 수 있어요.</p>
              <Button size="sm" icon="camera" disabled={busy} onClick={() => { state.clearFailure(); capture.start(); }}>영수증 사진 등록</Button>
            </div>
          ) : (
            <p className={s.muted}>등록한 영수증이 없어요.</p>
          )
        ) : (
          <div className={s.imageRow}>
            {available && state.imageUrl ? (
              <button type="button" className={s.thumb} onClick={() => setViewer(true)} aria-label="영수증 크게 보기">
                <img src={state.imageUrl} alt="" />
              </button>
            ) : (
              <span className={`${s.thumb} ${s.thumbOff}`} aria-hidden><Icon name="receipt" size={24} /></span>
            )}
            <div className={s.imageMeta}>
              <b>{image.revision > 1 ? `${image.revision}번째로 등록한 영수증` : '등록한 영수증'}</b>
              <span>{formatAt(image.uploadedAt)} 등록</span>
              {available
                ? <span>{formatAt(image.expiresAt)}까지 보관해요</span>
                : <span>보관 기간이 지나 이미지를 볼 수 없어요</span>}
              {available && !state.imageUrl && state.imageError != null && <span>이미지를 불러오지 못했어요</span>}
            </div>
            {editing && (
              <Button size="sm" variant="ghost" disabled={busy} onClick={() => { state.clearFailure(); capture.start(); }}>교체</Button>
            )}
          </div>
        )}

        {/* 분석 상태 */}
        {image && active && (
          <div className={`${s.status} ${s.statusAi}`} role="status">
            <p className={s.statusHead}><Icon name="sparkle" size={18} />
              {finished ? '분석이 끝났어요. 결과를 불러오고 있어요' : status === 'PENDING' ? '분석 순서를 기다리고 있어요' : '영수증을 읽고 있어요'}
            </p>
            <div className={s.progress} aria-hidden><span /></div>
            {state.error != null && (
              <p className={s.muted}>
                최신 상태를 확인하지 못했어요. <Button size="sm" variant="ghost" onClick={state.reloadAll}>다시 확인</Button>
              </p>
            )}
            <p className={s.muted}>
              보통 몇 초에서 1분 안에 끝나요. 화면을 떠나도 분석은 계속되고, 기다리지 않고 직접 확인해 확정해도 돼요.
              {receipt.effectiveAnalysisId ? ' 새 결과가 나올 때까지 이전 결과는 볼 수만 있어요.' : ''}
            </p>
          </div>
        )}
        {image && !active && latest?.status === 'FAILED' && (
          <div className={`${s.status} ${s.statusDanger}`}>
            <p className={s.statusHead}><Icon name="alert" size={18} />분석하지 못했어요</p>
            <p className={s.muted}>
              {latest.failureCode ? FAILURE_TEXT[latest.failureCode] : ''}
              {receipt.effectiveAnalysisId ? ' 이전 분석 결과는 그대로 쓸 수 있어요.' : ' 다시 분석하거나 직접 확인해 확정해 주세요.'}
            </p>
          </div>
        )}
        {image && !active && latest?.status === 'INVALIDATED' && latest.invalidationCode && (
          <div className={`${s.status} ${s.statusDanger}`}>
            <p className={s.statusHead}><Icon name="info" size={18} />{INVALIDATION_TEXT[latest.invalidationCode]}</p>
          </div>
        )}

        {image && editing && !active && (
          <div className={s.actions}>
            {canAnalyze && (
              <Button icon="sparkle" variant={receipt.effectiveAnalysisId ? 'secondary' : 'primary'} disabled={busy}
                aria-busy={state.busy === 'analyze'} onClick={() => void analyze()}>
                {state.busy === 'analyze' ? '요청하는 중…' : `${latest ? '다시 분석' : 'AI로 분석하기'} (${remaining}회 남음)`}
              </Button>
            )}
          </div>
        )}
        {image && editing && !active && available && remaining === 0 && (
          <p className={s.muted}>이 모집의 분석 요청 횟수를 모두 썼어요. 결과를 직접 확인해 확정해 주세요.</p>
        )}
        {image && editing && !active && receipt.effectiveAnalysisId && canAnalyze && (
          <p className={s.muted}>다시 분석이 실패해도 지금 결과는 그대로 남아요.</p>
        )}
        {state.errorFor('analyze') != null && <Callout tone="danger" icon="alert">{receiptErrorText(state.errorFor('analyze'))}</Callout>}

        {/* 결과 요약 */}
        {receipt.effectiveAnalysisId && (
          snapshot ? (
            <>
              <Summary snapshot={snapshot} />
              {analysis?.result?.coverage === 'PARTIAL' && <Callout tone="warn" icon="alert">영수증 일부만 읽었어요.</Callout>}
              <div className={s.actions}>
                <Button variant={tally?.remaining ? 'primary' : 'secondary'} icon="receipt" onClick={() => setReviewOpen(true)}>
                  {canEdit && tally?.remaining ? '결과 확인하고 검토하기' : '분석 결과 보기'}
                </Button>
                {editing && (
                  <Button variant="ghost" icon="check" disabled={busy} onClick={prefill}>영수증 수량으로 구매 수량 채우기</Button>
                )}
              </div>
            </>
          ) : state.analysisError ? (
            <Callout tone="danger" icon="alert">
              {receiptErrorText(state.analysisError)}
            </Callout>
          ) : (
            <p className={s.muted} role="status">분석 결과를 불러오고 있어요.</p>
          )
        )}

      </div>

      <ReceiptCapture store={capture} onClose={() => capture.setOpen(false)} replacing={Boolean(image)} replaceWarning={replaceWarning}
        expectedRevision={receipt.lastRevision} onUpload={uploadDone} busy={state.busy === 'upload'} />
      {snapshot && (
        <AnalysisReview open={reviewOpen} onClose={() => { setReviewOpen(false); state.dismissConflict(); }} state={state} sheet={sheet} canEdit={canEdit}
          saveItems={saveItems} purchaseLocked={purchaseLocked} />
      )}
      <Sheet open={viewer && Boolean(state.imageUrl)} onClose={() => setViewer(false)} variant="modal" wide title="등록한 영수증">
        {state.imageUrl && <img className={s.viewer} src={state.imageUrl} alt="등록한 영수증" />}
      </Sheet>
    </Section>
  );
}
