import { useEffect, useRef, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { useAccountContentHidden } from '../auth/AuthContext';
import { IconButton } from './ui';
import mask from './mask.module.css';
import s from './Sheet.module.css';

/**
 * 모바일: 아래에서 올라오는 바텀시트 / PC: 가운데 모달
 * variant="modal"이면 모바일에서도 전체 높이 화면으로 연다.
 */
export function Sheet({
  open,
  onClose,
  title,
  subtitle,
  children,
  footer,
  variant = 'sheet',
  wide = false,
}: {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  subtitle?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
  variant?: 'sheet' | 'modal';
  wide?: boolean;
}) {
  const accountContentHidden = useAccountContentHidden();
  const panelRef = useRef<HTMLDivElement>(null);
  const closeRef = useRef(onClose);
  closeRef.current = () => {
    if (!accountContentHidden) onClose();
  };

  useEffect(() => {
    if (!open) return;
    const prev = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && closeRef.current();
    window.addEventListener('keydown', onKey);
    panelRef.current?.focus();
    return () => {
      document.body.style.overflow = prev;
      window.removeEventListener('keydown', onKey);
    };
  }, [open]);

  if (!open) return null;

  return createPortal(
    <div
      inert={accountContentHidden}
      className={`${s.root} ${variant === 'modal' ? s.modal : s.sheet} ${accountContentHidden ? mask.masked : ''}`}>
      <div className={s.scrim} onClick={onClose} aria-hidden />
      <div
        ref={panelRef}
        className={`${s.panel} ${wide ? s.wide : ''}`}
        role="dialog"
        aria-modal="true"
        aria-label={typeof title === 'string' ? title : undefined}
        tabIndex={-1}
      >
        {variant === 'sheet' && <span className={s.grabber} aria-hidden />}
        <header className={s.head}>
          <div className={s.titles}>
            <h2>{title}</h2>
            {subtitle && <p>{subtitle}</p>}
          </div>
          <IconButton icon="close" label="닫기" onClick={onClose} />
        </header>
        <div className={s.body}>{children}</div>
        {footer && <footer className={s.foot}>{footer}</footer>}
      </div>
    </div>,
    document.body,
  );
}
