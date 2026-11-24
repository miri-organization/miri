/**
 * 미리 로고: 높이가 다른 두 잔이 하나의 캐리어에 함께 담긴 모습.
 * '각자의 주문이 한 번에 모여 픽업된다'는 공동 주문의 의미를 담았다.
 * 32 그리드 SVG. 16px(파비콘)에서도 두 잔과 캐리어가 구분되도록 형태를 단순화했다.
 */
export function LogoSymbol({ size = 32, title }: { size?: number; title?: string }) {
  return (
    <svg width={size} height={size} viewBox="0 0 32 32" role={title ? 'img' : undefined} aria-hidden={title ? undefined : true}>
      {title && <title>{title}</title>}
      <rect width="32" height="32" rx="9" fill="var(--palette-coffee-600)" />
      {/* 왼쪽 잔 (큰 잔) */}
      <rect x="6.5" y="6.5" width="9" height="2.6" rx="1.3" fill="var(--palette-ivory-100)" />
      <path d="M7.4 9.6h7.2l-1 11.4H8.4z" fill="var(--palette-ivory-100)" />
      {/* 오른쪽 잔 (작은 잔) */}
      <rect x="16.5" y="10" width="9" height="2.6" rx="1.3" fill="var(--palette-ivory-100)" />
      <path d="M17.4 13.1h7.2l-.8 7.9h-5.6z" fill="var(--palette-ivory-100)" />
      {/* 함께 담는 캐리어 */}
      <rect x="4.5" y="17.6" width="23" height="8.6" rx="2.8" fill="var(--palette-beige-200)" />
      <path d="M16 19.6v4.6" stroke="#C9B69E" strokeWidth="1.6" strokeLinecap="round" />
    </svg>
  );
}

export function Logo({ size = 30, showWord = true }: { size?: number; showWord?: boolean }) {
  return (
    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 9 }}>
      <LogoSymbol size={size} />
      {showWord && (
        <span
          style={{
            fontSize: Math.round(size * 0.74),
            fontWeight: 800,
            letterSpacing: '-0.05em',
            color: 'var(--text-primary)',
            lineHeight: 1,
          }}
        >
          미리
        </span>
      )}
    </span>
  );
}
