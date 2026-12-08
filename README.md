# 미리(MIRI)

카페에 가는 사람과 커피가 필요한 사람을 연결해 공동 주문 모집부터 구매, 픽업까지 관리하는 서비스입니다. AI공학관을 초기 적용 대상으로 합니다.

**해결하려는 문제**

- 카페가 먼 환경에서 여러 사람이 각자 이동하는 불편
- 지인 중심으로만 이루어지는 공동 주문
- 메신저로 주문을 취합하고 구매 상황을 공유하기 어려운 문제

## 1차 MVP

개발 기간은 2026.11.24 ~ 2026.12.16입니다. 범위의 기준은 [MVP 정의서](docs/spec/MVP.md)입니다.

**2026.11.27 팀 회의 변경 사항**

- 영수증 OCR과 AI 구매 검증은 1차 MVP에서 제외하고 2차 마일스톤 이후로 미룹니다. 구매 확정은 구매 담당자의 수동 확인으로 합니다.
- 메뉴와 옵션을 자유 입력하는 대신, 자체 구축한 카페·메뉴 DB에서 지점과 메뉴를 선택하는 방식으로 바꿉니다.
- 명세 문서(MVP, 요구사항)에는 아직 반영하지 않았습니다. 변경 내용은 작성 중인 카페·메뉴 설계 문서에서 정리하고 있습니다.

**주요 기능과 진행 상태**

| 기능 | 상태 |
|---|---|
| 이메일 회원가입, 로그인·로그아웃, 내 정보 조회, 닉네임 변경 | 백엔드 구현, 화면 연동 |
| 카페·메뉴 조회 | 백엔드 구현, 화면 연동 |
| 모집글 작성·조회·수정·취소, 시간·수동 마감, 공지, 예상 복귀 시각 | 백엔드 구현, 화면 연동 |
| 주문 참여·수정·철회, 정원 관리, 주문 취합 | 백엔드 구현, 화면 연동 |
| 수동 구매 확정, 참여자별 요청 금액, 픽업 완료 | 백엔드 구현, 화면 연동 |
| 내 활동(작성·참여한 모집) | 백엔드 구현, 화면 연동 |
| Google 로그인 | 핵심 기능 이후 착수 |
| 영수증 OCR·AI 구매 검증 | 2차 마일스톤. 화면 참고용 프로토타입만 있음 |

화면은 모두 백엔드 API를 사용합니다. 실제 서비스 경로에는 Mock 데이터가 없으며, 남아 있는 프로토타입 코드의 용도는 [frontend/README.md](frontend/README.md#남은-프로토타입-코드)에 정리했습니다. 배포 환경(HTTPS, 동일 출처 프록시) 검증은 아직 하지 않았습니다.

실제 결제, 송금, 정산 지급은 하지 않습니다. 결제 필수 모집의 토스페이먼츠 **테스트** 결제·환불과 자체 모의 정산은 Task 9에서 구현 중입니다([결제 정책](docs/policies/payment-policy.md)).

## 기술 스택

| 영역 | 기술 |
|---|---|
| 백엔드 | Java 21, Spring Boot 4.1, Spring Security(세션), Spring Data JPA, Flyway, Gradle |
| DB | MySQL 8.4 (로컬은 Docker Compose, 테스트는 Testcontainers) |
| 프론트엔드 | React 19, TypeScript, Vite, React Router |
| 배포 | 프론트엔드 프로토타입: Cloudflare Pages |

## 디렉터리 구조

```text
.
├── backend/     Spring Boot API 서버       → backend/README.md
├── frontend/    React 웹                    → frontend/README.md
├── docs/
│   ├── spec/       MVP, 요구사항, 상태·권한표
│   ├── policies/   도메인별 정책과 API
│   └── design/     DB 논리 설계, ERD, 도메인별 상세 설계
├── AGENTS.md    AI 에이전트 공통 규칙
└── CLAUDE.md    Claude Code 전용 규칙
```

## 팀원 역할

| 담당 | 이름 | 주요 영역 |
|---|---|---|
| 프로젝트 책임·백엔드 | 오시건 | 정책·설계 확정, `backend/` |
| 프론트엔드 | 신상윤 | `frontend/` |
| AI·데이터 | 최화영 | `ai/`, `data/` |

## 시작하기

필요한 도구: Git, JDK 21, Docker Desktop, Node.js 20 이상

```bash
git clone <저장소 주소>
cd <저장소 디렉터리>
```

- 백엔드 실행: [backend/README.md](backend/README.md)
- 프론트엔드 실행: [frontend/README.md](frontend/README.md)

## 설계 문서

| 문서 | 내용 |
|---|---|
| [docs/spec/MVP.md](docs/spec/MVP.md) | 범위와 일정 |
| [docs/spec/REQUIREMENTS.md](docs/spec/REQUIREMENTS.md) | 요구사항과 비즈니스 정책 |
| [docs/spec/PERMISSION_MATRIX.md](docs/spec/PERMISSION_MATRIX.md) | 모집 상태 전이와 역할별 권한 |
| [docs/policies/member-policy.md](docs/policies/member-policy.md) | 회원 정책과 회원 API (21장) |
| [docs/design/database/logical-model.md](docs/design/database/logical-model.md) | 전체 DB 논리 설계 |
| [docs/design/database/erd.md](docs/design/database/erd.md) | 전체 ERD |
| [docs/design/database/member-schema.md](docs/design/database/member-schema.md) | 회원 DB 상세 설계 |

문서마다 **확정, 잠정, 확인 필요, 미결정**을 구분합니다. 확정되지 않은 내용은 확정 정책처럼 구현하지 않습니다.

## Git 협업 규칙

### 브랜치

`develop` 없이 `main`과 작업 브랜치만 사용합니다.

| 브랜치 | 용도 |
|---|---|
| `main` | 검증과 병합이 끝난 코드 |
| `feat/*` | 기능 개발 (예: `feat/backend-cafe-menu`) |
| `fix/*` | 오류 수정 |
| `refactor/*` | 리팩토링 |
| `docs/*` | 문서 수정 |
| `chore/*` | 환경 및 설정 변경 |

- `main`에서 직접 작업하거나 push하지 않습니다.
- 작업 전에 최신 `main`을 받아 브랜치를 만듭니다.

```bash
git switch main
git pull
git switch -c feat/<작업명>
```

- 작업이 끝나면 PR로 `main`에 병합합니다.
- force push와 공유된 이력의 재작성은 하지 않습니다.

### 커밋 메시지

[Conventional Commits](https://www.conventionalcommits.org/) 형식을 따르되 설명은 한글로 씁니다. 한 커밋에는 하나의 논리적 변경만 담습니다.

```text
type(scope): 한글 설명
```

- `type`은 아래의 영문 키워드를 그대로 씁니다.
- `scope`는 선택입니다. 쓰면 변경 영역을 짧게 적습니다(예: `backend`, `frontend`, `cafe`).
- 설명은 무엇을 바꿨는지 간결하고 명확하게 씁니다.
- 이 규칙 이전의 영문 커밋 이력은 바꾸지 않습니다.

| 타입 | 용도 |
|---|---|
| `feat` | 기능 추가 |
| `fix` | 오류 수정 |
| `docs` | 문서 변경 |
| `refactor` | 동작 변경 없는 코드 개선 |
| `test` | 테스트 추가 및 수정 |
| `chore` | 환경 및 설정 관리 |
| `style` | 코드 형식 변경 |
| `perf` | 성능 개선 |
| `build` | 빌드 및 의존성 변경 |
| `ci` | CI/CD 설정 변경 |

```text
feat: 카페 및 메뉴 조회 API 구현
fix: 비활성 메뉴 조회 오류 수정
test: 카페 메뉴 통합 테스트 추가
docs: 카페 메뉴 정책 및 DB 설계 문서 갱신
refactor: 회원가입 서비스 구조 개선
chore: 개발 환경 설정 변경
feat(frontend): 모집글 작성 화면 추가
```

### PR

PR 본문에 다음 네 가지를 짧게 씁니다. 템플릿이 자동으로 채워집니다.

1. 변경 목적
2. 주요 변경 사항
3. 테스트 결과
4. 다른 기능에 미치는 영향

별도 승인 절차는 두지 않습니다. 다른 담당자의 영역(공통 설정, 공통 코드, DB 마이그레이션, API 형식 등)에 영향을 주는 변경은 병합 전에 해당 담당자와 공유합니다.

## AI 개발 도구

AI 도구 사용은 선택입니다. 사용할 때는 [AGENTS.md](AGENTS.md)의 공통 규칙을 따릅니다. 규칙 문서는 다음과 같이 나뉩니다.

| 문서 | 읽는 도구 | 내용 |
|---|---|---|
| [AGENTS.md](AGENTS.md) | Codex 등 모든 에이전트 | 공통 규칙의 기준 문서 |
| [CLAUDE.md](CLAUDE.md) | Claude Code | `AGENTS.md`를 불러오고 전용 규칙만 추가 |

**스킬**

Claude Code에서는 [Superpowers](https://github.com/obra/superpowers) 플러그인을 사용하고 있습니다. 설치는 각자 선택이며 설치 방법은 해당 저장소를 참고합니다. 이 프로젝트의 작업 흐름(설계 → 구현 → 검증)과 맞는 주요 스킬은 다음과 같습니다.

| 스킬 | 목적 |
|---|---|
| `brainstorming` | 구현 전에 요구사항과 설계 대안을 정리 |
| `writing-plans`, `executing-plans` | 작업 계획을 세우고 단계별로 실행 |
| `test-driven-development` | 테스트를 먼저 작성하고 구현 |
| `systematic-debugging` | 원인을 확인한 뒤 수정 |
| `verification-before-completion` | 완료 보고 전에 테스트와 결과를 직접 확인 |
| `requesting-code-review` | 큰 작업 후 독립 검토 요청 |

스킬은 작업 방식을 돕는 도구이며 `AGENTS.md`의 규칙보다 우선하지 않습니다. 개인 설정(`.claude/settings.local.json`, `CLAUDE.local.md`), 대화 기록, 인증 정보는 저장소에 올리지 않습니다.
