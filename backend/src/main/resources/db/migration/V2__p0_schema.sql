-- =====================================================================
-- V2: P0 스키마 (#22)
-- 기준: docs/erd.md v0.9 4장·부록(JWT) / MySQL 8.4
--
-- 공통 규칙
--  - id BIGINT PK AUTO_INCREMENT, created_at DATETIME(6) (UTC)
--  - 변경 가능한 테이블만 updated_at (불변: support_messages, support_assignments,
--    work_events, token_ledger, bot_settings, chunks, test_results, member_auth_sessions)
--  - 금액은 BIGINT(KRW 정수), FK는 기본 RESTRICT
--  - 상태 컬럼은 VARCHAR + Java Enum (DB CHECK 없음)
--  - 공개 ID·요청 키·중복 방지 키·외부 식별자는 utf8mb4_bin (대소문자 구분, ERD 8장)
--  - 이름 규칙: fk_테이블_컬럼, uk_테이블_컬럼들, ix_테이블_컬럼들, ck_테이블_내용
--  - 순환 FK 5개는 파일 끝에서 ALTER TABLE로 추가
--      bots.active_version_id, bots.active_setting_id,
--      production_jobs.current_submission_id, current_quote_id, paid_payment_id
--  - 제외: support_read_states(P1), answer_cache(P2), deletion_tombstones(P3)
--
-- 테이블 주인 (리뷰 담당)
--  [박준형] members, workspaces, member_auth_sessions, token_*, refund_*
--  [이수현] support_*, production_jobs, submissions, quotes, work_events,
--           payment_orders, payments, pg_events
--  [이용희] bots, bot_settings, bot_origins, knowledge_versions, chunks,
--           generation_runs, test_runs, test_results, test_questions, question_outcomes
--  [김도현] notifications
-- =====================================================================


-- =====================================================================
-- 1. 회원·인증·알림
-- =====================================================================

-- [박준형] 4.1 회원
CREATE TABLE members (
    id                        BIGINT       NOT NULL AUTO_INCREMENT,
    created_at                DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at                DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    issuer                    VARCHAR(255) COLLATE utf8mb4_bin NOT NULL,
    subject                   VARCHAR(255) COLLATE utf8mb4_bin NOT NULL,
    email                     VARCHAR(254) NOT NULL,
    name                      VARCHAR(100) NULL,
    phone                     VARCHAR(32)  NULL,
    role                      VARCHAR(16)  NOT NULL,
    status                    VARCHAR(32)  NOT NULL,
    withdrawal_requested_at   DATETIME(6)  NULL,   -- P1
    withdrawn_at              DATETIME(6)  NULL,   -- P1
    remaining_token_waiver_at DATETIME(6)  NULL,   -- P1
    PRIMARY KEY (id),
    UNIQUE KEY uk_members_issuer_subject (issuer, subject),
    KEY ix_members_role_status (role, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [박준형] 부록 JWT 인증 상태 (회원당 1행, PK = member_id, 토큰 원문 저장 금지)
CREATE TABLE member_auth_sessions (
    member_id          BIGINT      NOT NULL,
    session_id         BINARY(16)  NOT NULL,
    refresh_token_hash BINARY(32)  NOT NULL,
    created_at         DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at         DATETIME(6) NOT NULL,
    revoked_at         DATETIME(6) NULL,
    PRIMARY KEY (member_id),
    UNIQUE KEY uk_member_auth_sessions_session_id (session_id),
    UNIQUE KEY uk_member_auth_sessions_refresh_token_hash (refresh_token_hash),
    CONSTRAINT fk_member_auth_sessions_member_id FOREIGN KEY (member_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [김도현] 4.30 사이트 알림
CREATE TABLE notifications (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    created_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    member_id   BIGINT       NOT NULL,
    event_key   VARCHAR(160) COLLATE utf8mb4_bin NOT NULL,
    type        VARCHAR(64)  NOT NULL,
    target_type VARCHAR(32)  NOT NULL,
    target_id   BIGINT       NOT NULL,
    read_at     DATETIME(6)  NULL,
    summary     VARCHAR(500) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notifications_member_id_event_key (member_id, event_key),
    KEY ix_notifications_member_id_read_at_id (member_id, read_at, id),
    CONSTRAINT fk_notifications_member_id FOREIGN KEY (member_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 2. 워크스페이스·챗봇·설정·지갑
-- =====================================================================

-- [박준형] 4.2 워크스페이스 (회원 1명당 1개)
CREATE TABLE workspaces (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    member_id  BIGINT      NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_workspaces_member_id (member_id),
    CONSTRAINT fk_workspaces_member_id FOREIGN KEY (member_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.3 챗봇 (active_version_id, active_setting_id FK는 파일 끝 ALTER)
CREATE TABLE bots (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    created_at        DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    workspace_id      BIGINT      NOT NULL,
    public_id         VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    active_version_id BIGINT      NULL,
    active_setting_id BIGINT      NULL,
    lifecycle         VARCHAR(32) NOT NULL,
    manual_enabled    BOOLEAN     NOT NULL DEFAULT FALSE,
    refund_block      BOOLEAN     NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bots_public_id (public_id),
    KEY ix_bots_workspace_id_lifecycle (workspace_id, lifecycle),
    KEY ix_bots_active_version_id (active_version_id),
    KEY ix_bots_active_setting_id (active_setting_id),
    CONSTRAINT fk_bots_workspace_id FOREIGN KEY (workspace_id) REFERENCES workspaces (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.18 챗봇 설정 (불변 revision 스냅샷 → updated_at 없음)
CREATE TABLE bot_settings (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    created_at       DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    bot_id           BIGINT        NOT NULL,
    revision         INT           NOT NULL,
    bot_name         VARCHAR(100)  NOT NULL,
    site_name        VARCHAR(200)  NOT NULL,
    contact_text     VARCHAR(500)  NULL,
    contact_url      VARCHAR(2048) NULL,
    welcome          TEXT          NOT NULL,
    color            VARCHAR(16)   NOT NULL,
    retrieval_config JSON          NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bot_settings_bot_id_revision (bot_id, revision),
    CONSTRAINT fk_bot_settings_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT ck_bot_settings_contact CHECK (contact_text IS NOT NULL OR contact_url IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.21 위젯 허용 도메인 (정규화 scheme/host/port 정확 일치)
CREATE TABLE bot_origins (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    bot_id     BIGINT       NOT NULL,
    origin     VARCHAR(512) COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bot_origins_bot_id_origin (bot_id, origin),
    CONSTRAINT fk_bot_origins_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [박준형] 4.22 토큰 지갑 (챗봇당 1개)
CREATE TABLE token_wallets (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    bot_id        BIGINT      NOT NULL,
    available     BIGINT      NOT NULL DEFAULT 0,
    reserved      BIGINT      NOT NULL DEFAULT 0,
    low_notified  BOOLEAN     NOT NULL DEFAULT FALSE,
    zero_notified BOOLEAN     NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    UNIQUE KEY uk_token_wallets_bot_id (bot_id),
    CONSTRAINT fk_token_wallets_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT ck_token_wallets_non_negative CHECK (available >= 0 AND reserved >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 3. 상담
-- =====================================================================

-- [이수현] 4.4 상담방 (제작방은 bot_id 지정 → 챗봇당 1개, 일반 문의방은 bot_id NULL)
CREATE TABLE support_rooms (
    id                        BIGINT      NOT NULL AUTO_INCREMENT,
    created_at                DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at                DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    workspace_id              BIGINT      NOT NULL,
    bot_id                    BIGINT      NULL,
    type                      VARCHAR(16) NOT NULL,
    status                    VARCHAR(16) NOT NULL,
    assigned_admin_id         BIGINT      NULL,
    assigned_at               DATETIME(6) NULL,
    last_admin_action_at      DATETIME(6) NULL,
    last_activity_at          DATETIME(6) NOT NULL,
    next_seq                  BIGINT      NOT NULL DEFAULT 1,
    client_visible_read_seq   BIGINT      NOT NULL DEFAULT 0,  -- P1
    operator_visible_read_seq BIGINT      NOT NULL DEFAULT 0,  -- P1
    general_open_slot         INT         NULL,                -- P1: 열린 일반방만 1
    PRIMARY KEY (id),
    UNIQUE KEY uk_support_rooms_bot_id (bot_id),
    UNIQUE KEY uk_support_rooms_workspace_id_general_open_slot (workspace_id, general_open_slot),
    KEY ix_support_rooms_assigned_admin_id_status (assigned_admin_id, status),
    KEY ix_support_rooms_type_last_activity_at_id (type, last_activity_at, id),
    KEY ix_support_rooms_type_status_last_activity_at_id (type, status, last_activity_at, id),
    CONSTRAINT fk_support_rooms_workspace_id FOREIGN KEY (workspace_id) REFERENCES workspaces (id),
    CONSTRAINT fk_support_rooms_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_support_rooms_assigned_admin_id FOREIGN KEY (assigned_admin_id) REFERENCES members (id),
    CONSTRAINT ck_support_rooms_general_open_slot CHECK (general_open_slot IS NULL OR general_open_slot = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.5 상담 메시지 (수정·삭제 없음 → updated_at 없음)
CREATE TABLE support_messages (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    created_at        DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    room_id           BIGINT      NOT NULL,
    sender_id         BIGINT      NOT NULL,
    seq               BIGINT      NOT NULL,
    client_message_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    body              TEXT        NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_support_messages_room_id_seq (room_id, seq),
    UNIQUE KEY uk_support_messages_room_id_sender_id_client_message_id (room_id, sender_id, client_message_id),
    KEY ix_support_messages_sender_id (sender_id),
    CONSTRAINT fk_support_messages_room_id FOREIGN KEY (room_id) REFERENCES support_rooms (id),
    CONSTRAINT fk_support_messages_sender_id FOREIGN KEY (sender_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.6 담당자 지정·인계 기록 (감사 기록 → updated_at 없음)
CREATE TABLE support_assignments (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    room_id       BIGINT       NOT NULL,
    from_admin_id BIGINT       NULL,
    to_admin_id   BIGINT       NOT NULL,
    actor_id      BIGINT       NOT NULL,
    reason        VARCHAR(500) NULL,
    forced        BOOLEAN      NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    KEY ix_support_assignments_room_id_id (room_id, id),
    KEY ix_support_assignments_from_admin_id (from_admin_id),
    KEY ix_support_assignments_to_admin_id (to_admin_id),
    KEY ix_support_assignments_actor_id (actor_id),
    CONSTRAINT fk_support_assignments_room_id FOREIGN KEY (room_id) REFERENCES support_rooms (id),
    CONSTRAINT fk_support_assignments_from_admin_id FOREIGN KEY (from_admin_id) REFERENCES members (id),
    CONSTRAINT fk_support_assignments_to_admin_id FOREIGN KEY (to_admin_id) REFERENCES members (id),
    CONSTRAINT fk_support_assignments_actor_id FOREIGN KEY (actor_id) REFERENCES members (id),
    CONSTRAINT ck_support_assignments_forced_reason CHECK (forced = FALSE OR reason IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 4. 제작·자료
-- =====================================================================

-- [이수현] 4.8 제작·교체 작업
-- current_submission_id, current_quote_id, paid_payment_id FK는 파일 끝 ALTER
CREATE TABLE production_jobs (
    id                    BIGINT      NOT NULL AUTO_INCREMENT,
    created_at            DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at            DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    room_id               BIGINT      NOT NULL,
    bot_id                BIGINT      NOT NULL,
    kind                  VARCHAR(16) NOT NULL,
    status                VARCHAR(32) NOT NULL,
    current_submission_id BIGINT      NULL,
    candidate_setting_id  BIGINT      NULL,
    current_quote_id      BIGINT      NULL,
    paid_payment_id       BIGINT      NULL,
    resume_status         VARCHAR(32) NULL,
    impossible_round      INT         NOT NULL DEFAULT 0,
    open_slot             INT         NULL,   -- 진행 중 1, 종료 NULL
    PRIMARY KEY (id),
    UNIQUE KEY uk_production_jobs_bot_id_open_slot (bot_id, open_slot),
    KEY ix_production_jobs_status_created_at (status, created_at),
    KEY ix_production_jobs_room_id (room_id),
    KEY ix_production_jobs_current_submission_id (current_submission_id),
    KEY ix_production_jobs_candidate_setting_id (candidate_setting_id),
    KEY ix_production_jobs_current_quote_id (current_quote_id),
    KEY ix_production_jobs_paid_payment_id (paid_payment_id),
    CONSTRAINT fk_production_jobs_room_id FOREIGN KEY (room_id) REFERENCES support_rooms (id),
    CONSTRAINT fk_production_jobs_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_production_jobs_candidate_setting_id FOREIGN KEY (candidate_setting_id) REFERENCES bot_settings (id),
    CONSTRAINT ck_production_jobs_open_slot CHECK (open_slot IS NULL OR open_slot = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.31 업무 카드·상태 변경 이력 (updated_at 없음)
CREATE TABLE work_events (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    created_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    job_id      BIGINT       NOT NULL,
    actor_id    BIGINT       NULL,
    type        VARCHAR(64)  NOT NULL,
    from_status VARCHAR(32)  NULL,
    to_status   VARCHAR(32)  NULL,
    reason      TEXT         NULL,
    event_key   VARCHAR(160) COLLATE utf8mb4_bin NOT NULL,
    detail      JSON         NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_work_events_event_key (event_key),
    KEY ix_work_events_job_id_id (job_id, id),
    KEY ix_work_events_actor_id (actor_id),
    CONSTRAINT fk_work_events_job_id FOREIGN KEY (job_id) REFERENCES production_jobs (id),
    CONSTRAINT fk_work_events_actor_id FOREIGN KEY (actor_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.9 제출 자료 (PDF 원본은 S3, 여기는 정보만)
CREATE TABLE submissions (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    created_at        DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    job_id            BIGINT        NOT NULL,
    version           INT           NOT NULL,
    object_key        VARCHAR(512)  COLLATE utf8mb4_bin NOT NULL,
    filename          VARCHAR(255)  NOT NULL,
    size_bytes        BIGINT        NOT NULL,
    page_count        INT           NOT NULL,
    sha256            BINARY(32)    NOT NULL,
    site_name         VARCHAR(200)  NOT NULL,
    contact_text      VARCHAR(500)  NULL,
    contact_url       VARCHAR(2048) NULL,
    submitted_by      BIGINT        NOT NULL,
    question_revision INT           NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_submissions_job_id_version (job_id, version),
    UNIQUE KEY uk_submissions_object_key (object_key),
    KEY ix_submissions_submitted_by (submitted_by),
    CONSTRAINT fk_submissions_job_id FOREIGN KEY (job_id) REFERENCES production_jobs (id),
    CONSTRAINT fk_submissions_submitted_by FOREIGN KEY (submitted_by) REFERENCES members (id),
    CONSTRAINT ck_submissions_contact CHECK (contact_text IS NOT NULL OR contact_url IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희 #57] 4.10 자동 테스트용 질문
CREATE TABLE test_questions (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    created_at     DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    submission_id  BIGINT      NOT NULL,
    text           TEXT        NOT NULL,
    author_id      BIGINT      NOT NULL,
    kind           VARCHAR(16) NOT NULL,
    enabled        BOOLEAN     NOT NULL DEFAULT TRUE,
    expected_pages JSON        NULL,
    PRIMARY KEY (id),
    KEY ix_test_questions_submission_id_enabled (submission_id, enabled),
    KEY ix_test_questions_author_id (author_id),
    CONSTRAINT fk_test_questions_submission_id FOREIGN KEY (submission_id) REFERENCES submissions (id),
    CONSTRAINT fk_test_questions_author_id FOREIGN KEY (author_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 5. 견적·결제
-- =====================================================================

-- [이수현] 4.11 견적
CREATE TABLE quotes (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    job_id        BIGINT      NOT NULL,
    submission_id BIGINT      NOT NULL,
    version       INT         NOT NULL,
    amount        BIGINT      NOT NULL,
    reason        TEXT        NOT NULL,
    status        VARCHAR(32) NOT NULL,
    expires_at    DATETIME(6) NOT NULL,
    agreed_at     DATETIME(6) NULL,
    agreed_by     BIGINT      NULL,
    author_id     BIGINT      NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_quotes_job_id_version (job_id, version),
    KEY ix_quotes_submission_id (submission_id),
    KEY ix_quotes_agreed_by (agreed_by),
    KEY ix_quotes_author_id (author_id),
    CONSTRAINT fk_quotes_job_id FOREIGN KEY (job_id) REFERENCES production_jobs (id),
    CONSTRAINT fk_quotes_submission_id FOREIGN KEY (submission_id) REFERENCES submissions (id),
    CONSTRAINT fk_quotes_agreed_by FOREIGN KEY (agreed_by) REFERENCES members (id),
    CONSTRAINT fk_quotes_author_id FOREIGN KEY (author_id) REFERENCES members (id),
    CONSTRAINT ck_quotes_amount_positive CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.12 결제 주문 (제작비·토큰 충전)
-- 참고: 충전 주문은 quote_id가 NULL이라 uk_payment_orders_quote_id_pending_slot로 중복이 막히지 않음 (ERD: 기술 검증 후 확정)
CREATE TABLE payment_orders (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    created_at            DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at            DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    bot_id                BIGINT       NOT NULL,
    quote_id              BIGINT       NULL,
    kind                  VARCHAR(16)  NOT NULL,
    amount                BIGINT       NOT NULL,
    currency              VARCHAR(3)   NOT NULL DEFAULT 'KRW',
    pg_payment_id         VARCHAR(128) COLLATE utf8mb4_bin NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    expires_at            DATETIME(6)  NOT NULL,
    pending_slot          INT          NULL,   -- 미확정 1, 종료 NULL
    approval_committed_at DATETIME(6)  NULL,
    token_quantity        INT          NULL,
    product_name          VARCHAR(200) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_orders_pg_payment_id (pg_payment_id),
    UNIQUE KEY uk_payment_orders_quote_id_pending_slot (quote_id, pending_slot),
    KEY ix_payment_orders_bot_id (bot_id),
    CONSTRAINT fk_payment_orders_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_payment_orders_quote_id FOREIGN KEY (quote_id) REFERENCES quotes (id),
    CONSTRAINT ck_payment_orders_pending_slot CHECK (pending_slot IS NULL OR pending_slot = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.13 확정된 결제
CREATE TABLE payments (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    created_at        DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    order_id          BIGINT       NOT NULL,
    pg_transaction_id VARCHAR(128) COLLATE utf8mb4_bin NULL,
    amount            BIGINT       NOT NULL,
    refunded_amount   BIGINT       NOT NULL DEFAULT 0,
    paid_at           DATETIME(6)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payments_order_id (order_id),
    UNIQUE KEY uk_payments_pg_transaction_id (pg_transaction_id),
    CONSTRAINT fk_payments_order_id FOREIGN KEY (order_id) REFERENCES payment_orders (id),
    CONSTRAINT ck_payments_refunded_amount CHECK (refunded_amount >= 0 AND refunded_amount <= amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이수현] 4.14 포트원 웹훅 수신 기록 (민감 원문 저장 금지)
CREATE TABLE pg_events (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    created_at         DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at         DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    order_id           BIGINT       NOT NULL,
    provider_event_key VARCHAR(200) COLLATE utf8mb4_bin NOT NULL,
    event_type         VARCHAR(64)  NOT NULL,
    status             VARCHAR(32)  NOT NULL,
    received_at        DATETIME(6)  NOT NULL,
    processed_at       DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_pg_events_provider_event_key (provider_event_key),
    KEY ix_pg_events_order_id (order_id),
    CONSTRAINT fk_pg_events_order_id FOREIGN KEY (order_id) REFERENCES payment_orders (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 6. RAG 지식·생성·자동 테스트
-- =====================================================================

-- [이용희] 4.15 지식 버전 (활성 포인터는 bots.active_version_id)
CREATE TABLE knowledge_versions (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    bot_id          BIGINT       NOT NULL,
    submission_id   BIGINT       NOT NULL,
    version         INT          NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    embedding_model VARCHAR(100) NOT NULL,
    dimension       INT          NOT NULL,
    chunk_config    JSON         NOT NULL,
    failed_pages    INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_knowledge_versions_bot_id_version (bot_id, version),
    KEY ix_knowledge_versions_submission_id (submission_id),
    CONSTRAINT fk_knowledge_versions_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_knowledge_versions_submission_id FOREIGN KEY (submission_id) REFERENCES submissions (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.17 청크 + 임베딩 (updated_at 없음, content FULLTEXT ngram)
CREATE TABLE chunks (
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    created_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    knowledge_version_id BIGINT      NOT NULL,
    ordinal              INT         NOT NULL,
    page_start           INT         NOT NULL,
    page_end             INT         NOT NULL,
    heading_path         TEXT        NOT NULL,
    content              TEXT        NOT NULL,
    embedding            BLOB        NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chunks_knowledge_version_id_ordinal (knowledge_version_id, ordinal),
    FULLTEXT KEY ft_chunks_content (content) WITH PARSER ngram,
    CONSTRAINT fk_chunks_knowledge_version_id FOREIGN KEY (knowledge_version_id) REFERENCES knowledge_versions (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.16 지식 생성 실행 기록
CREATE TABLE generation_runs (
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    created_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    job_id               BIGINT      NOT NULL,
    knowledge_version_id BIGINT      NOT NULL,
    attempt              INT         NOT NULL,
    status               VARCHAR(32) NOT NULL,
    started_at           DATETIME(6) NULL,
    ended_at             DATETIME(6) NULL,
    error_code           VARCHAR(64) NULL,
    running_slot         INT         NULL,   -- 대기/실행 중 1, 종료 NULL
    PRIMARY KEY (id),
    UNIQUE KEY uk_generation_runs_job_id_attempt (job_id, attempt),
    UNIQUE KEY uk_generation_runs_job_id_running_slot (job_id, running_slot),
    KEY ix_generation_runs_knowledge_version_id (knowledge_version_id),
    CONSTRAINT fk_generation_runs_job_id FOREIGN KEY (job_id) REFERENCES production_jobs (id),
    CONSTRAINT fk_generation_runs_knowledge_version_id FOREIGN KEY (knowledge_version_id) REFERENCES knowledge_versions (id),
    CONSTRAINT ck_generation_runs_running_slot CHECK (running_slot IS NULL OR running_slot = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.19 자동 테스트 실행
CREATE TABLE test_runs (
    id                    BIGINT      NOT NULL AUTO_INCREMENT,
    created_at            DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at            DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    knowledge_version_id  BIGINT      NOT NULL,
    setting_id            BIGINT      NOT NULL,
    job_id                BIGINT      NOT NULL,
    status                VARCHAR(32) NOT NULL,
    question_revision     INT         NOT NULL,
    question_set_snapshot JSON        NOT NULL,
    running_slot          INT         NULL,   -- QUEUED/RUNNING 1, 종료 NULL
    passed                BOOLEAN     NULL,
    customer_total        INT         NOT NULL,
    customer_pass         INT         NOT NULL,
    outside_pass          INT         NOT NULL,
    failed_pages          INT         NOT NULL,
    total_pages           INT         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_test_runs_job_id_running_slot (job_id, running_slot),
    KEY ix_test_runs_job_id_id (job_id, id),
    KEY ix_test_runs_knowledge_version_id (knowledge_version_id),
    KEY ix_test_runs_setting_id (setting_id),
    CONSTRAINT fk_test_runs_knowledge_version_id FOREIGN KEY (knowledge_version_id) REFERENCES knowledge_versions (id),
    CONSTRAINT fk_test_runs_setting_id FOREIGN KEY (setting_id) REFERENCES bot_settings (id),
    CONSTRAINT fk_test_runs_job_id FOREIGN KEY (job_id) REFERENCES production_jobs (id),
    CONSTRAINT ck_test_runs_running_slot CHECK (running_slot IS NULL OR running_slot = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.20 질문별 테스트 결과 (updated_at 없음)
CREATE TABLE test_results (
    id                      BIGINT      NOT NULL AUTO_INCREMENT,
    created_at              DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    test_run_id             BIGINT      NOT NULL,
    question_id             BIGINT      NOT NULL,
    question_snapshot       TEXT        NOT NULL,
    reason_code             VARCHAR(64) NOT NULL,
    expected_pages_snapshot JSON        NULL,
    kind                    VARCHAR(16) NOT NULL,
    passed                  BOOLEAN     NOT NULL,
    evidence                JSON        NULL,
    PRIMARY KEY (id),
    KEY ix_test_results_test_run_id (test_run_id),
    KEY ix_test_results_question_id (question_id),
    CONSTRAINT fk_test_results_test_run_id FOREIGN KEY (test_run_id) REFERENCES test_runs (id),
    CONSTRAINT fk_test_results_question_id FOREIGN KEY (question_id) REFERENCES test_questions (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 7. 토큰·질문 결과
-- =====================================================================

-- [박준형] 4.23 토큰 묶음
CREATE TABLE token_lots (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    wallet_id     BIGINT       NOT NULL,
    payment_id    BIGINT       NULL,
    kind          VARCHAR(16)  NOT NULL,
    initial_qty   INT          NOT NULL,
    available     INT          NOT NULL,
    reserved      INT          NOT NULL DEFAULT 0,
    used          INT          NOT NULL DEFAULT 0,
    recovered     INT          NOT NULL DEFAULT 0,
    refund_locked BOOLEAN      NOT NULL DEFAULT FALSE,
    grant_key     VARCHAR(100) COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_token_lots_payment_id (payment_id),
    UNIQUE KEY uk_token_lots_grant_key (grant_key),
    KEY ix_token_lots_wallet_id_kind_created_at_id (wallet_id, kind, created_at, id),
    CONSTRAINT fk_token_lots_wallet_id FOREIGN KEY (wallet_id) REFERENCES token_wallets (id),
    CONSTRAINT fk_token_lots_payment_id FOREIGN KEY (payment_id) REFERENCES payments (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [박준형] 4.24 토큰 예약 (질문 1건당 1개)
CREATE TABLE token_reservations (
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    created_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    lot_id               BIGINT      NOT NULL,
    bot_id               BIGINT      NOT NULL,
    request_key          VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    knowledge_version_id BIGINT      NOT NULL,
    setting_id           BIGINT      NOT NULL,
    status               VARCHAR(16) NOT NULL,
    expires_at           DATETIME(6) NOT NULL,
    settled_at           DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_token_reservations_bot_id_request_key (bot_id, request_key),
    KEY ix_token_reservations_status_expires_at (status, expires_at),
    KEY ix_token_reservations_lot_id (lot_id),
    KEY ix_token_reservations_knowledge_version_id (knowledge_version_id),
    KEY ix_token_reservations_setting_id (setting_id),
    CONSTRAINT fk_token_reservations_lot_id FOREIGN KEY (lot_id) REFERENCES token_lots (id),
    CONSTRAINT fk_token_reservations_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_token_reservations_knowledge_version_id FOREIGN KEY (knowledge_version_id) REFERENCES knowledge_versions (id),
    CONSTRAINT fk_token_reservations_setting_id FOREIGN KEY (setting_id) REFERENCES bot_settings (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [박준형] 4.25 토큰 원장 (불변 → updated_at 없음)
CREATE TABLE token_ledger (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    wallet_id       BIGINT       NOT NULL,
    lot_id          BIGINT       NOT NULL,
    reservation_id  BIGINT       NULL,
    kind            VARCHAR(32)  NOT NULL,
    delta_available INT          NOT NULL,
    delta_reserved  INT          NOT NULL,
    event_key       VARCHAR(160) COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_token_ledger_event_key (event_key),
    KEY ix_token_ledger_wallet_id_id (wallet_id, id),
    KEY ix_token_ledger_lot_id (lot_id),
    KEY ix_token_ledger_reservation_id (reservation_id),
    CONSTRAINT fk_token_ledger_wallet_id FOREIGN KEY (wallet_id) REFERENCES token_wallets (id),
    CONSTRAINT fk_token_ledger_lot_id FOREIGN KEY (lot_id) REFERENCES token_lots (id),
    CONSTRAINT fk_token_ledger_reservation_id FOREIGN KEY (reservation_id) REFERENCES token_reservations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [이용희] 4.26 방문자 질문 결과 (질문 원문 저장 금지)
CREATE TABLE question_outcomes (
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    created_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    bot_id               BIGINT      NOT NULL,
    request_key          VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    outcome              VARCHAR(32) NOT NULL,
    knowledge_version_id BIGINT      NULL,
    setting_id           BIGINT      NULL,
    finished_at          DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_question_outcomes_bot_id_request_key (bot_id, request_key),
    KEY ix_question_outcomes_bot_id_finished_at_outcome (bot_id, finished_at, outcome),
    KEY ix_question_outcomes_knowledge_version_id (knowledge_version_id),
    KEY ix_question_outcomes_setting_id (setting_id),
    CONSTRAINT fk_question_outcomes_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_question_outcomes_knowledge_version_id FOREIGN KEY (knowledge_version_id) REFERENCES knowledge_versions (id),
    CONSTRAINT fk_question_outcomes_setting_id FOREIGN KEY (setting_id) REFERENCES bot_settings (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 8. 환불
-- =====================================================================

-- [박준형] 4.27 환불 요청
CREATE TABLE refund_requests (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    bot_id        BIGINT       NOT NULL,
    job_id        BIGINT       NULL,
    requester_id  BIGINT       NULL,   -- 시스템 자동 요청은 NULL
    approver_id   BIGINT       NULL,
    kind          VARCHAR(32)  NOT NULL,
    status        VARCHAR(32)  NOT NULL,
    reason        TEXT         NOT NULL,
    auto_created  BOOLEAN      NOT NULL DEFAULT FALSE,
    approved_at   DATETIME(6)  NULL,
    pg_started_at DATETIME(6)  NULL,   -- 최초 실행 선점 커밋 시 기록, 이후 불변
    request_key   VARCHAR(128) COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_requests_request_key (request_key),
    KEY ix_refund_requests_bot_id_status (bot_id, status),
    KEY ix_refund_requests_job_id (job_id),
    KEY ix_refund_requests_requester_id (requester_id),
    KEY ix_refund_requests_approver_id (approver_id),
    CONSTRAINT fk_refund_requests_bot_id FOREIGN KEY (bot_id) REFERENCES bots (id),
    CONSTRAINT fk_refund_requests_job_id FOREIGN KEY (job_id) REFERENCES production_jobs (id),
    CONSTRAINT fk_refund_requests_requester_id FOREIGN KEY (requester_id) REFERENCES members (id),
    CONSTRAINT fk_refund_requests_approver_id FOREIGN KEY (approver_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [박준형] 4.28 환불 대상 결제별 금액
CREATE TABLE refund_items (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    refund_id     BIGINT       NOT NULL,
    payment_id    BIGINT       NOT NULL,
    lot_id        BIGINT       NULL,
    amount        BIGINT       NOT NULL,
    quantity      INT          NULL,
    status        VARCHAR(32)  NOT NULL,
    execution_key VARCHAR(128) COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_items_refund_id_payment_id (refund_id, payment_id),
    UNIQUE KEY uk_refund_items_execution_key (execution_key),
    KEY ix_refund_items_payment_id (payment_id),
    KEY ix_refund_items_lot_id (lot_id),
    CONSTRAINT fk_refund_items_refund_id FOREIGN KEY (refund_id) REFERENCES refund_requests (id),
    CONSTRAINT fk_refund_items_payment_id FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT fk_refund_items_lot_id FOREIGN KEY (lot_id) REFERENCES token_lots (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- [박준형] 4.29 PG 환불 호출 시도
CREATE TABLE refund_attempts (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    created_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    item_id      BIGINT       NOT NULL,
    attempt      INT          NOT NULL,
    pg_cancel_id VARCHAR(128) COLLATE utf8mb4_bin NULL,
    status       VARCHAR(32)  NOT NULL,
    error_code   VARCHAR(64)  NULL,
    completed_at DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_attempts_item_id_attempt (item_id, attempt),
    UNIQUE KEY uk_refund_attempts_pg_cancel_id (pg_cancel_id),
    CONSTRAINT fk_refund_attempts_item_id FOREIGN KEY (item_id) REFERENCES refund_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- =====================================================================
-- 9. 순환 FK (모든 테이블 생성 후 추가, ERD 8장)
-- =====================================================================

-- [이용희] bots ↔ knowledge_versions·bot_settings
ALTER TABLE bots
    ADD CONSTRAINT fk_bots_active_version_id FOREIGN KEY (active_version_id) REFERENCES knowledge_versions (id),
    ADD CONSTRAINT fk_bots_active_setting_id FOREIGN KEY (active_setting_id) REFERENCES bot_settings (id);

-- [이수현] production_jobs ↔ submissions·quotes·payments
ALTER TABLE production_jobs
    ADD CONSTRAINT fk_production_jobs_current_submission_id FOREIGN KEY (current_submission_id) REFERENCES submissions (id),
    ADD CONSTRAINT fk_production_jobs_current_quote_id FOREIGN KEY (current_quote_id) REFERENCES quotes (id),
    ADD CONSTRAINT fk_production_jobs_paid_payment_id FOREIGN KEY (paid_payment_id) REFERENCES payments (id);
