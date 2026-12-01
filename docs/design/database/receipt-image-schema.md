# 영수증 이미지 DB 설계 (Task 8-3)

| 항목 | 내용 |
|---|---|
| 상태 | Task 8-2 승인, Task 8-3 이미지 계약 |
| 마이그레이션 | [V8](../../../backend/src/main/resources/db/migration/V8__create_receipt_image.sql) |
| 관련 문서 | [영수증 이미지 API와 저장소 설정](../../../backend/README.md#영수증-이미지-api), [논리 모델](logical-model.md), [권한표](../../spec/PERMISSION_MATRIX.md) |

## 테이블과 제약

| 테이블 | 식별·관계와 주요 데이터 |
|---|---|
| `receipt` | `id BIGINT` PK, `recruitment_id BIGINT` FK·UNIQUE, `last_revision INT UNSIGNED DEFAULT 0`, `created_at`, `updated_at` |
| `receipt_image` | `(receipt_id BIGINT, revision INT UNSIGNED)` 복합 PK, `receipt_id` FK, `is_current TINYINT UNSIGNED`, `current_receipt_id` STORED 생성 컬럼·UNIQUE. 저장 키 `BINARY(16)` UNIQUE, MIME, 바이트 수, 너비·높이, 요청 UUID·지문, 등록·만료·삭제 시각과 삭제 실패 횟수 |

모든 시각은 `DATETIME(6)` UTC입니다. `current_receipt_id`는 `is_current=1`일 때만 `receipt_id`를 가지므로 과거 행은 여러 건이고 현재 행은 최대 한 건입니다. 최초 등록 순서는 슬롯 INSERT → 리비전 1 INSERT → `last_revision` UPDATE입니다. FK는 `RESTRICT`이며 행을 제거해야 하는 경우 `receipt_image` → `receipt` 순입니다. 분석 도입 이후에는 이미지 리비전을 참조하는 분석 자식을 먼저 제거합니다.

DB는 JPEG·PNG MIME, 저장본 5 MiB, 최소 128×64px, 한 변 최대 6,000px, 최대 1,200만 픽셀을 검사합니다. 요청 키와 SHA-256 지문은 함께 설정하거나 비웁니다. 삭제된 이미지 메타데이터에 저장 키나 삭제 재시도 시각이 남지 않도록 CHECK를 둡니다. 정리는 `next_delete_at` 및 `detail_expires_at` 인덱스로 대상을 찾습니다.

## 게시·교체·정리

1. 인증·담당자 확인 뒤 이미지 시그니처·정적 포맷·디코딩·해상도와 입력 크기를 검증합니다. 픽셀을 재인코딩하고 크기를 재검사한 뒤 신뢰된 UUID 키의 비공개 볼륨에 게시합니다. 파일을 완성하고 내용을 동기화한 후 동일 볼륨의 하드 링크로 최종 이름을 원자적으로 생성합니다. 기존 최종 이름이 있으면 게시가 실패합니다.
2. 첫 DB 작업으로 기존 모집 행 쓰기 잠금을 잡고 담당자를 재확인합니다. 동일 요청 키는 상태·리비전 검사 앞에서 판별합니다. 요청 지문은 기대 리비전의 8바이트 big-endian 값과 수신 바이트의 SHA-256을 연결한 뒤 다시 SHA-256으로 계산합니다. 교체할 때 기존 행의 현재 표시를 끄고 SQL을 flush한 뒤 새 리비전을 저장합니다.
3. 등록 DB 오류가 나면 새 트랜잭션에서 같은 모집을 잠그고 키가 참조되는지 확인합니다. 참조되지 않은 키만 삭제하고 DB 확인에 실패한 파일은 고아 정리 대상으로 남깁니다. 읽기와 물리 삭제도 DB 트랜잭션 밖에서 실행합니다.
4. 교체한 파일은 즉시 API 조회에서 제외하고 기본 5분 후 물리 삭제를 시도합니다. 실패하면 기본 5분 뒤 다시 예약합니다. 물리 삭제 완료 뒤 키를 비우며 동일 키의 재삭제는 안전합니다. 기본 24시간이 지난 미참조 파일은 등록 진행 여부와 DB 참조를 재확인한 뒤 정리합니다. 앱 종료로 중단된 정리는 다음 기동 때 재실행합니다.
5. 등록 후 기본 30일에 현재 파일을 만료하고 업로드 요청 UUID와 지문을 정리합니다. 메타데이터 슬롯과 리비전 번호는 남겨 만료된 현재 이미지와 미등록 상태를 구분합니다. 현재 파일을 구매 확정·취소 후 기본 7일에 단축하는 연결은 후속 Task에서 추가합니다. `PurchaseService.confirm`과 `RecruitmentService.cancel`에서 확정·취소 시각을 기록하는 기존 모집 잠금 안에서 `file_expires_at`과 `next_delete_at`을 기존 기한과 새 기한 중 이른 값으로 갱신할 수 있습니다.

## 후속 계약

분석 시도는 `receipt_image(receipt_id, revision)`을 복합 FK로 참조합니다. Task 8-5의 `analysis_line`과 `comparison_item`은 시도별 최초본 `INITIAL`과 담당자의 최신본 `CURRENT`을 유지합니다. Task 8-6의 분석 요청은 같은 모집 행 잠금을 공유하고 이미지 교체·확정·취소와 분석 결과 반영의 경쟁을 처리합니다. 분석 테이블과 상태 전이는 후속 마이그레이션에 속합니다.
