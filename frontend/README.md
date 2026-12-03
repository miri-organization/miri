# MIRI 프론트엔드

UI/UX 프로토타입에서 시작해 백엔드 API로 전환하고 있습니다. 회원가입·로그인·로그아웃·로그인 상태는 실제 API를 사용하고, 나머지 화면은 아직 Mock 데이터로 동작합니다. 화면의 동작은 시나리오 확인용이며 비즈니스 정책의 기준은 [docs](../docs)입니다.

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

브라우저 번들에 들어가는 `VITE_` 환경변수는 아직 없습니다. 추가할 때는 Vite 규칙에 따라 `VITE_` 접두사를 붙이고, 실제 값은 Git에서 제외되는 `.env.local`에 둡니다.

| 이름 | 용도 |
|---|---|
| `MIRI_API_PROXY_TARGET` | 개발 서버(`npm run dev`, `npm run preview`)의 `/api` 프록시 대상. 기본 `http://localhost:8080`. 번들에는 포함되지 않음 |

백엔드를 다른 포트에서 실행했다면 셸에서 지정합니다.

```powershell
$env:MIRI_API_PROXY_TARGET = "http://localhost:8081"
npm run dev
```

## 백엔드 연동

F-2에서 공통 API 계층과 인증을 연결했습니다. 그 밖의 화면(게시판, 모집, 주문, 구매, 내 활동)은 아직 Mock 데이터로 동작하며 F-3 이후에 전환합니다. 회원 API 계약은 [회원 정책 21장](../docs/policies/member-policy.md)을 따릅니다.

**Vite Proxy**

백엔드는 `/api` 아래에서 동작하고 CORS를 열지 않았습니다. 브라우저는 `http://localhost:5173/api/...`를 호출하고 Vite가 경로를 유지한 채 백엔드로 전달합니다. 백엔드를 먼저 실행해 두어야 하며, 꺼져 있으면 화면에 연결 실패와 다시 시도 버튼이 표시됩니다.

**API 호출 (`src/api/`)**

- `client.ts`: `fetch`를 감싼 공통 요청. JSON 본문, 로그인용 폼 본문, 204 처리, `AbortSignal`, `{code,message}` 오류를 `ApiError`로 전달합니다. 네트워크 실패는 `NETWORK_ERROR`, JSON이 아닌 응답은 `UNEXPECTED_RESPONSE`입니다.
- `auth.ts`: 가입, 로그인, 로그아웃, 내 정보 조회

**세션 인증과 CSRF**

- 인증은 세션 쿠키(`JSESSIONID`, HttpOnly)로 합니다. JS에서 쿠키를 읽거나 저장하지 않습니다.
- 변경 요청(POST, PUT, PATCH, DELETE)에는 `GET /api/auth/csrf`의 `{ headerName, token }`을 헤더로 보냅니다. 토큰은 메모리에만 두고, 동시에 필요한 요청은 발급 1회를 공유합니다.
- 로그인하면 서버가 세션 ID와 토큰을 바꾸므로 토큰을 버리고 내 정보를 다시 읽습니다. 로그인 응답의 회원과 다시 읽은 회원이 다르면 성공으로 처리하지 않습니다. 로그아웃(204) 후에도 회원 정보와 토큰을 비웁니다.
- **계정 경계**: 다른 탭이 언제든 세션을 바꿀 수 있으므로 토큰을 계정 증명으로 씁니다. 서버는 로그인할 때마다 토큰을 교체하고 로그아웃·만료 시 버리므로, 토큰은 발급된 인증 구간에서만 통과합니다. 토큰을 **먼저 받고 그 뒤** `/api/members/me`로 소유 회원을 확인하며(순서를 바꾸면 확인 뒤 바뀐 세션의 토큰을 오인함), 요청을 시작할 때의 회원·인증 세대와 토큰 소유자가 같을 때만 보냅니다. 다르면 보내지 않고 화면의 로그인 상태를 갱신합니다(`ACCOUNT_CHANGED`).
- `403 INVALID_CSRF_TOKEN`: 위 확인을 다시 거쳐 같은 회원일 때만 새 토큰으로 1회 다시 보냅니다. 로그아웃도 같은 규칙을 따르므로 다른 계정의 세션을 종료하지 않습니다.
- 변경 요청의 인증 관련 실패는 계정 전환과 일반 CSRF 오류를 구분합니다. 세 경우 모두 서버에서 처리되지 않았으며 자동으로 다시 보내지 않습니다.

  | code | 의미 | 로그인 상태 |
  |---|---|---|
  | `ACCOUNT_CHANGED` | 다른 계정으로 바뀌어 보내지 않았거나 다시 보내지 않음. 서버가 먼저 거부했다면 그 응답은 `cause` | 새 계정으로 갱신 |
  | `UNAUTHENTICATED`(401) | 세션이 끝남(만료, 다른 탭 로그아웃) | 비로그인으로 갱신 |
  | `INVALID_CSRF_TOKEN`(403) | 같은 회원으로 확인한 새 토큰도 거부된 일반 CSRF 오류 | 세션 다시 확인 |

  화면은 `isAccountChanged(error)`로 계정 전환을 구분해 최신 계정 기준으로 다시 판단하게 합니다.
- 회원이 바뀔 때마다 인증 세대를 올리며, 이전 세대에서 시작한 요청의 늦은 응답(401 등)은 현재 로그인 상태를 바꾸지 않습니다.
- 로그인(`POST /api/auth/login`)은 `application/x-www-form-urlencoded` 본문(`email`, `password`)으로만 보냅니다.

**로그인 상태 (`src/auth/`)**

- 앱 시작과 새로고침 때 `GET /api/members/me`로 로그인 상태를 복원합니다(401은 비로그인, 연결 실패는 다시 시도). 복원 중에는 로그인·가입 폼을 보여 주지 않습니다.
- 회원 전용 경로(`/new`, `/me`, `/me/activity`, `/r/:id/purchase`)는 비로그인이면 로그인 안내를 보여 주고, 로그인 후 원래 화면(`?next=`)으로 돌아옵니다. 정규화한 최종 경로가 같은 출처의 루트 절대경로일 때만 허용하고, 아니면 게시판으로 이동합니다.
- 탭으로 돌아오면(30초 간격 이상) 세션을 다시 확인해 만료와 다른 탭의 계정 전환을 반영합니다.
- 가입 후에는 자동 로그인하지 않고 로그인 화면으로 이동합니다.

## 디렉터리

| 경로 | 역할 |
|---|---|
| `src/api/` | 공통 API 호출, CSRF 토큰, 도메인별 API 함수 |
| `src/auth/` | 로그인 상태, 회원 전용 경로 제어 |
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
