# MIRI 전체 ERD

| 항목 | 내용 |
|---|---|
| 상태 | 논리 ERD. 기준 모델 확정, 카페·메뉴 반영(2026.11.27), 영수증·AI 4개 잠정(2차 마일스톤) |
| 승인 | 2026.11.25 (Task 2-2a), 2026.11.27 카페·메뉴 (Task 3-1), 2026.11.27 모집 (Task 4-2) |
| 관련 문서 | [DB 논리 설계](logical-model.md), [회원 DB 설계](member-schema.md), [카페·메뉴 DB 설계](cafe-menu-schema.md) |

| 구분 | 테이블 |
|---|---|
| 기준 모델 | `member`, `local_credential`, `social_account`(Task 3), `recruitment`, `participation`, `order_item` |
| 카페·메뉴 (2026.11.27) | `cafe`, `menu_category`, `menu`, `menu_option_group`, `menu_option`, `order_item_option` |
| 잠정 모델 (2차 마일스톤) | `receipt`, `receipt_analysis`, `analysis_line`, `comparison_item` |

`member`, `local_credential`, 카페·메뉴 5개 테이블, `recruitment`(V4, [모집 DB 설계](recruitment-schema.md))를 제외한 테이블의 타입, 길이, 인덱스는 도메인별 구현 직전에 확정한다. 공개 여부와 초대 코드(P1)는 포함하지 않았다. `social_account`의 "Task 3" 표기는 회원 설계 당시의 번호이며, 현재 Task 3은 카페·메뉴와 모집이다.

```mermaid
erDiagram
    MEMBER ||--o| LOCAL_CREDENTIAL : "일반 로그인"
    MEMBER ||--o{ SOCIAL_ACCOUNT : "소셜 로그인 (Task 3)"
    MEMBER ||--o{ RECRUITMENT : "작성 (HOST)"
    MEMBER ||--o{ PARTICIPATION : "참여"
    RECRUITMENT ||--o{ PARTICIPATION : "참여 목록"
    PARTICIPATION ||--|{ ORDER_ITEM : "주문 품목"
    CAFE ||--o{ MENU_CATEGORY : "카테고리"
    MENU_CATEGORY ||--o{ MENU : "메뉴"
    MENU ||--o{ MENU_OPTION_GROUP : "옵션 그룹"
    MENU_OPTION_GROUP ||--|{ MENU_OPTION : "옵션"
    CAFE ||--o{ RECRUITMENT : "방문 지점"
    MENU ||--o{ ORDER_ITEM : "주문된 메뉴"
    ORDER_ITEM ||--o{ ORDER_ITEM_OPTION : "선택 옵션"
    MENU_OPTION ||--o{ ORDER_ITEM_OPTION : "선택된 옵션"
    RECRUITMENT ||--o| RECEIPT : "현재 영수증 (잠정)"
    RECEIPT ||--o{ RECEIPT_ANALYSIS : "분석 시도 (잠정)"
    RECEIPT_ANALYSIS ||--o{ COMPARISON_ITEM : "비교 항목 (잠정)"
    RECEIPT_ANALYSIS ||--o{ ANALYSIS_LINE : "추출 품목 (잠정)"
    COMPARISON_ITEM |o--o{ ANALYSIS_LINE : "현재 매칭 (잠정)"
    COMPARISON_ITEM |o--o{ ANALYSIS_LINE : "AI 최초 매칭 (잠정)"

    MEMBER {
        bigint id PK
        string email UK
        boolean email_verified
        string nickname UK
        datetime created_at
        datetime updated_at
    }
    LOCAL_CREDENTIAL {
        bigint member_id PK, FK
        string password_hash
        datetime created_at
        datetime updated_at
    }
    SOCIAL_ACCOUNT {
        bigint id PK
        bigint member_id FK "UK(member, provider)"
        string provider "UK 2개에 포함"
        string provider_id "UK(provider, provider_id)"
        datetime created_at
    }
    RECRUITMENT {
        bigint id PK
        bigint host_id FK
        bigint cafe_id FK "방문 지점"
        string title
        string pickup_place
        datetime deadline_at
        datetime expected_return_at
        int max_quantity
        int ordered_quantity "통제된 중복"
        string status
        string notice_body "NULL 허용 (V7)"
        datetime notice_updated_at "NULL 허용 (V7)"
        string confirm_path "2차 마일스톤"
        string analysis_usage "2차 마일스톤"
        string cancel_reason "NULL 허용"
        datetime closed_at "NULL 허용"
        datetime purchase_started_at "NULL 허용 (V6)"
        datetime confirmed_at "NULL 허용 (V6)"
        datetime completed_at "NULL 허용 (V6)"
        datetime cancelled_at "NULL 허용"
        datetime created_at
        datetime updated_at
    }
    PARTICIPATION {
        bigint id PK
        bigint recruitment_id FK "UK(recruitment, member)"
        bigint member_id FK "UK(recruitment, member)"
        int requested_amount "NULL = 미입력 (V6)"
        boolean amount_recheck_required "V6"
        datetime created_at
        datetime updated_at
    }
    ORDER_ITEM {
        bigint id PK
        bigint participation_id FK
        bigint menu_id FK
        string menu_name "주문 시점 스냅샷"
        int base_price "주문 시점 기본 가격"
        int unit_price "주문 시점 한 잔 가격"
        int quantity
        int actual_quantity "NULL = 미확인 (V6)"
        string shortage_reason "NULL 허용 (V6)"
        datetime created_at
        datetime updated_at
    }
    ORDER_ITEM_OPTION {
        bigint order_item_id PK, FK "PK(order_item, option)"
        bigint menu_option_id PK, FK
        string group_name "스냅샷"
        string option_name "스냅샷"
        int extra_price "스냅샷"
    }
    CAFE {
        bigint id PK
        string name UK
        string address "NULL 허용"
        int display_order
        boolean is_active
    }
    MENU_CATEGORY {
        bigint id PK
        bigint cafe_id FK "UK(cafe, name)"
        string name
        int display_order
        boolean is_active
    }
    MENU {
        bigint id PK
        bigint category_id FK "UK(category, name)"
        string name
        int base_price
        int display_order
        boolean is_active
    }
    MENU_OPTION_GROUP {
        bigint id PK
        bigint menu_id FK "UK(menu, name)"
        string name
        int min_select
        int max_select
        int display_order
    }
    MENU_OPTION {
        bigint id PK
        bigint group_id FK "UK(group, name)"
        string name
        int extra_price
        boolean is_default
        int display_order
        boolean is_active
    }
    RECEIPT {
        bigint id PK
        bigint recruitment_id FK, UK
        int revision "교체마다 증가"
        string file_key "삭제 후 NULL"
        string content_type
        bigint file_size
        datetime uploaded_at
        datetime file_deleted_at "NULL 허용"
    }
    RECEIPT_ANALYSIS {
        bigint id PK
        bigint receipt_id FK
        int receipt_revision
        string status "PROCESSING, COMPLETED, FAILED"
        string failure_code "NULL 허용"
        datetime requested_at
        datetime finished_at "NULL 허용"
    }
    ANALYSIS_LINE {
        bigint id PK
        bigint analysis_id FK
        int line_no
        string ai_name
        int ai_quantity "NULL 허용"
        bigint ai_comparison_item_id FK "NULL 허용"
        string ai_match_status
        string item_name "담당자 수정값"
        int quantity "담당자 수정값"
        bigint comparison_item_id FK "NULL 허용"
        string match_status
    }
    COMPARISON_ITEM {
        bigint id PK
        bigint analysis_id FK
        string kind "ORDERED, EXTRA"
        string menu_name
        string option_text
        int ordered_quantity
        int extracted_quantity "NULL 허용"
        string result "MATCH, MISMATCH, UNKNOWN"
        string review_type "NULL = 미검토"
        string review_note
        datetime reviewed_at "NULL 허용"
    }
```
