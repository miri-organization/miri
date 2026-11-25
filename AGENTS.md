# MIRI 작업 규칙

모든 AI 에이전트에 적용되는 공통 규칙의 기준 문서다. 도구별 문서는 이 문서를 참조하고 전용 규칙만 추가한다.

## 프로젝트

MIRI는 카페 공동 주문 및 픽업 모집 서비스다. Java, Spring, JPA, MySQL의 백엔드 기본기 학습을 함께 목표로 한다.

| 경로 | 내용 |
|---|---|
| `backend/` | Java 21, Spring Boot 4.1.x, Gradle, MySQL 8.4, Flyway |
| `frontend/` | React, TypeScript, Vite |
| `docs/` | 명세, 정책, 설계 |

## 역할

| 주체 | 역할 |
|---|---|
| 사용자 | 최종 의사결정 및 승인 |
| GPT | PM, 설계 검토, 작업 관리 및 학습 지원 |
| Claude Chat | 독립적인 설계 검토 |
| Claude Code | 상세 설계, 코드 구현 및 자체 테스트 |
| Codex | 독립적인 코드 검토 및 테스트. 별도 지시 없이 코드를 수정하지 않는다 |

## 문서

작업 시작 전 관련 문서를 확인한다.

| 문서 | 내용 |
|---|---|
| [docs/spec/MVP.md](docs/spec/MVP.md) | 범위와 일정 |
| [docs/spec/REQUIREMENTS.md](docs/spec/REQUIREMENTS.md) | 요구사항과 비즈니스 정책 |
| [docs/spec/PERMISSION_MATRIX.md](docs/spec/PERMISSION_MATRIX.md) | 상태 전이와 역할별 권한 |
| [docs/policies/member-policy.md](docs/policies/member-policy.md) | 회원 정책 |
| [docs/design/database/logical-model.md](docs/design/database/logical-model.md) | 전체 DB 논리 설계 |
| [docs/design/database/erd.md](docs/design/database/erd.md) | 전체 ERD |
| [docs/design/database/member-schema.md](docs/design/database/member-schema.md) | 회원 DB 상세 설계 |

- 회원 정책의 확정 사항이 기존 명세와 충돌하면 회원 정책을 우선한다.
- 문서의 **확정, 잠정, 확인 필요, 미결정** 구분을 지킨다. 확정 이외의 내용을 확정 정책처럼 구현하지 않는다.
- 문서에 없거나 서로 모순되는 내용은 임의로 정하지 않고 보고한다.
- 도메인별 물리 설계는 구현 직전에 확정한다.

## 작업 원칙

- 확정된 정책을 임의로 변경하지 않는다.
- 승인된 Task 범위만 작업하고, 완료 후 다음 Task로 넘어가지 않는다.
- 설계, 구현, 검증 단계를 구분한다.
- 작업 완료 후 변경 사항과 검증 결과를 보고한다. 확인하지 못한 내용은 확인하지 못했다고 쓴다.
- 불필요한 추상화와 과잉 설계를 지양한다.
- 사용자의 학습을 위해 주요 기술적 결정의 근거를 기록한다.

## Git과 인증 정보

- 루트 모노레포 하나로 관리한다.
- 커밋과 push는 사용자의 지시가 있을 때만 한다.
- 기존 커밋 이력을 삭제하거나 강제로 재작성하지 않는다.
- 비밀번호, API Key, Client Secret 등 인증 정보를 출력하거나 커밋하지 않는다. 환경변수 예시는 `backend/.env.example`에 둔다.
