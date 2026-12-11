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

DB는 `image/jpeg`·`image/png`의 정확한 바이트 값, 저장본 5 MiB, 최소 128×64px, 한 변 최대 6,000px, 최대 1,200만 픽셀을 검사합니다. MIME CHECK는 바이너리 비교를 사용해 끝 공백과 대소문자 변형을 거절합니다. 요청 키와 SHA-256 지문은 함께 설정하거나 비웁니다. 삭제된 이미지 메타데이터에 저장 키나 삭제 재시도 시각이 남지 않도록 CHECK를 둡니다. 정리는 `next_delete_at` 및 `detail_expires_at` 인덱스로 대상을 찾습니다.

## 게시·교체·정리

1. 인증·담당자 확인 후 크기가 제한된 수신 바이트로 지문을 계산합니다. 지문은 기대 리비전의 8바이트 big-endian 값과 수신 바이트의 SHA-256을 연결해 다시 SHA-256으로 계산한 값입니다. 보관 중인 동일 키와 지문은 DB의 기존 응답을 반환합니다. 동일 키와 다른 지문은 `409`로 응답합니다. 두 경우 모두 새 이미지 디코딩이나 저장소 접근 없이 처리합니다.
2. 신규 요청은 이미지 시그니처·정적 포맷·해상도와 디코딩을 검사합니다. PNG는 청크 CRC와 별도로 고정 8 KiB 버퍼를 사용해 zlib 종료와 압축 해제한 행 바이트 수를 검사합니다. 픽셀을 재인코딩하고 크기를 재검사한 뒤 UUID 키의 비공개 볼륨에 게시합니다. 파일을 완성하고 내용을 동기화한 후 동일 볼륨의 하드 링크로 최종 이름을 원자적으로 생성합니다. 기존 최종 이름이 있으면 게시가 실패합니다.
3. 등록 트랜잭션은 첫 DB 작업으로 기존 모집 행 쓰기 잠금을 잡고 담당자를 재확인합니다. 멱등 키를 상태·리비전 검사 앞에서 다시 확인합니다. 같은 키의 첫 요청이 동시에 들어와 후보 파일을 둘 다 게시했다면 먼저 커밋한 파일을 유지하고 나머지 후보를 정리합니다. 교체할 때 기존 행의 현재 표시를 끄고 SQL을 flush한 뒤 새 리비전을 저장합니다.
4. 등록 DB 오류가 나면 새 트랜잭션에서 같은 모집을 잠그고 키가 참조되는지 확인합니다. 참조되지 않은 키만 삭제하고 DB 확인에 실패한 파일은 고아 정리 대상으로 남깁니다. 읽기와 물리 삭제도 DB 트랜잭션 밖에서 실행합니다.
5. 교체한 파일은 즉시 API 조회에서 제외하고 기본 5분 후 물리 삭제를 시도합니다. 실패하면 기본 5분 뒤 다시 예약합니다. 물리 삭제 완료 뒤 키를 비우며 동일 키의 재삭제는 안전합니다. 기본 24시간이 지난 미참조 파일은 등록 진행 여부와 DB 참조를 재확인한 뒤 정리합니다. 앱 종료로 중단된 정리는 다음 기동 때 재실행합니다.
6. 등록 후 기본 30일에 현재 파일을 만료하고 업로드 요청 UUID와 지문을 정리합니다. 메타데이터 슬롯과 리비전 번호는 남겨 만료된 현재 이미지와 미등록 상태를 구분합니다. 현재 파일을 구매 확정·취소 후 기본 7일에 단축하는 연결은 후속 Task에서 추가합니다. `PurchaseService.confirm`과 `RecruitmentService.cancel`에서 확정·취소 시각을 기록하는 기존 모집 잠금 안에서 `file_expires_at`과 `next_delete_at`을 기존 기한과 새 기한 중 이른 값으로 갱신할 수 있습니다.

## 이미지 처리 메모리 검토

각 백엔드 인스턴스의 공유 `Semaphore`가 신규 이미지의 구조 검증, 압축 해제, 디코딩, 픽셀 변환, 재인코딩을 제한합니다. `MIRI_RECEIPT_IMAGE_PROCESSING_CONCURRENCY`의 기본값은 `1`입니다. 허용량이 찬 요청은 대기 없이 `503 RECEIPT_IMAGE_PROCESSING_BUSY`를 받으며 영속 파일과 DB 행을 생성하지 않습니다. 허용된 작업은 성공과 예외 모두에서 `finally`로 permit을 반환합니다. 멱등 조회는 permit 획득 전에, 파일 게시와 등록 트랜잭션은 permit 반환 뒤에 수행합니다.

Servlet은 기본 `file-size-threshold=0B`에서 파일 파트를 임시 디스크에 저장합니다. 애플리케이션은 멱등 지문을 계산하기 위해 permit 획득 전에 압축 입력을 파일당 최대 5 MiB까지 바이트 배열로 읽습니다. 압축 입력의 읽기 중 임시 할당, multipart 임시 파일과 HTTP 수신 비용은 동시 요청 수에 비례하며 이미지 처리 한도 밖에 있습니다. [Spring Boot multipart 설정](https://docs.spring.io/spring-boot/4.1/appendix/application-properties/index.html#application-properties.web.spring.servlet.multipart.file-size-threshold)

동시성 제한 도입 전에는 JDK 21.0.4의 단독 프로세스에서 합성 4,000×3,000 RGBA16 PNG로 검증기를 측정했습니다. 입력 파일은 183,254 B이고, 압축 해제된 PNG 행 데이터는 96,003,000 B입니다. JVM의 사용 힙을 1 ms 간격으로 표본 추출했습니다.

| 측정 구간 | 최대 힙 설정 | 관측 피크 | 결과 |
|---|---:|---:|---|
| 청크·IDAT 검사 | 512 MiB | 4.5 MiB | 8 KiB 버퍼로 검사 |
| ImageIO 디코딩 | 512 MiB | 98.9 MiB | `DataBufferUShort`, 4,800만 샘플 |
| 픽셀 변환·재인코딩 | 512 MiB | 214.2 MiB | 저장본 83,647 B |
| 전체 검증 1장 | 512 MiB | 216.1 MiB | 성공 |
| 전체 검증 2장 동시 | 512 MiB | 479.4 MiB | 성공 |
| 전체 검증 2장 동시 | 256 MiB | 240.6 MiB | `copyPixels`의 `DataBufferInt` 할당에서 OOM |

16비트 원본 래스터는 약 91.6 MiB이며, 현재 8비트 ARGB 변환은 별도의 전체 프레임 약 45.8 MiB를 할당합니다. 두 래스터와 변환·인코더의 임시 할당이 겹치는 구간이 피크입니다. 이미 목표 픽셀 형식인 경우의 복제 생략과 16비트 입력의 행 단위 변환은 출력·메타데이터 제거 동작을 비교한 뒤 별도로 검토할 수 있습니다.

### 512 MiB Spring Boot 서버 측정

JDK 21.0.4의 512 MiB 힙에서 실제 내장 Tomcat, Testcontainers MySQL과 로컬 이미지 저장소를 사용했습니다. 로그인, CSRF 확인, 영수증 조회 후의 JVM 힙은 108.4 MiB였습니다. 4,000×3,000 RGBA16 합성 PNG를 파일 상한인 5 MiB로 맞추고 기본 permit 1에서 실제 HTTP multipart로 연속 세 번 등록·교체했습니다. 각 요청 전후의 사용 힙을 약 1 ms 간격으로 표본 추출했습니다.

| 요청 | 응답 | 처리 전 사용 힙 | 관측 피크 |
|---|---:|---:|---:|
| 최초 등록 | 201 | 108.4 MiB | 266.8 MiB |
| 첫 교체 | 200 | 244.4 MiB | 396.7 MiB |
| 두 번째 교체 | 200 | 396.7 MiB | 442.8 MiB |

마지막 리비전의 메타데이터와 이미지 조회도 성공했습니다. 442.8 MiB는 테스트 JVM 전체의 관측치로, 512 MiB 힙과의 차이는 약 69 MiB였습니다. 측정은 예약 정리와 다른 API의 동시 부하 없이 진행했습니다. 운영에서는 다른 API 요청, GC의 회수 시점, multipart 임시 디스크 사용량과 JVM 네이티브 메모리까지 용량을 산정해야 합니다. 저장소에는 배포 백엔드의 최대 힙이나 컨테이너 메모리 한도가 지정되어 있지 않습니다.

## 후속 계약

분석 시도는 `receipt_image(receipt_id, revision)`을 복합 FK로 참조합니다. Task 8-5의 `analysis_line`과 `comparison_item`은 시도별 최초본 `INITIAL`과 담당자의 최신본 `CURRENT`을 유지합니다. Task 8-6의 분석 요청은 같은 모집 행 잠금을 공유하고 이미지 교체·확정·취소와 분석 결과 반영의 경쟁을 처리합니다. 분석 저장·조회 테이블은 [V14 분석 설계](../receipt-analysis-persistence.md)에 속합니다. 시도 무효화 및 종료 후 7일 기한 단축의 연결은 후속 범위입니다.
