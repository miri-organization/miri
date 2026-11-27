# MIRI 프론트엔드

Mock 데이터로 동작하는 UI/UX 프로토타입입니다. 아직 백엔드 API와 연동하지 않았습니다. 화면의 동작은 시나리오 확인용이며 비즈니스 정책의 기준은 [docs](../docs)입니다.

## 기술 스택

React 19, TypeScript 5.8, Vite 6, React Router 7, CSS Modules, Pretendard(CDN)

## 설치와 실행

Node.js 20 이상이 필요합니다.

```bash
cd frontend
npm ci          # package-lock.json 기준으로 설치
npm run dev     # http://localhost:5173
```

| 명령 | 내용 |
|---|---|
| `npm run dev` | 개발 서버 (포트 5173) |
| `npm run typecheck` | 타입 검사 |
| `npm run build` | 타입 검사 후 `dist/`에 빌드 |
| `npm run preview` | 빌드 결과 미리보기 |

## 환경변수

현재 사용하는 환경변수는 없습니다. 추가할 때는 Vite 규칙에 따라 `VITE_` 접두사를 붙이고, 실제 값은 Git에서 제외되는 `.env.local`에 둡니다.

## 백엔드 연동 (예정)

연동 작업에서 아래 내용을 적용합니다. 현재 코드에는 API 호출, 프록시, CSRF 처리가 없습니다. 회원 정책과 프론트엔드의 차이는 [회원 정책 19장](../docs/policies/member-policy.md)에 정리되어 있습니다.

**Vite Proxy**

백엔드는 `http://localhost:8080`의 `/api` 아래에서 동작하고 CORS를 열지 않았습니다. 개발 중에는 Vite 프록시로 같은 출처처럼 호출합니다. 설정 예시는 다음과 같습니다(아직 적용하지 않음).

```ts
// vite.config.ts
server: {
  port: 5173,
  proxy: {
    '/api': 'http://localhost:8080',
  },
},
```

**세션 인증과 CSRF**

- 인증은 세션 쿠키(`JSESSIONID`, HttpOnly)로 합니다. 요청에 쿠키가 포함되도록 같은 출처(프록시)로 호출합니다.
- `POST`, `PATCH` 같은 변경 요청에는 CSRF 토큰이 필요합니다. `GET /api/auth/csrf`의 응답 `{ headerName, token }`에서 `headerName` 헤더에 `token`을 넣어 보냅니다.
- 토큰은 세션에 저장되므로 **로그인과 로그아웃 직후 다시 발급**받아야 합니다. `403 INVALID_CSRF_TOKEN`을 받으면 토큰을 다시 받습니다.
- 로그인(`POST /api/auth/login`)은 JSON이 아니라 `application/x-www-form-urlencoded` 본문(`email`, `password`)으로 보냅니다.

API 목록과 오류 코드는 [회원 정책 21장](../docs/policies/member-policy.md)을 참고합니다.

## 디렉터리

| 경로 | 역할 |
|---|---|
| `src/pages/` | 화면 단위 컴포넌트 (게시판, 모집 상세, 주문, 구매, 내 활동 등) |
| `src/components/` | 공통 UI 컴포넌트와 레이아웃 |
| `src/domain/` | 도메인 타입, 상태 라벨, 표시 형식 |
| `src/mock/` | 프로토타입용 샘플 데이터 |
| `src/demo/` | 시연용 역할·상태 전환 |
| `src/styles/` | 디자인 토큰과 기본 스타일 |
| `public/` | 정적 파일. `_redirects`는 Cloudflare Pages의 SPA 라우팅 설정 |

## 빌드

```bash
npm run build
```

결과물은 `dist/`에 생성되며 Git에서 제외됩니다.
