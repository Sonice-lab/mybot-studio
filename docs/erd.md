# 데이터베이스 설계서 및 ERD

| 항목 | 내용 |
|---|---|
| 버전 | v3 (2026-12-27, dev 최신 구현 대조) / v2.1 (2026-12-15, 게시판 설계 추가) / v2 (2026-12-14, dev 구현 대조) |
| 작성일 | 2026-12-02 (v0.9) / 개정 2026-12-14, 2026-12-27 |
| 구현 기준 | `backend/src/main/resources/db/migration/V2__p0_schema.sql`(#22) 31개 + `V3__board.sql`(#226) 2개 = 33개 테이블 생성 완료 |
| 추가 설계 | 게시판 `board_posts`·`board_comments` 2개 (4.35, 2026-12-15 설계) — V3으로 구현 완료 |
| 기준 | prd_고정.md 및 순차 개정 문서 |
| DB | MySQL 8.4 / Flyway, 로컬 Docker MySQL 8.4 / CI Testcontainers / 운영 RDS |

## 1. 설계 원칙

회원·워크스페이스·챗봇으로 소유권을 추적한다. 운영자는 사전 등록된 Google issuer/sub로만 식별한다. 제작 상담방은 최초 제작 및 교체에서 재사용하며, 담당자는 상담방 단위로 지정한다. 결제·작업·운영 상태를 분리한다. 모든 금액은 KRW 정수, 시간은 UTC DATETIME(6), 표시·집계는 KST. 외부 호출은 DB 락 밖에서 수행한다. 아래 물리명 및 제약은 Flyway `V2__p0_schema.sql`로 실제 생성되었으며(P0·P1 컬럼 포함, P1~P3 전용 테이블 3개 제외) 로컬 Docker MySQL 8.4와 CI Testcontainers MySQL 8.4에서 `ddl-auto: validate`로 엔티티와 일치 여부를 검사한다. 실제 DDL과의 차이·구현 규칙은 [부록 B](#부록-b-실제-ddl-및-엔티티-구현-현황-2026-12-14-dev-기준)를 본다.

## 2. 전체 ERD

**관련 문서** · [PRD · 8. 주요 데이터 개념](./prd.md#8-주요-데이터-개념) · [시스템 아키텍처 · 4. 업무 모듈 설계](./architecture.md#4-업무-모듈-설계)

```mermaid
erDiagram
 MEMBERS ||--o| WORKSPACES : member_id
 WORKSPACES ||--o{ BOTS : workspace_id
 KNOWLEDGE_VERSIONS o|--o{ BOTS : active_version_id
 BOT_SETTINGS o|--o{ BOTS : active_setting_id
 WORKSPACES ||--o{ SUPPORT_ROOMS : workspace_id
 BOTS o|--o| SUPPORT_ROOMS : bot_id
 MEMBERS o|--o{ SUPPORT_ROOMS : assigned_admin_id
 SUPPORT_ROOMS ||--o{ SUPPORT_MESSAGES : room_id
 MEMBERS ||--o{ SUPPORT_MESSAGES : sender_id
 SUPPORT_ROOMS ||--o{ SUPPORT_ASSIGNMENTS : room_id
 MEMBERS o|--o{ SUPPORT_ASSIGNMENTS : from_admin_id
 MEMBERS ||--o{ SUPPORT_ASSIGNMENTS : to_admin_id
 MEMBERS ||--o{ SUPPORT_ASSIGNMENTS : actor_id
 SUPPORT_ROOMS ||--o{ SUPPORT_READ_STATES : room_id
 MEMBERS ||--o{ SUPPORT_READ_STATES : member_id
 SUPPORT_ROOMS ||--o{ PRODUCTION_JOBS : room_id
 BOTS ||--o{ PRODUCTION_JOBS : bot_id
 SUBMISSIONS o|--o{ PRODUCTION_JOBS : current_submission_id
 BOT_SETTINGS o|--o{ PRODUCTION_JOBS : candidate_setting_id
 QUOTES o|--o{ PRODUCTION_JOBS : current_quote_id
 PAYMENTS o|--o{ PRODUCTION_JOBS : paid_payment_id
 PRODUCTION_JOBS ||--o{ SUBMISSIONS : job_id
 MEMBERS ||--o{ SUBMISSIONS : submitted_by
 SUBMISSIONS ||--o{ TEST_QUESTIONS : submission_id
 MEMBERS ||--o{ TEST_QUESTIONS : author_id
 PRODUCTION_JOBS ||--o{ QUOTES : job_id
 SUBMISSIONS ||--o{ QUOTES : submission_id
 MEMBERS o|--o{ QUOTES : agreed_by
 MEMBERS ||--o{ QUOTES : author_id
 BOTS ||--o{ PAYMENT_ORDERS : bot_id
 QUOTES o|--o{ PAYMENT_ORDERS : quote_id
 PAYMENT_ORDERS ||--o| PAYMENTS : order_id
 PAYMENT_ORDERS ||--o{ PG_EVENTS : order_id
 BOTS ||--o{ KNOWLEDGE_VERSIONS : bot_id
 SUBMISSIONS ||--o{ KNOWLEDGE_VERSIONS : submission_id
 PRODUCTION_JOBS ||--o{ GENERATION_RUNS : job_id
 KNOWLEDGE_VERSIONS ||--o{ GENERATION_RUNS : knowledge_version_id
 KNOWLEDGE_VERSIONS ||--o{ CHUNKS : knowledge_version_id
 BOTS ||--o{ BOT_SETTINGS : bot_id
 KNOWLEDGE_VERSIONS ||--o{ TEST_RUNS : knowledge_version_id
 BOT_SETTINGS ||--o{ TEST_RUNS : setting_id
 PRODUCTION_JOBS ||--o{ TEST_RUNS : job_id
 TEST_RUNS ||--o{ TEST_RESULTS : test_run_id
 TEST_QUESTIONS ||--o{ TEST_RESULTS : question_id
 BOTS ||--o{ BOT_ORIGINS : bot_id
 BOTS ||--o| TOKEN_WALLETS : bot_id
 TOKEN_WALLETS ||--o{ TOKEN_LOTS : wallet_id
 PAYMENTS o|--o| TOKEN_LOTS : payment_id
 TOKEN_LOTS ||--o{ TOKEN_RESERVATIONS : lot_id
 BOTS ||--o{ TOKEN_RESERVATIONS : bot_id
 KNOWLEDGE_VERSIONS ||--o{ TOKEN_RESERVATIONS : knowledge_version_id
 BOT_SETTINGS ||--o{ TOKEN_RESERVATIONS : setting_id
 TOKEN_WALLETS ||--o{ TOKEN_LEDGER : wallet_id
 TOKEN_LOTS ||--o{ TOKEN_LEDGER : lot_id
 TOKEN_RESERVATIONS o|--o{ TOKEN_LEDGER : reservation_id
 BOTS ||--o{ QUESTION_OUTCOMES : bot_id
 KNOWLEDGE_VERSIONS o|--o{ QUESTION_OUTCOMES : knowledge_version_id
 BOT_SETTINGS o|--o{ QUESTION_OUTCOMES : setting_id
 BOTS ||--o{ REFUND_REQUESTS : bot_id
 PRODUCTION_JOBS o|--o{ REFUND_REQUESTS : job_id
 MEMBERS o|--o{ REFUND_REQUESTS : requester_id
 MEMBERS o|--o{ REFUND_REQUESTS : approver_id
 REFUND_REQUESTS ||--o{ REFUND_ITEMS : refund_id
 PAYMENTS ||--o{ REFUND_ITEMS : payment_id
 TOKEN_LOTS o|--o{ REFUND_ITEMS : lot_id
 REFUND_ITEMS ||--o{ REFUND_ATTEMPTS : item_id
 MEMBERS ||--o{ NOTIFICATIONS : member_id
 MEMBERS ||--o{ BOARD_POSTS : author_id
 BOARD_POSTS ||--o{ BOARD_COMMENTS : post_id
 MEMBERS ||--o{ BOARD_COMMENTS : author_id
 PRODUCTION_JOBS ||--o{ WORK_EVENTS : job_id
 MEMBERS o|--o{ WORK_EVENTS : actor_id
 BOTS ||--o{ ANSWER_CACHE : bot_id
 KNOWLEDGE_VERSIONS ||--o{ ANSWER_CACHE : knowledge_version_id
 BOT_SETTINGS ||--o{ ANSWER_CACHE : setting_id
 DELETION_TOMBSTONES {
 BIGINT id PK
 }
```

## 3. 테이블 목록 및 우선순위

| 테이블 | 우선순위 |
|---|---|
| `members` | P0 (일부 확장 필드 P1) |
| `workspaces` | P0 (일부 확장 필드 P1) |
| `bots` | P0 (일부 확장 필드 P1) |
| `support_rooms` | P0 (일부 확장 필드 P1) |
| `support_messages` | P0 (일부 확장 필드 P1) |
| `support_assignments` | P0 (일부 확장 필드 P1) |
| `support_read_states` | P1 (V2 미생성) |
| `production_jobs` | P0 (일부 확장 필드 P1) |
| `submissions` | P0 (일부 확장 필드 P1) |
| `test_questions` | P0 (일부 확장 필드 P1) |
| `quotes` | P0 (일부 확장 필드 P1) |
| `payment_orders` | P0 (일부 확장 필드 P1) |
| `payments` | P0 (일부 확장 필드 P1) |
| `pg_events` | P0 (일부 확장 필드 P1) |
| `knowledge_versions` | P0 (일부 확장 필드 P1) |
| `generation_runs` | P0 (일부 확장 필드 P1) |
| `chunks` | P0 (일부 확장 필드 P1) |
| `bot_settings` | P0 (일부 확장 필드 P1) |
| `test_runs` | P0 (일부 확장 필드 P1) |
| `test_results` | P0 (일부 확장 필드 P1) |
| `bot_origins` | P0 (일부 확장 필드 P1) |
| `token_wallets` | P0 (일부 확장 필드 P1) |
| `token_lots` | P0 (일부 확장 필드 P1) |
| `token_reservations` | P0 (일부 확장 필드 P1) |
| `token_ledger` | P0 (일부 확장 필드 P1) |
| `question_outcomes` | P0 (일부 확장 필드 P1) |
| `refund_requests` | P0 (일부 확장 필드 P1) |
| `refund_items` | P0 (일부 확장 필드 P1) |
| `refund_attempts` | P0 (일부 확장 필드 P1) |
| `notifications` | P0 (일부 확장 필드 P1) |
| `work_events` | P0 (일부 확장 필드 P1) |
| `answer_cache` | P2 (V2 미생성) |
| `deletion_tombstones` | P3 (V2 미생성) |
| `board_posts` | P0 (설계, 마이그레이션 전 — 이벤트는 P2 확장) |
| `board_comments` | P0 (설계, 마이그레이션 전) |

## 4. 도메인별 테이블 명세 및 상세 ERD

표기: `B` BIGINT, `I` INT, `S(n)` VARCHAR(n), `T` TEXT, `D` DATETIME(6), `J` JSON, `F` BOOLEAN, `H` BINARY(32). 모든 테이블의 `id B PK AUTO_INCREMENT`, `created_at D DEFAULT CURRENT_TIMESTAMP(6)` 공통(복합 PK 명시 테이블은 id 생략). `?`만 NULL 허용, 나머지 NOT NULL. 기본값 명시 없으면 애플리케이션 필수 입력. FK는 기본 RESTRICT, 탈퇴 삭제는 명시적 순서. 상태는 VARCHAR + Java Enum, DB CHECK 적용 검토. UK는 UNIQUE, IX는 INDEX. FK 컬럼 인덱스 필수. 변경 가능한 테이블에는 `updated_at D` 추가(구현: `DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)`로 DB가 자동 갱신, 불변 테이블 8개는 제외 — 부록 B.2). P0 기본, P1/P2 표시 별도.

### 4.1 `members` — ACC

**관련 문서** · [기능명세서 · 2.1 계정](./functional-spec.md#21-계정) · [화면 설계서 · 4. 비회원 및 계정 화면](./screens.md#4-비회원-및-계정-화면)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `issuer` | VARCHAR(255) | N | — | Google 발급자 식별자 |
| `subject` | VARCHAR(255) | N | — | Google 사용자 식별자 |
| `email` | VARCHAR(254) | N | — | email |
| `name` | VARCHAR(100) | Y | — | 이름 |
| `phone` | VARCHAR(32) | Y | — | phone |
| `role` | VARCHAR(16) | N | — | 회원 역할 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `withdrawal_requested_at` | DATETIME(6) | Y | (P1, 물리 필드 제안) | 탈퇴 신청 시각 |
| `withdrawn_at` | DATETIME(6) | Y | (P1, 물리 필드 제안) | 탈퇴 시각 |
| `remaining_token_waiver_at` | DATETIME(6) | Y | (P1, 물리 필드 제안) | 잔여 토큰 포기 시각 |

제약·인덱스: UK(issuer,subject); IX(role,status); ADMIN/CLIENT, 자체 비밀번호 없음

### 4.2 `workspaces` — ACC

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `member_id` | BIGINT | N | FK members | 회원 식별자 |

제약·인덱스: UK(member_id); CLIENT 필수정보 완료 후 생성

### 4.3 `bots` — BOT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `workspace_id` | BIGINT | N | FK workspaces | 워크스페이스 식별자 |
| `public_id` | VARCHAR(64) | N | — | 외부 설치용 공개 식별자 |
| `active_version_id` | BIGINT | Y | FK knowledge_versions | active 버전 식별자 |
| `active_setting_id` | BIGINT | Y | FK bot_settings | active 설정 식별자 |
| `lifecycle` | VARCHAR(32) | N | — | 챗봇 생명주기 |
| `manual_enabled` | BOOLEAN | N | DEFAULT false | 수동 운영 활성 여부 |
| `refund_block` | BOOLEAN | N | DEFAULT false | 최초 환불에 따른 업무 차단 |

제약·인덱스: UK(public_id); IX(workspace_id,lifecycle); 후보 챗봇은 승인 전 미노출

### 4.4 `support_rooms` — CHAT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `workspace_id` | BIGINT | N | FK workspaces | 워크스페이스 식별자 |
| `bot_id` | BIGINT | Y | FK bots | 챗봇 식별자 |
| `type` | VARCHAR(16) | N | — | 업무 또는 이벤트 유형 |
| `status` | VARCHAR(16) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `assigned_admin_id` | BIGINT | Y | FK members | 배정 운영자 식별자 |
| `assigned_at` | DATETIME(6) | Y | — | 배정 시각 |
| `last_admin_action_at` | DATETIME(6) | Y | — | 마지막 운영자 조작 시각 |
| `last_activity_at` | DATETIME(6) | N | — | 마지막 활동 시각 |
| `next_seq` | BIGINT | N | DEFAULT 1 | 다음 순번 |
| `client_visible_read_seq` | BIGINT | N | DEFAULT 0 (P1) | 고객에게 공개되는 담당 운영자 읽음 위치 |
| `operator_visible_read_seq` | BIGINT | N | DEFAULT 0 (P1, 물리 필드 제안) | 운영자에게 공개되는 고객 읽음 위치 |
| `general_open_slot` | INT | Y | (P1, 물리 필드 제안) | 열린 일반 문의방 유일성 슬롯 |

제약·인덱스: UK(bot_id) 제작방에만 bot_id 지정; UK(workspace_id,general_open_slot) 후보: 열린 일반방만 1, 그 외 NULL; IX(assigned_admin_id,status); IX(type,last_activity_at,id); IX(type,status,last_activity_at,id)

last_activity_at은 방 생성 시 created_at, 메시지 저장 트랜잭션에서 서버 시각으로 단조 증가 갱신한다. 읽음·업무 카드 조회는 갱신하지 않는다.

### 4.5 `support_messages` — CHAT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `room_id` | BIGINT | N | FK support_rooms | 상담방 식별자 |
| `sender_id` | BIGINT | N | FK members | 발신자 식별자 |
| `seq` | BIGINT | N | — | 순번 |
| `client_message_id` | VARCHAR(64) | N | — | client message 식별자 |
| `body` | TEXT | N | — | 상담 메시지 본문 |

제약·인덱스: UK(room_id,seq); UK(room_id,sender_id,client_message_id); 수정 삭제 없음

### 4.6 `support_assignments` — CHAT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `room_id` | BIGINT | N | FK support_rooms | 상담방 식별자 |
| `from_admin_id` | BIGINT | Y | FK members | from 운영자 식별자 |
| `to_admin_id` | BIGINT | N | FK members | to 운영자 식별자 |
| `actor_id` | BIGINT | N | FK members | 실행자 식별자 |
| `reason` | VARCHAR(500) | Y | — | 업무 판단 사유 |
| `forced` | BOOLEAN | N | DEFAULT false | 강제 |

제약: forced=true이면 reason 필수.
제약·인덱스: IX(room_id,id); 최초 지정 및 인계 감사

### 4.7 `support_read_states (P1)` — CHAT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `room_id` | BIGINT | N | FK support_rooms | 상담방 식별자 |
| `member_id` | BIGINT | N | FK members | 회원 식별자 |
| `last_read_seq` | BIGINT | N | DEFAULT 0 | 마지막 읽음 순번 |

제약·인덱스: UK(room_id,member_id); 담당자 기준, 단조 증가

### 4.8 `production_jobs` — APP/REP

**관련 문서** · [기능명세서 · 2.2 신청·자료](./functional-spec.md#22-신청자료) · [API 명세서 · 5. 제작·자료·견적 API](api.md#5-제작자료견적-api)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `room_id` | BIGINT | N | FK support_rooms | 상담방 식별자 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `kind` | VARCHAR(16) | N | — | 업무 유형 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `current_submission_id` | BIGINT | Y | FK submissions | current 제출자료 식별자 |
| `candidate_setting_id` | BIGINT | Y | FK bot_settings | candidate 설정 식별자 |
| `current_quote_id` | BIGINT | Y | FK quotes | current 견적 식별자 |
| `paid_payment_id` | BIGINT | Y | FK payments | 결제 결제 식별자 |
| `resume_status` | VARCHAR(32) | Y | — | resume status |
| `impossible_round` | INT | N | DEFAULT 0 | impossible round |
| `open_slot` | INT | Y | — | 진행 작업 유일성 슬롯 |

제약·인덱스: UK(bot_id,open_slot); 진행 중 1, 종료 NULL; IX(status,created_at)

### 4.9 `submissions` — APP

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `job_id` | BIGINT | N | FK production_jobs | 제작작업 식별자 |
| `version` | INT | N | — | 버전 |
| `object_key` | VARCHAR(512) | N | — | 비공개 저장소 객체 키 |
| `filename` | VARCHAR(255) | N | — | 파일명 |
| `size_bytes` | BIGINT | N | — | 크기 바이트 |
| `page_count` | INT | N | — | 페이지 개수 |
| `sha256` | BINARY(32) | N | — | PDF SHA-256 해시 |
| `site_name` | VARCHAR(200) | N | — | 사이트 이름 |
| `contact_text` | VARCHAR(500) | Y | — | 공식 문의처 텍스트 |
| `contact_url` | VARCHAR(2048) | Y | — | 공식 문의처 HTTP/HTTPS 절대 URL |
| `submitted_by` | BIGINT | N | FK members | submitted by |
| `question_revision` | INT | N | DEFAULT 0 | 테스트 질문 변경 버전 |

제약·인덱스: 문의처 둘 중 하나 이상 필수; UK(job_id,version); UK(object_key); PDF 20MB/100쪽, 원본 S3

### 4.10 `test_questions` — APP/GEN

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `submission_id` | BIGINT | N | FK submissions | 제출자료 식별자 |
| `text` | TEXT | N | — | 테스트 질문 문장 |
| `author_id` | BIGINT | N | FK members | 작성자 식별자 |
| `kind` | VARCHAR(16) | N | — | 업무 유형 |
| `enabled` | BOOLEAN | N | DEFAULT true | 활성 |
| `expected_pages` | JSON | Y | — | 기대 근거 페이지 목록(1부터 시작) |

제약·인덱스: IX(submission_id,enabled); 검수 변경 이력은 업무 이벤트 및 테스트 스냅샷

### 4.11 `quotes` — QUO

**관련 문서** · [기능명세서 · 2.3 견적](./functional-spec.md#23-견적) · [API 명세서 · 5. 제작·자료·견적 API](api.md#5-제작자료견적-api)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `job_id` | BIGINT | N | FK production_jobs | 제작작업 식별자 |
| `submission_id` | BIGINT | N | FK submissions | 제출자료 식별자 |
| `version` | INT | N | — | 버전 |
| `amount` | BIGINT | N | — | 금액(KRW 정수) |
| `reason` | TEXT | N | — | 업무 판단 사유 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `expires_at` | DATETIME(6) | N | — | 만료 시각 |
| `agreed_at` | DATETIME(6) | Y | — | 동의 시각 |
| `agreed_by` | BIGINT | Y | FK members | 동의 by |
| `author_id` | BIGINT | N | FK members | 작성자 식별자 |

제약·인덱스: UK(job_id,version); CHECK(amount>0); 동의 버전 고정

### 4.12 `payment_orders` — PAY

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `quote_id` | BIGINT | Y | FK quotes | 견적 식별자 |
| `kind` | VARCHAR(16) | N | — | 업무 유형 |
| `amount` | BIGINT | N | — | 금액(KRW 정수) |
| `currency` | VARCHAR(3) | N | DEFAULT KRW | 통화 |
| `pg_payment_id` | VARCHAR(128) | N | — | pg 결제 식별자 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `expires_at` | DATETIME(6) | N | — | 만료 시각 |
| `pending_slot` | INT | Y | — | 미확정 주문 슬롯 |
| `approval_committed_at` | DATETIME(6) | Y | (서버 승인 처리 확정 시각, 물리 설계 후보) | 서버 승인 확정 시각 |
| `token_quantity` | INT | Y | — | 토큰 수량 |
| `product_name` | VARCHAR(200) | N | — | 상품 이름 |

제약·인덱스: UK(pg_payment_id); UK(quote_id,pending_slot); 미확정 1, 종료 NULL; 토큰 상품 스냅샷. LATE_PAID는 별도 차단 조건으로 조회하며 기존 진행 슬롯과 충돌해 결제 기록이 유실되지 않도록 한다. 동일 작업은 job/quote 연결, 충전은 bot_id와 kind로 식별. bot/job 잠금 아래 주문 생성과 늦은 결제 기록을 직렬화하고 미환불 LATE_PAID 존재 시 신규 주문 거절. 추가 유일 제약 및 인덱스는 기술 검증 후 확정.

### 4.13 `payments` — PAY

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `order_id` | BIGINT | N | FK payment_orders | 주문 식별자 |
| `pg_transaction_id` | VARCHAR(128) | Y | — | pg 거래 식별자 |
| `amount` | BIGINT | N | — | 금액(KRW 정수) |
| `refunded_amount` | BIGINT | N | DEFAULT 0 | refunded amount |
| `paid_at` | DATETIME(6) | N | — | 결제 시각 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |

제약·인덱스: UK(order_id); UK(pg_transaction_id); CHECK(0<=refunded_amount<=amount) 개별 AND 조건으로 구현

### 4.14 `pg_events` — PAY

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `order_id` | BIGINT | N | FK payment_orders | 주문 식별자 |
| `provider_event_key` | VARCHAR(200) | N | — | 제공자 이벤트 key |
| `event_type` | VARCHAR(64) | N | — | 이벤트 type |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `received_at` | DATETIME(6) | N | — | 수신 시각 |
| `processed_at` | DATETIME(6) | Y | — | 처리 시각 |

제약·인덱스: UK(provider_event_key); 미확정 주문도 기록; 민감 원문 미저장

### 4.15 `knowledge_versions` — GEN

**관련 문서** · [기능명세서 · 2.5 RAG 생성·검수](./functional-spec.md#25-rag-생성검수) · [시스템 아키텍처 · 7. RAG 시스템 구조](./architecture.md#7-rag-시스템-구조) · [보안 정책 · 8. PDF 및 RAG 보안](./security-policy.md#8-pdf-및-rag-보안)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `submission_id` | BIGINT | N | FK submissions | 제출자료 식별자 |
| `version` | INT | N | — | 버전 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `embedding_model` | VARCHAR(100) | N | — | embedding 모델 |
| `dimension` | INT | N | — | 차원 |
| `chunk_config` | JSON | N | — | 청크 설정 |
| `failed_pages` | INT | N | DEFAULT 0 | 실패 pages |

제약·인덱스: UK(bot_id,version); 활성 포인터는 bots에서 관리

### 4.16 `generation_runs` — GEN

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `job_id` | BIGINT | N | FK production_jobs | 제작작업 식별자 |
| `knowledge_version_id` | BIGINT | N | FK knowledge_versions | 지식 버전 식별자 |
| `attempt` | INT | N | — | 시도 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `started_at` | DATETIME(6) | Y | — | 시작 시각 |
| `ended_at` | DATETIME(6) | Y | — | 종료 시각 |
| `error_code` | VARCHAR(64) | Y | — | 오류 코드 |
| `running_slot` | INT | Y | — | 실행 중복 방지 슬롯 |

제약·인덱스: UK(job_id,attempt); UK(job_id,running_slot); 실행 대기/중 1, 종료 NULL

### 4.17 `chunks` — GEN

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `knowledge_version_id` | BIGINT | N | FK knowledge_versions | 지식 버전 식별자 |
| `ordinal` | INT | N | — | 순서 |
| `page_start` | INT | N | — | 페이지 start |
| `page_end` | INT | N | — | 페이지 end |
| `heading_path` | TEXT | N | — | 제목 경로 |
| `content` | TEXT | N | — | 검색 청크 본문 |
| `embedding` | BLOB | N | — | 청크 임베딩 벡터 |

제약·인덱스: UK(knowledge_version_id,ordinal); FULLTEXT(content) WITH PARSER ngram; 버전 필터 강제

> 검색 인덱스 개선(P2, 2026-12-15 설계, [F-OPS-008](./functional-spec.md#f-ops-008-검색-인덱스-개선-p2)): 키워드 검색에 제목 경로(`heading_path`)를 포함하는 안이 채택되면 FULLTEXT 대상을 늘리는 새 Flyway 버전을 추가한다(적용된 V2는 고치지 않음). 새 테이블은 없다. 위 컬럼 정의는 구현 때 갱신한다.

### 4.18 `bot_settings` — BOT/GEN

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `revision` | INT | N | — | 개정 |
| `bot_name` | VARCHAR(100) | N | — | 챗봇 이름 |
| `site_name` | VARCHAR(200) | N | — | 사이트 이름 |
| `contact_text` | VARCHAR(500) | Y | — | 공식 문의처 텍스트 |
| `contact_url` | VARCHAR(2048) | Y | — | 공식 문의처 HTTP/HTTPS 절대 URL |
| `welcome` | TEXT | N | — | 환영문구 |
| `color` | VARCHAR(16) | N | — | 색상 |
| `retrieval_config` | JSON | N | — | 검색 설정 |

제약·인덱스: 문의처 둘 중 하나 이상 필수; UK(bot_id,revision); 불변 설정 스냅샷

### 4.19 `test_runs` — GEN

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `knowledge_version_id` | BIGINT | N | FK knowledge_versions | 지식 버전 식별자 |
| `setting_id` | BIGINT | N | FK bot_settings | 설정 식별자 |
| `job_id` | BIGINT | N | FK production_jobs | 제작작업 식별자 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `question_revision` | INT | N | — | 테스트 질문 변경 버전 |
| `question_set_snapshot` | JSON | N | — | 실행 시점 질문 집합 |
| `running_slot` | INT | Y | — | 실행 중복 방지 슬롯 |
| `passed` | BOOLEAN | Y | — | 품질 통과 여부 |
| `customer_total` | INT | N | — | 고객 전체 |
| `customer_pass` | INT | N | — | 고객 통과 |
| `outside_pass` | INT | N | — | 범위밖 통과 |
| `failed_pages` | INT | N | — | 실패 pages |
| `total_pages` | INT | N | — | 전체 pages |

제약·인덱스: UK(job_id,running_slot); QUEUED/RUNNING=1, 종료=NULL; IX(job_id,id); 승인 시 최신 후보 및 설정과 일치 확인

### 4.20 `test_results` — GEN

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `test_run_id` | BIGINT | N | FK test_runs | 테스트 실행 식별자 |
| `question_id` | BIGINT | N | FK test_questions | 질문 식별자 |
| `question_snapshot` | TEXT | N | — | 질문 스냅샷 |
| `reason_code` | VARCHAR(64) | N | — | reason 코드 |
| `expected_pages_snapshot` | JSON | Y | — | expected pages 스냅샷 |
| `kind` | VARCHAR(16) | N | — | 업무 유형 |
| `passed` | BOOLEAN | N | — | 품질 통과 여부 |
| `evidence` | JSON | Y | — | 검색 청크 및 페이지 근거 |

제약·인덱스: IX(test_run_id); 고객 및 운영자 지정 범위 밖 테스트 질문, 방문자 원문 아님

### 4.21 `bot_origins` — BOT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `origin` | VARCHAR(512) | N | — | 출처 |

제약·인덱스: UK(bot_id,origin); 정규화 scheme/host/port 정확 일치

### 4.22 `token_wallets` — TOK

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `available` | BIGINT | N | DEFAULT 0 | 미사용·미예약 수량(잠금분 포함) |
| `reserved` | BIGINT | N | DEFAULT 0 | 예약 수량 |
| `low_notified` | BOOLEAN | N | DEFAULT false | low notified |
| `zero_notified` | BOOLEAN | N | DEFAULT false | zero notified |

제약·인덱스: UK(bot_id); CHECK(available>=0 AND reserved>=0)

### 4.23 `token_lots` — TOK

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `wallet_id` | BIGINT | N | FK token_wallets | 지갑 식별자 |
| `payment_id` | BIGINT | Y | FK payments | 결제 식별자 |
| `kind` | VARCHAR(16) | N | — | 업무 유형 |
| `initial_qty` | INT | N | — | 최초 수량 |
| `available` | INT | N | — | 미사용·미예약 수량(잠금분 포함) |
| `reserved` | INT | N | DEFAULT 0 | 예약 수량 |
| `used` | INT | N | DEFAULT 0 | 확정 사용 수량 |
| `recovered` | INT | N | DEFAULT 0 | 회수 수량 |
| `refund_locked` | BOOLEAN | N | DEFAULT false | 환불 locked |
| `grant_key` | VARCHAR(100) | N | — | 지급 중복 방지 키 |

제약·인덱스: UK(payment_id); UK(grant_key); IX(wallet_id,kind,created_at,id); 수량 합 보존

### 4.24 `token_reservations` — TOK

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `lot_id` | BIGINT | N | FK token_lots | 토큰지급건 식별자 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `request_key` | VARCHAR(64) | N | — | 업무별 중복 방지 키 |
| `knowledge_version_id` | BIGINT | N | FK knowledge_versions | 지식 버전 식별자 |
| `setting_id` | BIGINT | N | FK bot_settings | 설정 식별자 |
| `status` | VARCHAR(16) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `expires_at` | DATETIME(6) | N | — | 만료 시각 |
| `settled_at` | DATETIME(6) | Y | — | 정산 시각 |

제약·인덱스: UK(bot_id,request_key); IX(status,expires_at); 1개 예약

### 4.25 `token_ledger` — TOK

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `wallet_id` | BIGINT | N | FK token_wallets | 지갑 식별자 |
| `lot_id` | BIGINT | N | FK token_lots | 토큰지급건 식별자 |
| `reservation_id` | BIGINT | Y | FK token_reservations | 예약 식별자 |
| `kind` | VARCHAR(32) | N | — | 업무 유형 |
| `delta_available` | INT | N | — | 변동 가용 |
| `delta_reserved` | INT | N | — | 변동 예약 |
| `event_key` | VARCHAR(160) | N | — | 이벤트 중복 방지 키 |

제약·인덱스: UK(event_key); IX(wallet_id,id); 불변 원장

### 4.26 `question_outcomes` — STAT

**관련 문서** · [기능명세서 · 2.12 통계](./functional-spec.md#212-통계) · [상세설계서 · 13. 알림 및 통계](./detailed-design.md#13-알림-및-통계)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `request_key` | VARCHAR(64) | N | — | 업무별 중복 방지 키 |
| `outcome` | VARCHAR(32) | N | — | outcome |
| `knowledge_version_id` | BIGINT | Y | FK knowledge_versions | 지식 버전 식별자 |
| `setting_id` | BIGINT | Y | FK bot_settings | 설정 식별자 |
| `finished_at` | DATETIME(6) | N | — | 완료 시각 |

제약·인덱스: UK(bot_id,request_key); IX(bot_id,finished_at,outcome); 원문 없음

### 4.27 `refund_requests` — REF

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `job_id` | BIGINT | Y | FK production_jobs | 제작작업 식별자 |
| `requester_id` | BIGINT | Y | FK members | 신청자 식별자 |
| `approver_id` | BIGINT | Y | FK members | 승인자 식별자 |
| `kind` | VARCHAR(32) | N | — | 업무 유형 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `reason` | TEXT | N | — | 업무 판단 사유 |
| `auto_created` | BOOLEAN | N | DEFAULT false | auto created |
| `approved_at` | DATETIME(6) | Y | — | 승인 시각 |
| `pg_started_at` | DATETIME(6) | Y | (최초 실행 선점 커밋 시 기록, 이후 불변; NULL이면 자동 판정 철회 가능 조건 중 하나) | 최초 PG 실행 선점 확정 시각 |
| `request_key` | VARCHAR(128) | N | — | 업무별 중복 방지 키 |

제약·인덱스: UK(request_key); IX(bot_id,status); 자동 제작 불가 중복 방지. LATE_PAYMENT는 payment ID 기반 고정 키, requester_id NULL(시스템), approver_id는 승인한 활성 운영자, 승인 시각 기록; 반려·고객 취소 불가.

### 4.28 `refund_items` — REF

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `refund_id` | BIGINT | N | FK refund_requests | 환불 식별자 |
| `payment_id` | BIGINT | N | FK payments | 결제 식별자 |
| `lot_id` | BIGINT | Y | FK token_lots | 토큰지급건 식별자 |
| `amount` | BIGINT | N | — | 금액(KRW 정수) |
| `quantity` | INT | Y | — | 수량 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `execution_key` | VARCHAR(128) | N | — | 환불 실행 식별 키 |

제약·인덱스: UK(refund_id,payment_id); UK(execution_key); 금액·수량 스냅샷

### 4.29 `refund_attempts` — REF

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `item_id` | BIGINT | N | FK refund_items | 항목 식별자 |
| `attempt` | INT | N | — | 시도 |
| `pg_cancel_id` | VARCHAR(128) | Y | — | pg 취소 식별자 |
| `status` | VARCHAR(32) | N | — | 업무 처리 상태(상태 코드 표 참조) |
| `error_code` | VARCHAR(64) | Y | — | 오류 코드 |
| `completed_at` | DATETIME(6) | Y | — | completed 시각 |

제약·인덱스: UK(item_id,attempt); UK(pg_cancel_id); 불명확 재호출 금지

### 4.30 `notifications` — NOT

**관련 문서** · [기능명세서 · 2.11 알림](./functional-spec.md#211-알림) · [상세설계서 · 13. 알림 및 통계](./detailed-design.md#13-알림-및-통계)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `member_id` | BIGINT | N | FK members | 회원 식별자 |
| `event_key` | VARCHAR(160) | N | — | 이벤트 중복 방지 키 |
| `type` | VARCHAR(64) | N | — | 업무 또는 이벤트 유형 |
| `target_type` | VARCHAR(32) | N | — | 대상 type |
| `target_id` | BIGINT | N | — | 대상 식별자 |
| `read_at` | DATETIME(6) | Y | (P0 목록 열람 확인, P1 개별/전체 읽음) | 읽음 시각 |
| `summary` | VARCHAR(500) | N | — | 요약 |

제약·인덱스: UK(member_id,event_key); IX(member_id,read_at,id)

### 4.31 `work_events` — APP/CHAT

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `job_id` | BIGINT | N | FK production_jobs | 제작작업 식별자 |
| `actor_id` | BIGINT | Y | FK members | 실행자 식별자 |
| `type` | VARCHAR(64) | N | — | 업무 또는 이벤트 유형 |
| `from_status` | VARCHAR(32) | Y | — | from status |
| `to_status` | VARCHAR(32) | Y | — | to status |
| `reason` | TEXT | Y | — | 업무 판단 사유 |
| `event_key` | VARCHAR(160) | N | — | 이벤트 중복 방지 키 |
| `detail` | JSON | Y | — | 이벤트별 대상 식별자 및 업무 이벤트 세부 정보. 공개 API에서는 허용된 개별 필드만 제공 |

제약·인덱스: UK(event_key); IX(job_id,id); 업무 카드 이력, 비밀·방문자 원문 제외

#### 업무 카드 이력 유형

| `type` 저장값 | 기록 시점 | 관련 이슈 |
| --- | --- | --- |
| `SUBMISSION_REQUESTED` | 운영자의 최초 자료 제출 요청 성공 | #34 |
| `SUBMISSION_RECEIVED` | 고객의 자료 제출 또는 재제출 성공 | #34 |
| `REVISION_REQUESTED` | 운영자의 자료 보완 요청 성공 | #34 |
| `JOB_CANCELED` | 결제 전 신청 취소 성공 | #34 |
| `QUOTE_REGISTERED` | 검토한 제출본에 대한 견적 등록 성공 | #37 |
| `QUOTE_AGREED` | 고객의 견적 동의 성공 | #37 |
| `QUOTE_EXPIRED` | 견적 만료 상태 반영 성공 | #37 |
| `PAYMENT_CONFIRMED` | 제작 결제 확정 성공 | #38 |
| `JOB_IMPOSSIBLE` | 운영자의 제작 불가 판정 성공 (판정 회차마다) | #80 |
| `JOB_IMPOSSIBLE_WITHDRAWN` | 제작 불가 판정 철회 성공 (판정 회차마다) | #80 |

> 구현 현황(#281·#80, 2026-12-27 대조): 위 10종은 `WorkEvent` 정적 생성 메서드에서 기록하고 `WorkEventQueryService.CARD_EVENT_TYPES`에서 공개 조회 대상으로 관리한다. `JOB_APPLIED`와 `JOB_COMPLETED`는 내부 업무 이력으로 저장하며 현재 업무 카드 공개 조회 범위에 포함하지 않는다.

#### 이벤트별 키 및 대상 식별자 저장 규칙

| `type` | `event_key` 형식 | `detail` 대상 식별자 |
|---|---|---|
| `SUBMISSION_REQUESTED` | `SUBMISSION_REQUESTED:job:{jobId}` | 없음 |
| `SUBMISSION_RECEIVED` | `SUBMISSION_RECEIVED:submission:{submissionId}` | `submissionId` |
| `REVISION_REQUESTED` | `REVISION_REQUESTED:submission:{submissionId}` | `submissionId` |
| `JOB_CANCELED` | `JOB_CANCELED:job:{jobId}` | 없음 |
| `QUOTE_REGISTERED` | `QUOTE_REGISTERED:quote:{quoteId}` | `quoteId` |
| `QUOTE_AGREED` | `QUOTE_AGREED:quote:{quoteId}` | `quoteId` |
| `QUOTE_EXPIRED` | `QUOTE_EXPIRED:quote:{quoteId}` | `quoteId` |
| `PAYMENT_CONFIRMED` | `PAYMENT_CONFIRMED:payment:{paymentId}` | `paymentId` |
| `JOB_IMPOSSIBLE` | `JOB_IMPOSSIBLE:job:{jobId}:round:{회차}` | 없음 |
| `JOB_IMPOSSIBLE_WITHDRAWN` | `JOB_IMPOSSIBLE_WITHDRAWN:job:{jobId}:round:{회차}` | 없음 |
| `JOB_APPLIED` (내부) | `job-applied:{jobId}` | 없음 |
| `JOB_COMPLETED` (내부) | `JOB_COMPLETED:job:{jobId}` | 승인한 지식 버전·테스트 ID와 시각 |

- `event_key` 유일 제약으로 동일 이벤트의 중복 저장을 방지한다. 별개의 재제출은 서로 다른 제출본 ID로 구분한다.
- 신규 이력의 대상 식별자는 기존 `detail` JSON 컬럼에 문자열로 저장한다. 대상 식별자가 없는 이벤트는 기존 nullable 규칙을 적용한다.
- 이전 이력은 `event_key`에서 대상 식별자를 확인하여 조회할 수 있다.
- 제출본과 견적은 각각의 `job_id`로 소속 제작 작업을 검증한다.
- 결제는 `payments.order_id → payment_orders.quote_id → quotes.job_id` 관계를 통해 소속 제작 작업을 검증한다.
- 이벤트 발생 당시의 대상을 보존한다.
- 내부 `event_key` 및 `detail` 전체 값의 API 공개 범위는 API-08-04 응답 계약을 따른다.
- 신규 테이블, 컬럼, 외래 키 및 인덱스 추가 없이 기존 스키마를 사용한다.


- 업무 상태 변경과 이력 저장은 동일 트랜잭션에서 처리합니다.
- 제출과 재제출은 `SUBMISSION_RECEIVED`로 기록하고, 제출본 버전은 `submissions`에서 관리합니다.
- `REVIEWING`은 업무 상태로 관리합니다. 초기 카드 이력에서는 검토 시작과 완료를 별도 `type`으로 기록하지 않습니다.
- `REVISION_REQUESTED.reason`에는 보완 요청 시 입력한 고객 안내 문구를 저장합니다. 고객에게 공개하는 사유와 내부 검토 메모를 구분합니다.
- `from_status`와 `to_status`는 nullable을 유지합니다. 값이 없으면 업무 카드 이력 API는 해당 항목을 `null`로 반환합니다.
- `WORK_CHANGED`는 REST 재조회를 알리는 STOMP 이벤트이며, `work_events.type`과 별도의 계약으로 관리합니다.

### 4.32 `answer_cache (P2)` — CACHE

**관련 문서** · [기능명세서 · 2.13 캐시](./functional-spec.md#213-캐시) · [상세설계서 · 12. 위젯·PDF 교체·캐시](./detailed-design.md#12-위젯pdf-교체캐시)

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `bot_id` | BIGINT | N | FK bots | 챗봇 식별자 |
| `knowledge_version_id` | BIGINT | N | FK knowledge_versions | 지식 버전 식별자 |
| `setting_id` | BIGINT | N | FK bot_settings | 설정 식별자 |
| `question_hash` | BINARY(32) | N | — | 정규화 질문 해시 |
| `answer` | TEXT | N | — | 제한적 캐시 답변 |
| `expires_at` | DATETIME(6) | N | — | 만료 시각 |

제약·인덱스: UK(bot_id,knowledge_version_id,setting_id,question_hash); IX(expires_at); 개인정보 가능 답변 제외

### 4.33 `deletion_tombstones (P3)` — OPS

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `subject_digest` | BINARY(32) | N | — | subject 다이제스트 |
| `deleted_at` | DATETIME(6) | N | — | 삭제 시각 |
| `expires_at` | DATETIME(6) | N | — | 만료 시각 |

제약·인덱스: UK(subject_digest); 백업 복원 재삭제용, 별도 보호 저장소 복제 필요

### 4.34 도메인별 상세 ERD

```mermaid
erDiagram
 SUPPORT_ROOMS ||--o{ SUPPORT_MESSAGES : ordered
 SUPPORT_ROOMS ||--o{ SUPPORT_ASSIGNMENTS : assigned
 SUPPORT_ROOMS ||--o{ SUPPORT_READ_STATES : cursor
 SUPPORT_ROOMS ||--o{ PRODUCTION_JOBS : reused
 PRODUCTION_JOBS ||--o{ WORK_EVENTS : history
 PRODUCTION_JOBS ||--o{ SUBMISSIONS : versions
 SUBMISSIONS ||--o{ QUOTES : priced
 QUOTES o|--o{ PAYMENT_ORDERS : attempts
```

```mermaid
erDiagram
 BOTS ||--o{ KNOWLEDGE_VERSIONS : candidates
 BOTS ||--o{ BOT_SETTINGS : snapshots
 KNOWLEDGE_VERSIONS ||--o{ CHUNKS : indexes
 KNOWLEDGE_VERSIONS ||--o{ TEST_RUNS : validated
 BOT_SETTINGS ||--o{ TEST_RUNS : tested
 TEST_RUNS ||--o{ TEST_RESULTS : results
 PRODUCTION_JOBS ||--o{ GENERATION_RUNS : attempts
```

```mermaid
erDiagram
 PAYMENT_ORDERS ||--o| PAYMENTS : confirmed
 PAYMENTS o|--o| TOKEN_LOTS : credit
 TOKEN_WALLETS ||--o{ TOKEN_LOTS : balance
 TOKEN_LOTS ||--o{ TOKEN_RESERVATIONS : hold
 TOKEN_LOTS ||--o{ TOKEN_LEDGER : audit
 REFUND_REQUESTS ||--o{ REFUND_ITEMS : settlement
 REFUND_ITEMS ||--o{ REFUND_ATTEMPTS : retry
 PAYMENTS ||--o{ REFUND_ITEMS : original
```

### 4.35 게시판 설계

**관련 문서** · [기능명세서 · 2.15 게시판](./functional-spec.md#215-게시판) · [업무 규칙 · 2.17 게시판](./business-rules.md#217-게시판) · [API 명세서 · 부록 C. 게시판 API](./api.md#부록-c-게시판-api-설계-2026-12-15) · [화면설계서](./screens.md) C18·O16·O17

> 2026-12-15 추가 설계 → **구현 완료(#226, `V3__board.sql`, 2026-12-27 대조).** 공지는 P0, 이벤트는 P2(분류 값만 있고 기능은 없음)이다. 컬럼명·자료형·NULL은 아래 표와 같다.

#### `board_posts` — BRD

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `updated_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) | 수정 시각 |
| `category` | VARCHAR(20) | N | DEFAULT 'NOTICE' | 분류 `NOTICE`(공지, P0) · `EVENT`(이벤트, P2) |
| `title` | VARCHAR(100) | N | — | 제목 |
| `content` | TEXT | N | 5,000자 이하는 애플리케이션 검증 | 본문(일반 텍스트) |
| `comments_enabled` | BOOLEAN | N | DEFAULT TRUE | 댓글 허용 여부 (공지·이벤트 공통) |
| `status` | VARCHAR(20) | N | DEFAULT 'PUBLISHED' | `PUBLISHED` · `DELETED` |
| `author_id` | BIGINT | N | FK members | 작성 운영자 |
| `deleted_at` | DATETIME(6) | Y | — | 삭제(소프트) 시각 |

제약·인덱스: `ix_board_posts_category_status_id`(category,status,id) — 목록 `WHERE category=? AND status='PUBLISHED' ORDER BY id DESC` 번호 페이지(10건); `ix_board_posts_author_id`(author_id). 설계에 있던 `category`·`status` CHECK 제약은 V2 공통 규칙(상태·분류는 Java Enum으로 검사)에 맞춰 넣지 않았다

#### `board_comments` — BRD

| 컬럼 | 자료형 | NULL | 제약·비고 | 설명 |
|---|---|---|---|---|
| `id` | BIGINT | N | PK AUTO_INCREMENT | 행 식별자 |
| `created_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) | 생성 시각 |
| `updated_at` | DATETIME(6) | N | DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) | 수정 시각 |
| `post_id` | BIGINT | N | FK board_posts | 게시글 |
| `author_id` | BIGINT | N | FK members | 작성자(클라이언트·운영자) |
| `content` | VARCHAR(500) | N | — | 댓글 본문(일반 텍스트) |
| `status` | VARCHAR(20) | N | DEFAULT 'VISIBLE' | `VISIBLE` · `DELETED` |
| `deleted_at` | DATETIME(6) | Y | — | 삭제(소프트) 시각 |

제약·인덱스: `ix_board_comments_post_id_status_id`(post_id,status,id) — 댓글 목록 `WHERE post_id=? AND status='VISIBLE' ORDER BY id` 커서 페이지(30건); `ix_board_comments_author_id`(author_id). `status` CHECK 제약은 같은 이유로 넣지 않았다

```mermaid
erDiagram
 MEMBERS ||--o{ BOARD_POSTS : author_id
 BOARD_POSTS ||--o{ BOARD_COMMENTS : post_id
 MEMBERS ||--o{ BOARD_COMMENTS : author_id
```

설계 메모:
- 회원 행은 삭제하지 않고 상태만 바꾸므로 FK는 기본 RESTRICT를 따른다. 글·댓글은 삭제 대신 상태를 `DELETED`로 바꾼다(소프트 삭제).
- 댓글 허용 여부(`comments_enabled`)는 P0부터 컬럼에 포함한다. 비허용이어도 기존 댓글은 남고 읽을 수 있다.
- **P2 이벤트 확장 가능성:** 이벤트 기간(시작·종료), 토큰 보상 종류·수량, 당첨자 기록 등을 위해 `board_posts`에 컬럼을 더하거나 별도 테이블(예: 당첨 기록)을 만들 수 있다. 분류는 VARCHAR이고 CHECK 제약이 없어 값 추가에 DDL이 필요 없다. 토큰 지급은 토큰 모듈의 지급 계약을 거치며 이 테이블은 토큰 원장을 직접 바꾸지 않는다.
- 조회 범위·권한은 [보안 정책 2장](./security-policy.md#2-역할-및-접근-권한)을 따른다.

## 5. 상태 코드 (물리 코드 제안)

**관련 문서** · [PRD · 2.2 챗봇 제작 흐름](./prd.md#22-챗봇-제작-흐름) · [업무 규칙 · 4. 상태 전이 설계 (논리 상태)](./business-rules.md#4-상태-전이-설계-논리-상태) · [화면 설계서 · 10. 상태별 버튼 및 접근 제한](./screens.md#10-상태별-버튼-및-접근-제한)

| 대상 | 코드 |
|---|---|
| 회원 | PROFILE_REQUIRED, ACTIVE, DISABLED, WITHDRAWAL_REQUESTED, WITHDRAWN |
| 상담방 | OPEN, CLOSED (일반 문의만 CLOSED) |
| 제작 | CONSULTING, SUBMISSION_REQUIRED, REVIEWING, REVISION_REQUIRED, QUOTED, QUOTE_EXPIRED, PAID, GENERATING, TESTING, GENERATION_FAILED, TEST_FAILED, INSPECTION, PAID_REVISION_REVIEW, COMPLETED, CANCELED, IMPOSSIBLE, REFUNDING, REFUNDED |
| 견적 | OFFERED, AGREED, EXPIRED, INVALIDATED, PAID |
| 주문 | CREATED, PENDING, UNKNOWN, PAID, FAILED, EXPIRED, LATE_PAID, LATE_REFUNDED |
| 결제 | PAID, PARTIALLY_REFUNDED, REFUNDED |
| 생성 | QUEUED, RUNNING, SUCCEEDED, FAILED |
| 테스트 실행 | QUEUED, RUNNING, SUCCEEDED, FAILED |
| PG 이벤트 | RECEIVED, PROCESSING, PROCESSED, FAILED |
| 지식 | BUILDING, READY, FAILED, RETIRED |
| 챗봇 lifecycle | PROVISIONING, ISSUED, REVOKED(최초 환불 완료), WITHDRAWN(회원 탈퇴 완료, #70) |
| 예약 | RESERVED, CONFIRMED, RETURNED |
| 환불 신청 | REQUESTED, APPROVED, PROCESSING, UNKNOWN, PARTIAL, FAILED, COMPLETED, REJECTED, CANCELED, WITHDRAWN |
| 환불 항목/시도 | READY, PROCESSING, UNKNOWN, FAILED, SUCCEEDED |
| 질문 결과 | ANSWERED, FALLBACK, INSUFFICIENT_TOKEN, ERROR |
| 게시글 | PUBLISHED, DELETED (분류 NOTICE, EVENT) |
| 댓글 | VISIBLE, DELETED |

상태 전이는 업무규칙 ST-01~09가 기준. 표시 상태는 조합 계산, 결제 대기와 견적 동의는 견적/주문 상태에서 도출. 토큰 부족은 지갑에서 계산, 수동 비활성과 환불 차단을 별도 유지. 최초 승인 후 교체 진행 상태와 기존 운영 상태는 독립. 미확정 결제는 시간만으로 FAILED/EXPIRED 처리하지 않는다.

> 구현 현황(2026-12-27 대조): 주문의 `UNKNOWN`·`LATE_PAID`·`LATE_REFUNDED`는 코드값만 정해져 있고 현재 코드가 저장하지 않는다. 결과를 모르는 주문은 `PENDING`으로 남는다(지연 결제·자동 대조는 #75).

## 6. 데이터 무결성 및 제약조건

FK RESTRICT 기본, 명시적 삭제. 업무별 UK와 행 잠금 유지. CHECK는 V2에서 실제 적용했다(금액 양수·환불액 범위·지갑 음수 금지·슬롯 값 1·문의처 둘 중 하나·강제 인계 사유 등, 부록 B.3). 상태 컬럼에는 DB CHECK를 두지 않고 Java Enum으로만 검증한다. 동일 소유자·버전 교차 FK는 서비스 검증 필수.

## 7. 트랜잭션과 동시성

**관련 문서** · [시스템 아키텍처 · 9. 동시성 및 데이터 무결성](./architecture.md#9-동시성-및-데이터-무결성) · [상세설계서 · 16. 트랜잭션 및 잠금 순서](./detailed-design.md#16-트랜잭션-및-잠금-순서) · [개발 컨벤션 · 4. 백엔드 개발 규칙](./conventions.md#4-백엔드-개발-규칙)

공통 락 순서 제안: workspace(탈퇴/생성 시) → bot → support_room → production_job → quote → payment_order → payment → refund_request → refund_item → wallet → lot(id 오름차순) → reservation. 필요한 행만 잠그고 역순 획득 금지. 상담 메시지만 처리할 때는 room만 잠그며 bot/job 추가 접근이 필요한 업무는 처음부터 순서를 준수한다. 외부 PG/AI/S3 호출 중 락 금지. 데드락은 짧은 제한 재시도 및 멱등키 재사용. MySQL 통합 테스트 필수.

### 7.1 최초 상담 담당자 / 인계

**관련 문서** · [기능명세서 · 2.10 상담](./functional-spec.md#210-상담) · [보안 정책 · 7. 상담 WebSocket/STOMP](./security-policy.md#7-상담-websocketstomp)

1. 인증·방 접근 검증, room SELECT FOR UPDATE.
2. 일반 문의 CLOSED이면 거절. 담당자 NULL이면 최초 성공 조작과 동일 트랜잭션에서 ADMIN ID 지정 및 이력 삽입. 기존 담당자가 다르면 409 후보(상세 API에서 확정).
3. 메시지 seq 할당 및 저장 또는 유효 업무 상태 변경. 실패하면 담당 지정도 롤백. 동일 client_message_id 재전송은 기존 결과 반환(인계 이후 신규 변경 권한은 재검증).
4. 커밋 이후 STOMP 담당 변경 및 메시지 이벤트 발행. 재연결 시 REST 상태/누락 seq 복구. 비담당 구독은 허용, SEND와 업무 REST는 거절.
5. 인계는 현재 담당자만, 대상 활성 ADMIN 검증, 동일 room 락, 이력 기록. 일반 문의 종료 역시 담당자만. 제작 종료는 방을 닫지 않는다.
6. 읽음은 참여자별 last_read_seq를 GREATEST로 갱신. 클라이언트 공개 커서는 담당자 읽음 시 GREATEST(client_visible_read_seq,last_read_seq)로 갱신한다. 인계 시 기존 공개 커서를 유지하고 신규 담당자의 개인 커서는 별도로 관리한다.

### 7.2 견적 및 결제

**관련 문서** · [기능명세서 · 2.4 결제](./functional-spec.md#24-결제) · [상세설계서 · 6. 결제 및 PG 연동](./detailed-design.md#6-결제-및-pg-연동) · [시스템 아키텍처 · 6.1 제작 및 결제](./architecture.md#61-제작-및-결제)

유효 견적 동의 및 7일 이내 주문 생성, 주문 expires_at=시작+30분. 작업/견적 락으로 최신 여부 및 진행 주문 검증. PG 콜백·웹훅은 서버 조회 결과로만 확정. 금액·통화·대상 불일치 거절. 주문/결제 UK로 중복 방지. 확정과 생성 작업 등록 또는 충전 lot/원장 반영 동일 트랜잭션. 주문 만료 이후 신규 시도 차단, UNKNOWN 유지 후 대조. 포트원 V2 수동 승인(기술 검증 조건), 유효시간 내 서버 승인 처리 확정 시각 기준; 예외 늦은 결제 미반영 및 운영자 승인 후 전액 환불(반려 불가), 환불 완료 전 동일 작업·동일 챗봇 충전 재결제 차단. 충전 주문도 최초 환불 차단과 경합하므로 환불 신청 전 진행 중 충전의 PG 결과를 정산 대상으로 대조해야 함(세부 API 검토).

### 7.3 토큰 예약·확정

**관련 문서** · [기능명세서 · 2.8 토큰](./functional-spec.md#28-토큰) · [시스템 아키텍처 · 9.1 토큰 및 환불 구조](./architecture.md#91-토큰-및-환불-구조)

bot/wallet 락에서 운영 가능 여부와 잔액 확인, 활성 지식/설정 ID 고정, 기본 lot 먼저 유료 FIFO(생성시각,id). 잠긴 lot 제외. available은 환불 잠금분을 포함한 미사용·미예약 잔량으로 정의하며 실제 사용 가능량은 잠긴 lot 제외 합계. wallet/lot 합 일치, 예약 시 available -1, reserved +1, 확정 reserved -1 및 used +1, 반환 reserved -1 및 available +1. 모든 변경 원장과 동일 트랜잭션. bot_id+request_key 유일, 양쪽 테이블 bot 락 검사. AI 외부 호출 후 예약 상태 및 만료 검증, 정상 답변만 확정. 만료 회수와 늦은 답변 경쟁에서 한쪽만 성공. 1분 회수 스케줄러, 예약 90초, 개별 AI 호출 30초, 전체 요청 60초. 최종 결과 기록도 같은 트랜잭션, 부족은 별도 결과 1건. 인증/입력/빈도/동시 제한 거절은 집계 제외. 기본 100은 grant_key=bot ID 기반 고정값, 충전은 payment ID 기반 고정값. 교체 승인 추가 지급 없음.

### 7.4 환불

**관련 문서** · [기능명세서 · 2.9 환불](./functional-spec.md#29-환불) · [상세설계서 · 11. 환불 및 정산](./detailed-design.md#11-환불-및-정산) · [보안 정책 · 9. 결제·토큰·환불 보안](./security-policy.md#9-결제토큰환불-보안)

최초 제작 환불 접수 트랜잭션에서 bot.refund_block=true, 신규 질문/충전/교체/일반 환불 차단. 기존 예약 및 접수 전 미확정 충전 주문 결과 확정 후 성공 충전분까지 포함하여 환불 대상 스냅샷 확정. 최초 환불 정산 대상은 최초 제작비 전액, 유료 충전 결제 미환불액 전액(사용분 포함), 진행 중 결제 완료·미완료 교체 비용의 미환불 전액이다. 과거 정상 완료 교체 제외. 기존 예약·충전/교체 주문·진행 환불·지연 결제 취소 결과를 확정하고 성공 환불분 제외. PG 실행 시작 TX에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING(해당 비용 환불 성공 시 REFUNDED), 과거 COMPLETED 유지. 신규 일반 환불만 차단하며 정산에 필요한 기존 PG 대조 및 지연 결제 운영자 승인 환불/확정 실패 재시도는 허용한다. 유료 충전 건은 사용분 포함 미환불액 전액(일반 환불이 끝난 건 제외). 기본 회수는 현금 환불 없음. 일반 토큰 환불은 전체 미사용 lot만 잠금, 예약 존재 시 제한 제안. 교체 환불은 해당 교체 결제만, 기존 봇·지갑 유지. 자동 제작 불가 등록은 job 상태와 request_key로 한 번만; PG 시작 전 판정 철회만 허용, 일반 반려/취소 불가. 승인과 철회는 동일 행 락. 항목별 PROCESSING을 먼저 커밋 후 PG 호출, 결과 대조 후 SUCCEEDED 확정 및 원장/결제 반영. 성공 건 재실행 금지, UNKNOWN은 조회 후 확정 실패인 경우만 재시도. 모든 대상 성공 시 전체 완료. 일부 실패는 PARTIAL 및 차단 유지. 최초 환불 완료 후 REVOKED 및 기본 회수, 반려/정상 철회 시 기존 수동 상태 유지하며 차단 해제. 일반 환불 확정 실패 시 잠금 해제 및 기존 요청 종료, 새 요청에서 재검증. 기존 실패 항목 retry 금지. PG 부분 취소 지원 확인 필요.

### 7.5 지식 버전·캐시

**관련 문서** · [기능명세서 · 2.7 PDF 교체](./functional-spec.md#27-pdf-교체) · [시스템 아키텍처 · 7.3 지식 버전 전환 (P1 교체)](./architecture.md#73-지식-버전-전환-p1-교체)

후보 버전과 설정의 최신 자동 테스트 통과 확인 후 bot 활성 포인터 원자 변경. 교체 승인 시 bot 락 아래 최신 운영 표시 설정(siteName/contactText/contactUrl/botName/color/welcomeMessage)과 검수 후보 검색 설정을 병합한 새 불변 revision을 생성하고 활성 지식·설정 포인터를 원자 전환한다. 검색 설정 변경 시 재테스트, 표시값만 변경 시 기존 검색 테스트 유효.. 이전 버전 보존, 진행 요청은 예약에 고정한 버전/설정으로 완료. 새 요청은 새 포인터 사용. 공개 ID 및 지갑 유지. 최초 승인과 기본 지급 원자 처리. 설정 수정은 불변 revision 추가 후 포인터 교체. P2 캐시 키 bot/version/setting/HMAC 정규화 질문(키 관리 별도 검증), 7일 TTL, 독립 첫 질문만. 이전 버전 캐시를 새 요청에 사용하지 않음. 캐시 저장 시 현재 포인터 재검증하여 전환 뒤 구 캐시 생성 방지. 인증/제한/잔액 우회 금지, 정상 캐시도 1개 차감. 개인정보 가능 답변 제외. P0 맥락은 React 메모리 최근 5쌍, 접기 유지, 새로고침/새 대화 초기화, 서버 DB·로그 원문 없음.


### 7.6 승인된 DB 업무 계약 (도메인별)

#### 상담·계정

- 공개 읽음 커서 (P1): 담당 운영자가 읽은 위치만 클라이언트 공개 읽음 커서에 반영하며, 인계 전후 공개 커서는 감소하지 않는다. 신규 담당자의 개인 미읽음은 별도로 유지한다.
- 강제 인계 (P0): 정상 인계는 현재 담당자만 수행한다. 장기 부재·비활성 등 예외에는 활성 운영자가 강제 인계할 수 있다. 사유 필수, 이전/신규 담당자·실행자·시각·강제 여부 감사 기록, 상담방 잠금 후 재검증. 자동 해제 금지. 담당자의 해당 상담방 마지막 성공 메시지 전송 또는 업무 카드 조작 이후 24시간 이상 경과하거나 담당 계정이 비활성인 경우에만 활성 운영자가 사유를 입력하여 강제 인계할 수 있다. 최초 배정·인계 시 기준 시각을 초기화하고 조회·읽음·로그인·실패·중복 재전송은 갱신하지 않는다. 상담방 잠금 후 서버 Clock으로 재검증하며 자동 인계는 없다.
- 강제 인계 / 강제 인계: 담당자의 해당 상담방 마지막 성공 메시지 전송 또는 업무 카드 조작 이후 24시간 이상 경과하거나 담당 계정이 비활성인 경우에만 활성 운영자가 사유를 입력하여 강제 인계할 수 있다. 최초 배정·인계 시 기준 시각을 초기화하고 조회·읽음·로그인·실패·중복 재전송은 갱신하지 않는다. 상담방 잠금 후 서버 Clock으로 재검증하며 자동 인계는 없다.

#### 제작·검수

- BR-GEN-02 / 자동 테스트 판정 / F-GEN-005 / AC-7: 운영자가 최신 제출 PDF의 각 활성 고객 테스트 질문에 기대 근거 페이지(1부터 시작, 복수 가능)를 지정한다. 실제 검색과 동일한 근거 판정 및 최종 상위 3개 청크 중 기대 페이지와 page_start~page_end가 하나라도 겹치면 해당 질문 PASS로 판정한다. 전체 활성 고객 질문 5개 이상, 기대 페이지 누락 시 테스트 준비 불가. 검색 통과율 80% 이상, 범위 밖 2/2 FALLBACK, 추출 실패율 10% 이하 모두 충족해야 한다. LLM은 범위 밖 질문이 근거 임계값을 넘을 때만 호출(#354), 서비스 토큰 차감 없음. 페이지 일치가 문장 정확성을 보장하지 않으므로 운영자 실제 답변 검수 필수.
- 후보 설정 포인터: production_jobs.candidate_setting_id는 동일 bot의 불변 bot_settings FK. 검수 설정 수정 시 새 revision과 후보 포인터를 같은 TX로 갱신한다. 운영 설정은 승인 전 변경하지 않는다. 승인 시 최신 제출·후보 지식 버전·후보 설정·최신 테스트 통과 및 담당 권한을 재검증하고 활성 포인터를 원자 변경한다. 질문/기대 페이지 변경 시 기존 테스트는 승인 근거로 사용하지 않는다.
- 테스트 결과 계약: test_results.question_id는 고객 질문 FK, 범위 밖 질문도 운영자 지정 질문 FK 사용. reason_code는 필수 판정 코드; 질문·기대 페이지 스냅샷과 검색 청크/페이지 증거를 보존한다.
- 최초 신청은 workspace 락 아래 INITIAL 비종료 작업 조회 후 bot/room/job 원자 생성. 진행 중이면 409 INITIAL_JOB_EXISTS 및 본인 기존 jobId 안내. COMPLETED/CANCELED/REFUNDED만 종료로 간주. 교체는 별도 bot 단위 제한.
- 교체 승인 시 bot 락 아래 최신 운영 설정의 siteName/contactText/contactUrl/botName/color/welcomeMessage와 검수 후보 검색 설정을 병합하여 새 불변 setting revision 생성, 활성 지식과 함께 전환. 교체 제출의 사이트명·문의처는 검토 자료이며 최신 운영 표시값을 덮어쓰지 않는다. 최초 승인에는 제출값 사용. 검색 설정이 달라지면 재테스트 필수, 표시값만 변경되면 검색 테스트 유효. 질문 시작 스냅샷 유지.
- 운영자가 최신 제출 자료 검토 시 활성 CUSTOMER 질문 5개 이상(기대 페이지 필수), OUTSIDE 질문 정확히 2개(기대 페이지 없음)를 지정. 견적 및 결제 후 보완 완료 전에 검증. 실제 검색 근거 판정과 기대 페이지 교집합으로 고객 질문 평가, 범위 밖은 실제 답변 흐름의 거절(FALLBACK) 2/2. LLM은 범위 밖 질문이 근거 임계값을 넘을 때만 호출(#354), 서비스 토큰 차감 없음. 검색·AI 오류는 통과 아님.
- 결제 후 재제출은 PAID_REVISION_REVIEW에서 담당자 검토 완료 후 기존 결제 유지, 새 생성 등록. generation-retry는 청킹 설정(길이/중첩) 선택 입력 허용, 실패 또는 검수/테스트 미통과 상태에서만, 최신 제출 기준 새 후보 생성. 진행 실행 중 중복 금지.
- job 락 아래 테스트 실행 슬롯 1개, QUEUED/RUNNING/SUCCEEDED/FAILED(실행 상태), 품질 passed 별도. 질문 수정마다 submission.question_revision 증가, 실행 시 질문 전체 스냅샷과 revision 저장. 실행 중 수정 금지 또는 409, 재기동 시 미완료 실행 실패 처리 후 명시 재실행. 승인 시 최신 revision·지식·검색 설정·품질 통과 확인.
- 최종 승인 요청 manualInspectionConfirmed=true 필수, 담당자·후보·테스트 ID·시각 업무 이벤트 기록. 제작 불가 판정 회차 증가 및 jobId+회차 키 사용, 활성 요청 하나만 허용. 철회 후 새 판정 가능.
- 교체 승인 시 bot 락 아래 최신 운영 표시 설정(siteName/contactText/contactUrl/botName/color/welcomeMessage)과 검수 후보 검색 설정을 병합한 새 불변 revision을 생성하고 활성 지식·설정 포인터를 원자 전환한다. 검색 설정 변경 시 재테스트, 표시값만 변경 시 기존 검색 테스트 유효.
- test_results.question_id 필수 FK; 고객 및 운영자 범위 밖 질문 모두 참조.

#### 결제

- 포트원 V2 수동 승인(선택 PG 채널 기술 검증 조건)을 사용한다. 서버가 유효 주문을 잠금 내 검증하고 expires_at 이하 시각에 승인 처리를 확정·기록한 뒤 락 밖에서 승인 API를 호출한다. 해당 승인에 대한 PG 성공 및 거래 정보 일치 확인 시 정상 반영한다(웹훅 지연 무관). 유효한 승인 확정 기록 없이 승인된 늦은 결제는 결제 기록만 남기고 제작·충전 미반영, LATE_PAID 및 LATE_PAYMENT 환불 요청을 중복 없이 등록하고 운영자에게 알린다. 활성 운영자 승인 후 전액 환불하며 반려·고객 취소 불가. 환불 완료 확인 전 동일 제작·교체 작업 및 동일 챗봇 충전의 해당 범위 신규 결제 차단. 다른 챗봇은 허용한다. UNKNOWN은 대조만, 확정 실패만 재시도. 미확정 주문은 시간만으로 종료하지 않는다. 환불 완료 후 유효 견적이면 재결제, 아니면 새 견적; 충전은 새 주문. PG 지원 미확인 또는 미지원 시 구현 보류 및 대체 정책 별도 승인.

#### 환불

- 환불 처리 권한 : 환불 승인·반려·PG 대조는 모든 활성 운영자에게 허용한다. 제작 불가 판정 및 제작 업무 조작은 담당 운영자만 가능하다. 자동 환불의 일반 반려 금지는 유지한다.
- 환불 접수 후 진행 결제 정산 : 최초 제작 환불 접수 후 신규 충전 주문과 질문을 차단하되 접수 전에 생성된 미확정 충전 주문은 PG 결과를 대조한다. 성공 충전은 한 번만 반영하고 사용 불가 상태로 정산에 포함한다. 기존 예약 및 미확정 충전 주문이 모두 확정되기 전 환불 금액 확정·PG 실행 금지. UNKNOWN은 차단 유지.
- 일반 토큰 환불 실패 (P1): 일반 토큰 환불 확정 실패 시 lot 잠금 해제, 기존 요청 종료, 새 요청에서 미사용·미예약·미환불 재검증. 기존 실패 요청 retry 금지. 최초 제작·교체 귀책 환불의 실패 항목 재처리와 UNKNOWN 대조는 유지한다.
- 최초 제작 환불 접수 즉시 신규 질문·충전·교체·일반 토큰 환불 및 기존 일반 환불 신규 승인/PG 선점 차단. 아직 PG 선점하지 않은 일반 환불은 기존 상태와 lot 잠금을 보존하여 보류한다. 이미 선점/UNKNOWN 거래는 결과 확정까지 대기하고 성공분 제외, 확정 실패 잔량 포함. 기존 예약·미확정 충전·교체 주문도 정리한다. 승인만으로 기존 요청을 종료하거나 잠금을 해제하지 않는다. 동일 payment의 미확정 환불이 있으면 새 PG 호출 금지.
- 최초 환불 접수 시 진행 교체의 기존 상태를 보존하고 bot.refund_block으로 조작·승인·새 작업 선점을 차단한다. 이미 실행 중인 작업은 결과를 안전하게 기록하되 활성 전환 금지. 승인 후에도 종료 보류. 미확정 결제/환불 결과와 예약을 모두 정리한 뒤 최초 환불 PG 실행 시작 트랜잭션에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING 및 비용 잔여 전액 포함(해당 환불 성공 시 REFUNDED), 보류 일반 요청 CANCELED(통합 사유) 및 잠금 이전, 정산 확정과 pg_started_at 기록을 원자 처리한다. 과거 정상 완료 교체 제외. PG 시작 전 제작 불가 판정의 적법한 철회 또는 고객 신청 건의 승인 전 취소·반려 시 환불 차단만 해제하고 기존 운영 조건을 유지하며 보류 작업 재개; 이미 확정된 외부 거래는 되돌리지 않는다.
- 최초 환불 제한 및 정산·환불 실패 복구 확정, 일반 토큰 환불 성공 중복 금지(확정 실패 후 새 신청 가능), 자동 반려 대신 TEST_FAILED/자동 테스트 미통과.
- 정상 최초 제작 완료 후 단순 변심·클라이언트 귀책은 최초 제작비 환불 불가. 플랫폼 귀책 문제로 계약상 서비스 제공 불가인 경우에만 예외적으로 기존 결제 상세에서 사유를 제출하고 운영자가 귀책을 검토하여 승인/반려한다(신규 일반 환불 기능 아님). 제작 완료 전 제작 불가 판정은 기존 자동 요청 및 별도 승인 유지. 예외 신청 접수부터 기존 최초 환불 차단·보류 규칙 적용, 반려 또는 운영자 승인 전 고객 취소 시 환불 차단만 해제하고 기존 운영 조건(수동 비활성화·토큰 잔액 등)을 유지하며 보류 업무를 재개한다. 승인 후 고객 취소 불가. 취소 후 환불 가능 조건을 재검증하여 신규 요청을 생성할 수 있다. 승인과 취소는 기존 잠금 순서 및 동일 환불 요청 행 잠금 아래 상태를 재검증하여 먼저 확정된 처리만 인정한다.
- 최초 환불 정산 대상은 최초 제작비 전액, 유료 충전 결제 미환불액 전액(사용분 포함), 진행 중 결제 완료·미완료 교체 비용의 미환불 전액이다. 과거 정상 완료 교체 제외. 기존 예약·충전/교체 주문·진행 환불·지연 결제 취소 결과를 확정하고 성공 환불분 제외. PG 실행 시작 TX에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING(해당 비용 환불 성공 시 REFUNDED), 과거 COMPLETED 유지. 신규 일반 환불만 차단하며 정산에 필요한 기존 PG 대조 및 지연 결제 운영자 승인 환불/확정 실패 재시도는 허용한다.

#### 질문·토큰·캐시

- 응답 전달 실패 : 정상 답변과 차감 커밋 후 네트워크 전달 실패는 차감 유지. 동일 요청 재호출은 중복 차감 금지, 원문 미저장으로 답변 재생 불가. 생성 실패·예약 만료는 반환, 늦은 결과 확정 금지.
- 복구 설정 및 초기 설정 승인: 청크 800자/중첩 100자, dense/sparse 각각 10개, RRF k=60 및 1:1, 최종 3개, 방문자 AI 동시 10건/개별 30초/전체 60초, 예약 90초/회수 1분, PG 대조 5분, 배치 100건. 설정으로 관리하고 PoC 및 부하 검증 후 조정한다.

#### 알림·조회·기타

- 알림 확인 처리 (P0): 알림 목록을 실제 열람하면 화면에 조회된 본인 알림만 확인 처리한다. 백그라운드 폴링은 확인 처리하지 않는다. P1 개별·전체 읽음 및 이동 유지.
- 업무별 멱등성 : 범용 멱등성 테이블 및 범용 응답 재생 보장 제외. 업무별 UNIQUE·상태 검증·트랜잭션으로 중복 반영 방지. 저장된 결과를 식별 가능한 업무만 기존 결과 반환, 그 외 상태 충돌 및 조회 안내.
- 공식 문의처 필드 : 자료 제출 및 챗봇 설정의 문의처는 contact_text/contact_url (API contactText/contactUrl)로 분리, 둘 중 하나 이상 필수. URL은 http/https만 허용하는 초기 검증 제안.
- 최신 승인 정책 및 참조 버전을 동기화했다. 과거 변경 이력은 당시 상태로 해석한다. 실제 구현 및 외부 연동 검증은 별도이다.
- 위젯 응답 contactText/contactUrl nullable, 결제 조회 productName(주문 스냅샷) 제공. 공유 READ_CHANGED에는 clientVisibleReadSeq(담당 운영자가 읽은 위치) 및 operatorVisibleReadSeq(고객이 읽은 위치) 중 변경된 공개 커서만 전달, 운영자 개인 위치는 본인 REST만.
- 웹훅 RECEIVED/PROCESSING/PROCESSED/FAILED 상태 분리, 미완료 재처리(재기동 PROCESSING 복구), 성공 반영과 처리 완료 동일 TX. 질문 키는 botId+requestKey 범위, bot 락 아래 예약/결과 양쪽 조회 및 최종 결과 원자 기록. 원문 재생 없음. 알림 실제 표시 ID만 ACK, 소유 검증 및 최초 read_at 유지.
- 탈퇴 신청·서비스 이용 종료는 P1, 재가입·삭제 자동화는 P3; 법적 보존 및 실제 운영 절차는 검증 필요. 질문 키 보존 기간 및 PG 검증도 미완료.

**확정:** PG 실행 시작은 외부 호출 시각이 아니라 `refund_requests.pg_started_at` 최초 기록 및 첫 실행 시도 선점이 커밋된 시점이다. 승인과 실행 시작을 분리한다. bot 및 관련 업무/결제/환불/지갑 행을 기존 잠금 순서로 잠그고 재검증한다. 철회가 먼저 커밋되면 실행 금지, 실행 시작이 먼저 커밋되면 철회 금지. 외부 호출은 커밋 후 수행하며 장애 시 기존 시도 대조·복구를 사용한다. 보류는 별도 종료 상태가 아니라 최초 환불 차단 조건으로 표현한다. 철회 시 원래 상태를 무조건 덮어쓰지 않고 대기 중 확정된 PG 결과 및 유효기간을 반영해 재개한다. 일반 환불 lot 잠금은 실행 시작 시 정산으로 이전하며 중간 가용화 금지.

- 일반 문의방은 workspace 잠금 아래 OPEN 일반방 조회 후 기존 방 반환 또는 신규 생성. 종료와 생성도 동일 순서로 직렬화한다.
- 탈퇴 신청 시 철회 불가; 신규 제작·교체·충전 차단, 기존 업무 및 서비스 유지. 완료 시 모든 봇 비활성화 및 기존 JWT/STOMP 차단.
- 최근 5쌍 정상/근거 부족 응답만 브라우저 메모리에 보존하며 DB 대화 테이블 없음.
- 고객 읽음 공개 커서는 단조 증가; 개인 운영자 커서는 본인만 조회.
- PDF 빈 페이지/추출 오류 모두 실패 집계, 전체 페이지 분모; 문의처 URL은 HTTP/HTTPS 절대 URL.
- 일반 환불은 미사용·미예약·미환불 lot 전체만 가능.
- 운영자 문의 목록은 유형별 5건, last_activity_at DESC,id DESC; 통계 KST 일/월 및 월요일 시작 주, 확정 차감 원장 기준.

## 8. 인덱스·보존·삭제

상담 목록은 workspace/assigned_admin/status 및 type/last_activity_at/id, 메시지 cursor는 room_id/seq. 작업 목록 status/created_at, 결제 조회 bot/order, 통계 bot/finished_at/outcome. 모든 FK 인덱스 및 쿼리 EXPLAIN 확인. MySQL ngram FULLTEXT는 H2 대체 불가. UUID형 공개 ID/요청키는 충분한 무작위성 및 case-sensitive collation. issuer/sub 역시 정확 비교. 교차 소유 FK(활성 버전, 설정, 작업/견적/제출)는 서비스에서 동일 bot/job 검증하고 복합 FK 가능성 검토. 순환 FK는 테이블 생성 후 ALTER로 추가. 운영 데이터는 서비스 이용 기간, 통계 1년, 로그 30일, 백업 7일, 캐시 7일 기준. 탈퇴 시 진행 작업/환불 정리, 접근 차단 및 기존 JWT 및 STOMP 접근 차단, 법정 보존 기록 분리, 나머지 삭제/비식별화. S3 이전 버전 및 고아 객체 정리. 백업 복원 전 삭제 원장 별도 보존 후 재삭제 적용, 실제 법정 기간 및 복원 절차 미확정. tombstone은 백업과 독립 보관 및 복원 가능해야 함. 결제 법정 기록과 회원 FK 분리 방식은 법적 범위 확인 후 상세 설계.

**검색 인덱스 개선(P2, 설계):** 현재 FULLTEXT는 `chunks.content` 하나다. 개선 후보는 제목 경로 포함이며, 도입하면 FULLTEXT 구성을 바꾸는 새 마이그레이션과 `EXPLAIN`·`SearchEvalTest` 전후 비교가 함께 따른다. 기준을 못 지키면 새 버전을 되돌린다. 자세한 기준은 [F-OPS-008](./functional-spec.md#f-ops-008-검색-인덱스-개선-p2).

## 9. 데이터 보존 및 탈퇴 처리

**관련 문서** · [보안 정책 · 10. 데이터 보존·탈퇴 (탈퇴 및 데이터 보존)](./security-policy.md#10-데이터-보존탈퇴-탈퇴-및-데이터-보존) · [업무 규칙 · 2.15 데이터 보관](./business-rules.md#215-데이터-보관)

8장 보존 기준 적용. 탈퇴 P1과 삭제 자동화 P3를 분리한다. 법정 보존·재가입·백업 재삭제 물리 구현 미확정.

## 10. Flyway 및 마이그레이션

**관련 문서** · [기술 스택 · 4. 데이터베이스](./tech-stack.md#4-데이터베이스) · [개발 컨벤션 · 7. DB 및 개발 환경](./conventions.md#7-db-및-개발-환경)

MySQL 8.4 기준, 순환 FK는 후속 ALTER.

| 파일 | 내용 | 적용 환경 |
|---|---|---|
| `db/migration/V1__init.sql` | 빈 초기 마이그레이션 | 전체 |
| `db/migration/V2__p0_schema.sql` | P0 스키마 31개 테이블(#22) + 순환 FK 5개 ALTER | 전체 |
| `db/migration/V3__board.sql` | 게시판 2개 테이블(`board_posts`·`board_comments`, #226) | 전체 |
| `db/seed/local/R__local_seed_members.sql` | 개발용 가상 회원 5명·워크스페이스 2개(반복 실행 시드, issuer `local-seed`) | `local` 프로파일만 |

- `application.yml`: `spring.flyway.locations=classpath:db/migration`, `spring.jpa.hibernate.ddl-auto=validate`, `hibernate.jdbc.time_zone=UTC`.
- `application-local.yml`만 `classpath:db/seed/local`을 추가한다. 운영(`prod`)·테스트에는 시드가 없다.
- 적용된 마이그레이션은 고치지 않고 `V4__…`부터 새 버전으로 추가한다. P1 테이블(`support_read_states`)·P2(`answer_cache`)·P3(`deletion_tombstones`)는 해당 기능 착수 시 새 버전으로 만든다.

## 11. 기능 추적 및 검증

**관련 문서** · [PRD · 5. 완료 기준](./prd.md#5-완료-기준) · [API 명세서 · 16. 기능·화면·업무 규칙 추적](api.md#16-기능화면업무-규칙-추적) · [보안 정책 · 12. 보안 검증 및 추적](./security-policy.md#12-보안-검증-및-추적)

| 기능 그룹 | 테이블 | 검증 |
|---|---|---|
| F-ACC | members, workspaces | AC37,62,48 |
| F-APP/QUO | production_jobs, submissions, test_questions, quotes, work_events | AC1~3,38~41 |
| F-CHAT | support_rooms/messages/assignments/read_states | AC28,49,50,70 |
| F-PAY | payment_orders, payments, pg_events | AC4,5,24 |
| F-GEN | generation_runs, knowledge_versions, chunks, test_runs/results | AC6~11,42 |
| F-BOT/REP | bots, bot_settings, bot_origins, production_jobs | AC12~18,25,26,43,44,52,58~60 |
| F-TOK | token_wallets/lots/reservations/ledger | AC19~24,36,51 |
| F-REF | refund_requests/items/attempts | AC22,23,44~47 |
| F-NOT/STAT | notifications, question_outcomes | AC27,29,30,57 |
| F-CACHE | answer_cache | AC53,61 |
| F-BRD | board_posts, board_comments | AC71~76 |
| F-OPS | 전체, deletion_tombstones | AC32,34,35,54,55,68 |

P0 우선: 일반 문의/읽음 P1, 교체·설정 UI P1(기본 설정 스냅샷 테이블 P0), 통계 차트 P1(결과 저장 P0), 캐시 P2. DDL 및 Flyway는 V2(#22)·V3(#226)으로 작성 완료. 테스트 필수: 동시 최초 응답/인계 경합, 마지막 토큰 동시 예약, 예약 만료/확정, 환불/충전/질문 경합, 중복 웹훅, 부분 환불 실패, 버전 교체 중 질문, 소유권 우회, 복원 후 탈퇴 재삭제. 실제 DB 스키마·잠금·FULLTEXT는 Testcontainers MySQL 8.4 통합 테스트로 일부 검증됨(부록 B.5). PG는 포트원 테스트 채널과 배포 서버의 통합 테스트로 확인했다(실제 결제 채널은 미검증). Mermaid 렌더링은 미검증. 테이블명·물리 타입·락 순서·상태 코드·tombstone은 작성자 설계 제안이며 팀 승인 필요.



## 12. 미결정 사항 및 기술 검증

- ~~C-12 JWT 저장·회전·폐기 및 신규 인증 테이블: 보안 회의 대기.~~ → **결정·적용**: 부록 JWT의 `member_auth_sessions`를 V2에서 생성(#10). 회전·로그아웃 폐기·탈퇴 폐기까지 구현됨(#66·#70). 남은 것은 연결 중인 STOMP 종료(#143).
- C-13 요청 키 보존, C-14 법적 보존, C-15 캐시 개인정보·경합: 미결정.
- PG 수동 승인·부분 취소·멱등성은 테스트 채널로 검증했다([검증 결과](./portone-v2-validation-results.md)). 벡터 모델/차원은 확정(Voyage `voyage-4`, 1024차원, float32 little-endian BLOB — 부록 B.4). CHECK·인덱스는 V2에 적용, 복합 FK는 쓰지 않고 서비스 검증으로 유지.
- 신규 탈퇴 필드(`withdrawal_requested_at`·`withdrawn_at`·`remaining_token_waiver_at`)와 일반방 슬롯(`general_open_slot`)은 P1 컬럼으로 V2에 이미 생성됨. 탈퇴는 구현 완료(#70), 일반 문의는 P1로 남음.
- `work_events.event_key`: #281에서 공개 업무 카드 이력의 이벤트별 키 생성 및 `detail` 대상 식별자 저장 규칙을 확정했고, #80에서 제작 불가 판정·철회 2종을 더해 공개 유형은 10종이다. 기존 UK(event_key)와 이벤트별 대상 ID를 활용하여 동일 이벤트의 중복 저장을 방지하며 별개 재제출은 각각 기록한다. 상세 규칙은 4.31 `work_events`를 참조한다.
- `work_events` 조회 인덱스: 기존 IX(job_id,id)를 유지한 채 업무 카드 이력의 `created_at DESC, id DESC` 페이지 분할(production_jobs.room_id 조인)을 적용하므로 실제 조회 쿼리의 실행 계획을 확인한다.
- 충전 주문은 `quote_id`가 NULL이라 `uk_payment_orders_quote_id_pending_slot`로 진행 주문 중복이 막히지 않는다(DDL 주석). 현재 코드(`TokenPaymentOrderService`)도 막지 않아 같은 챗봇에 결제 전 충전 주문이 여러 개 생길 수 있다. 화면(C10)은 결과를 확인하는 동안 결제 버튼을 끄는 방식으로만 줄인다. 서버에서 막을지는 결정이 남았다(#75와 함께 검토).

## 13. 변경 이력

- v0.9: 인터뷰 1~9 A 반영. 기존 33개 테이블 유지, 상세 컬럼 표 및 FK 관계 확장, 최신 정책 통합. 기존 원문은 누적 이관 목록에 보존.
- v1 (2026-12-08): 4.31 `work_events`에 업무 카드 이력 유형 5종과 저장 규칙 추가, 12장에 `event_key` 규칙·조회 실행 계획 확인 항목 추가. 컬럼·제약 변경 없음(V2__p0_schema.sql과 일치 확인).
- v2 (2026-12-14): dev 최신 코드 대조. 머리말·1장·3장·6장·10장·11장·12장을 실제 Flyway 적용 상태로 갱신, 부록 B(실제 DDL·엔티티 구현 현황) 추가. 4장 컬럼 표는 V2 DDL과 컬럼명·자료형·NULL이 모두 일치해 변경 없음(차이는 변경 가능한 테이블의 `updated_at`뿐이며 4장 표기 규칙에 이미 포함).
- v2.1 (2026-12-15): 게시판 설계 추가 — 4.35 `board_posts`·`board_comments`, 2장 관계, 3장 목록, 5장 상태 코드, 11장 기능 추적, 부록 B.1 구분. 공지 P0, 이벤트 P2(테이블 확장 가능). 같은 날 4.17·8장에 검색 인덱스 개선(P2) 메모 추가(새 테이블 없음).
- #281 (2026-12-19): 4.31 work_events 공개 이벤트, 이벤트별 event_key 및 detail 대상 식별자 저장 규칙 반영. 기존 스키마 유지. (결제 담당 반영 요청, 2026-12-27 반영)
- v3 (2026-12-27): dev 최신 코드 대조. 머리말, 4.31(공개 유형 10종), 4.35(구현 완료·CHECK 없음·인덱스 이름), 5장(WITHDRAWN, 주문 코드 사용 현황), 10장 V3 행, 11장, 12장, 부록 JWT 회전·폐기, 부록 B 갱신. 기존 테이블의 컬럼 변경은 없음.

## 부록. JWT 인증 데이터 계약

C-12의 토큰 회전·폐기 및 이전 로그인 무효화를 위한 물리 설계다. 회원의 역할·소유권·Google 식별자는 기존 `members` 계약을 따른다.

### `member_auth_sessions`

| 컬럼 | 자료형 | NULL | 제약·의미 |
|---|---|---|---|
| `member_id` | BIGINT | N | PK, FK → `members.id`. 회원당 현재 인증 행 하나 |
| `session_id` | BINARY(16) | N | UNIQUE. 새 로그인마다 무작위로 생성하는 인증 식별자 |
| `refresh_token_hash` | BINARY(32) | N | UNIQUE. 고엔트로피 Refresh Token의 SHA-256 해시 |
| `created_at` | DATETIME(6) | N | UTC 최초 로그인 시각 |
| `expires_at` | DATETIME(6) | N | UTC 절대 만료 시각. `created_at`부터 7일 |
| `revoked_at` | DATETIME(6) | Y | UTC 폐기 시각. NULL은 폐기 기록 없음 |

회원 행을 먼저 잠그는 순서로 새 로그인·갱신·폐기를 직렬화한다. 새 로그인은 현재 인증 행의 식별자·해시·기간을 교체하고 폐기 시각을 초기화한다. 갱신은 잠금 안에서 현재 해시와 만료·폐기 상태를 재검사하고 해시만 교체한다. 폐기는 현재 인증 식별자가 일치하는 행에만 기록한다. Access Token 원문과 Refresh Token 원문은 DB에 저장하지 않는다. DDL은 V2에서 생성했고(복합 PK 대신 `member_id` PK, `updated_at` 없음), 첫 로그인 동시 요청 경합은 `LoginSessionService`가 회원 행을 먼저 잠가 직렬화한다(#10, `LoginSessionServiceTest`). 갱신할 때마다 해시를 교체하고(회전), 로그아웃·탈퇴 때 `revoked_at`을 기록한다(#66·#70).

[JWT 적용 기준](./security-policy.md#부록-jwt-인증-적용-기준)

---

## 부록 B. 실제 DDL 및 엔티티 구현 현황 (2026-12-14 dev 기준)

> **2026-12-27 갱신:** 제목의 날짜는 링크를 지키려고 그대로 두었다. 내용은 dev 최신 코드 기준이다.

> 대상 코드: `backend/src/main/resources/db/migration/V2__p0_schema.sql`·`V3__board.sql`, 모듈별 `entity` 패키지. 본문 4장 표와 다른 점·본문에 없던 구현 규칙만 적는다.

### B.1 생성된 테이블

- V2가 만든 테이블은 31개다: 본문 4장 33개(게시판 설계 2개 제외) 중 `support_read_states`(P1)·`answer_cache`(P2)·`deletion_tombstones`(P3)를 빼고, JWT 부록의 `member_auth_sessions`를 더했다.
- 게시판 `board_posts`·`board_comments`(4.35)는 V3이 만들었다(#226). 본문 4장은 35개, 실제 생성은 33개다.
- 컬럼명·자료형·NULL 허용은 본문 4장과 모두 같다. P1 표시 컬럼(`members.withdrawal_*`, `support_rooms.*_read_seq`·`general_open_slot`)도 이미 생성돼 있다.
- 테이블 기본 설정: `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci`.

### B.2 공통 구현 규칙

| 규칙 | 구현 |
|---|---|
| `created_at` | `DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)` (UTC) |
| `updated_at` | 변경 가능한 23개 테이블에 `DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)` — DB가 자동 갱신 |
| 불변 테이블 (`updated_at` 없음) | `support_messages`, `support_assignments`, `work_events`, `token_ledger`, `bot_settings`, `chunks`, `test_results`, `member_auth_sessions` |
| 대소문자 구분 컬럼 | 공개 ID·요청 키·중복 방지 키·외부 식별자는 `COLLATE utf8mb4_bin`: `members.issuer/subject`, `notifications.event_key`, `bots.public_id`, `bot_origins.origin`, `support_messages.client_message_id`, `work_events.event_key`, `submissions.object_key`, `payment_orders.pg_payment_id`, `payments.pg_transaction_id`, `pg_events.provider_event_key`, `token_lots.grant_key`, `token_reservations.request_key`, `token_ledger.event_key`, `question_outcomes.request_key`, `refund_requests.request_key`, `refund_items.execution_key`, `refund_attempts.pg_cancel_id` |
| 이름 규칙 | `fk_테이블_컬럼`, `uk_테이블_컬럼들`, `ix_테이블_컬럼들`, `ck_테이블_내용`, FULLTEXT는 `ft_chunks_content` |
| FK | 모두 기본 RESTRICT (CASCADE·SET NULL 없음) |
| 순환 FK | 파일 끝 ALTER 5개: `bots.active_version_id`, `bots.active_setting_id`, `production_jobs.current_submission_id`, `current_quote_id`, `paid_payment_id` |
| 상태 컬럼 | VARCHAR + Java Enum, DB CHECK 없음 |
| 테이블 주인(리뷰 담당) | DDL 머리 주석에 기록 — 박준형: members·workspaces·member_auth_sessions·token_*·refund_* / 이수현: support_*·production_jobs·submissions·quotes·work_events·payment_* / 이용희: bots·bot_*·knowledge_versions·chunks·generation_runs·test_*·question_outcomes / 김도현: notifications |

### B.3 CHECK 제약 (실제 적용)

| 이름 | 조건 |
|---|---|
| `ck_bot_settings_contact`, `ck_submissions_contact` | 문의처 텍스트·URL 중 하나 이상 |
| `ck_token_wallets_non_negative` | `available >= 0 AND reserved >= 0` |
| `ck_support_rooms_general_open_slot` | NULL 또는 1 |
| `ck_support_assignments_forced_reason` | 강제 인계면 사유 필수 |
| `ck_production_jobs_open_slot`, `ck_payment_orders_pending_slot`, `ck_generation_runs_running_slot`, `ck_test_runs_running_slot` | NULL 또는 1 (진행 중 슬롯) |
| `ck_quotes_amount_positive` | `amount > 0` |
| `ck_payments_refunded_amount` | `0 <= refunded_amount <= amount` |

### B.4 저장 형식 결정

- `chunks.embedding`: float32 배열을 **little-endian** 바이트로 저장(`knowledge.embedding.EmbeddingCodec`). 길이 = 차원 × 4. 현재 모델 Voyage `voyage-4`, 1024차원. 모델·차원은 `knowledge_versions`에 기록하고 다르면 저장·검색하지 않는다(`EMBEDDING_MODEL_MISMATCH`).
- `chunks.content`: `FULLTEXT ... WITH PARSER ngram` (ngram_token_size 기본 2).
- `knowledge_versions.chunk_config`: 생성 시점의 `rag.chunk.size`(800)·`overlap`(100)을 고정 기록.
- `submissions.object_key`: 서버가 만든 `submissions/<UUID>.pdf`만 허용(`FileStorageKeys`가 빈 구간·`.`·`..`·역슬래시·NUL 거절).
- `member_auth_sessions.session_id`: BINARY(16), Access Token의 `sid` 클레임에는 base64url 문자열로 넣는다. `refresh_token_hash`: Refresh Token(43자 base64url) 원문의 SHA-256.

### B.5 JPA 엔티티 매핑 현황

| 상태 | 테이블 (엔티티) |
|---|---|
| 매핑 완료 (33개, 전체) | members(Member), member_auth_sessions(MemberAuthSession), workspaces(Workspace), notifications(Notification), bots(Bot), bot_settings(BotSetting), bot_origins(BotOrigin), token_wallets·token_lots·token_reservations·token_ledger(Token*), support_rooms·support_messages·support_assignments(Support*), production_jobs(ProductionJob), submissions(Submission), quotes(Quote), work_events(WorkEvent), test_questions(TestQuestion), knowledge_versions(KnowledgeVersion), chunks(Chunk), generation_runs(GenerationRun), test_runs(TestRun), test_results(TestResult), payment_orders(PaymentOrder), payments(Payment), pg_events(PgEvent), refund_requests·refund_items·refund_attempts(Refund*), question_outcomes(QuestionOutcome), board_posts(BoardPost), board_comments(BoardComment) |
| 빈 클래스 | 없음 (이전의 quotes·payment_orders·payments·pg_events·question_outcomes 5개도 매핑 완료) |

- 엔티티와 별도로 SQL을 직접 쓰는 곳(JdbcTemplate 계열): `ProductionPaymentQueryService`(주문·결제 요약), `PaymentRefundSupport`(결제 잠금·환불액 반영), `ProductionJobQueryRepository`(제작 상세 요약), `WorkEventQueryService`(업무 이력), `TokenUsageQueryService`(일별 사용량), `AdminDashboardQueryService`(통계 예외).
- `ddl-auto: validate`라 엔티티 매핑이 DDL과 다르면 서버·테스트가 뜨지 않는다.

### B.6 상태·유형 코드 실제 값

본문 5장 표와 같다. 본문에 없던 코드만 추가로 적는다.

| 대상 | 실제 코드 (Java) |
|---|---|
| 제작 작업 유형 `production_jobs.kind` | `INITIAL` (문자열, 교체 `REPLACEMENT`는 P1) |
| 상담방 유형 | `PRODUCTION`, `GENERAL` (`SupportRoomType`) |
| 토큰 묶음 | `BASIC`, `PAID` (`TokenLotKind`) |
| 토큰 원장 | `BASIC_GRANT`, `PURCHASE_GRANT`, `RESERVE`, `CONFIRM`, `RETURN`, `RECOVER`(환불 회수, #67), `FORFEIT`(탈퇴 포기, #70) (`TokenLedgerKind`) |
| 테스트 질문 | `CUSTOMER`, `OUTSIDE` (`TestQuestionKind`) |
| 테스트 판정 | `EXPECTED_PAGE_MATCH`, `EXPECTED_PAGE_MISSING`, `INSUFFICIENT_EVIDENCE`, `OUTSIDE_FALLBACK`, `OUTSIDE_NOT_FALLBACK`, `SEARCH_ERROR`, `LLM_ERROR` (`TestReasonCode`) |
| 환불 유형 | `INITIAL`, `REPLACEMENT`, `GENERAL_TOKEN`, `LATE_PAYMENT` (`RefundKind`) |
| 업무 이력 | 공개 10종(4.31 표) + 내부 `JOB_APPLIED`, `JOB_COMPLETED` |
| 알림 유형 | 운영자: `PRODUCTION_REQUESTED`, `SUBMISSION_COMPLETED`, `GENERATION_FAILED`, `AUTO_TEST_FAILED`(정의만 있고 보내지 않음), `REFUND_REQUESTED`, `PAYMENT_RECEIVED`, `INSPECTION_READY` / 고객: `SUBMISSION_REQUESTED`, `REVISION_REQUESTED`, `QUOTE_OFFERED`, `PAYMENT_COMPLETED`, `PRODUCTION_COMPLETED`, `TOKEN_LOW`, `TOKEN_EMPTY`, `REFUND_RESULT`, `PRODUCTION_IMPOSSIBLE` |
| 알림 대상 `resource_type` | `PRODUCTION_JOB`, `QUOTE`, `PAYMENT`, `BOT`, `REFUND_REQUEST` |
| 생성 실패 `generation_runs.error_code` | `NO_EXTRACTABLE_TEXT`, `INVALID_PDF`, `TIMEOUT`, `STORAGE_READ_FAILED`, `SOURCE_NOT_FOUND`, `JOB_NOT_GENERATABLE`, `EMBEDDING_INVALID`, `EMBEDDING_FAILED`, `EMBEDDING_MODEL_MISMATCH`, `INTERRUPTED_BY_RESTART`, `INTERNAL_ERROR` |

견적은 `QuoteStatus` enum, 주문·결제·PG 이벤트 상태는 엔티티의 문자열 값(`CREATED`, `PENDING`, `PAID` 등)으로 쓴다. 값은 본문 5장과 같다.

### B.7 로컬 시드 (`R__local_seed_members.sql`)

| 회원 ID | 역할·상태 | 워크스페이스 | 개발용 로그인 헤더 |
|---|---|---|---|
| 1, 2 | CLIENT · ACTIVE | 1, 2 | `X-Dev-User-Id: 1` |
| 3, 4 | ADMIN · ACTIVE | 없음 | `X-Dev-User-Id: 3` + `X-Dev-Role: ADMIN` |
| 5 | CLIENT · PROFILE_REQUIRED | 없음 | `X-Dev-User-Id: 5` (필수정보 입력 테스트) |

가상 정보만 쓰며 issuer를 `local-seed`로 두어 실제 Google 계정과 겹치지 않는다. 개발용 헤더(`DevLoginFilter`)는 `local`·`test` 프로파일에서만 등록된다.
