# API 명세서 — 고객사별 맞춤 RAG 챗봇 판매·운영 플랫폼

- 버전: v3 / 2026-12-27 (dev 최신 구현 대조. v2 2026-12-14, v0.9 개정 검토본 2026-12-02 기반)
- 기준: prd_고정.md, 개정 ERD·화면설계·기능명세·보안정책
- 원본: 4단계_개정/api_명세서.md v0.8
- 구현 대조: dev 최신 코드(2026-12-25 저녁 기준, 2026-12-27 대조). 3장 표의 **구현** 열과 [부록 B](#부록-b-구현-현황-및-명세와의-차이-2026-12-14-dev-기준)에 실제 컨트롤러·응답과 명세의 차이를 적는다. 본문 계약과 구현이 다르면 부록 B가 현재 동작이고, 본문은 목표 계약이다.

## 1. API 설계 원칙

고정 PRD 우선. 기존 경로 유지. API ID는 이번 개정에서 부여한 문서 식별자이며 URL이 아니다. P0 우선, P1/P2 분리. 미결정 인증·PG 계약은 구현 확정으로 해석하지 않는다.

## 2. 공통 요청·응답 계약

**관련 문서** · [보안 정책 · 4. JWT 인증 및 HTTP 보안](./security-policy.md#4-jwt-인증-및-http-보안) · [시스템 아키텍처 · 5. 인증 및 보안 구조](./architecture.md#5-인증-및-보안-구조) · [개발 컨벤션 · 6. API 및 예외 처리 규칙](./conventions.md#6-api-및-예외-처리-규칙)

- REST 기본 경로 `/api/v1`; 아래 표는 상대 경로. OAuth, 정적 위젯, WS는 예외. JSON UTF-8, multipart는 PDF 제출만. camelCase. DB BIGINT ID는 JSON 문자열(정밀도 보존), 금액 KRW 정수, 토큰 정수, 시간 ISO 8601 UTC, 통계 날짜 Asia/Seoul. enum은 ERD §5. null은 명시적 부재, PATCH 미전달은 유지. 입력 DTO에 없는 권한/금액/소유자 필드는 거절.
- 성공 `{"data":{...}}`; 목록 `{"data":{"items":[],"nextCursor":null}}`; 오류 `{"code":"QUOTE_EXPIRED","message":"견적 유효기간이 만료되었습니다.","requestId":"uuid"}`. 필드 오류는 선택 `fieldErrors:[{field,message}]`. 204, OAuth redirect, 파일, 웹훅, STOMP 예외. X-Request-Id 서버 생성/검증 후 응답. 200 조회/변경, 201 생성, 202 비동기 접수, 204 삭제/로그아웃. 표에서 별도 표시 없는 조회/변경은 200, 생성은 201.
- 목록 cursor 불투명, limit 기본 30 최대 100, 정렬 createdAt,id 내림차순(메시지는 seq). 필터 변경 시 cursor 초기화. 통계 기간 today/7d/30d/month, KST 경계. 빈 목록 200.
- 역할 C=CLIENT, O=ADMIN, M=로그인 양쪽, V=방문자, S=시스템. O*는 해당 제작 상담 담당자(미배정이면 최초 유효 조작 성공과 함께 지정). 비담당 조회 가능, 조작 불가. 환불 승인·일반 반려·PG 대조는 모든 활성 운영자(O)에게 허용한다. 제작 불가 판정 및 제작 업무 조작은 O*로 유지한다.
- 관리 API는 JWT Stateless 인증. **확정·구현(#10, 보안정책 부록):** Access Token은 `Authorization: Bearer`(브라우저 메모리 보관), Refresh Token은 `rd_refresh` HttpOnly·Secure·SameSite=Strict 쿠키(Path `/api/v1/auth`), CSRF는 Spring `csrf.spa()` — 서버가 `XSRF-TOKEN` 쿠키를 내리고 프론트가 `X-XSRF-TOKEN` 헤더로 돌려보낸다. STOMP는 CONNECT 프레임의 `Authorization: Bearer`. 미완료 프로필(PROFILE_REQUIRED)은 `GET /me`·`PUT /me/profile`·`POST /auth/refresh`·`POST /auth/logout`만 허용하고 그 밖의 관리 API는 서비스 계약(`AccountService.requireActiveMember`·`requireWorkspace`)에서 403 `PROFILE_REQUIRED`. 타 고객 리소스는 404, 역할 위반 403, 담당 충돌 409. 운영자 사전 등록 issuer+sub, 등록/권한 변경 API 없음.
- 업무별 UNIQUE 및 상태 검증으로 중복 반영 방지. 범용 Idempotency-Key 응답 재생 계약 제외. 식별 가능한 기존 결과만 반환하며 그 외 상태 충돌(409) 및 조회 안내. 외부 호출은 DB 락 밖, 커밋 후 이벤트.

## 3. 전체 API 목록

| API ID | Method | 경로 | 권한/범위 | 기능 | 구현 (12-27) |
|---|---|---|---|---|---|
| API-02-01 | GET | `/oauth2/authorization/google` (루트) | 공개 P0 | F-ACC-002 / F-ACC-004 | ✅ |
| API-02-02 | GET | `/login/oauth2/code/google` (루트) | 공개 P0 | F-ACC-002 / F-ACC-004 | ✅ |
| API-02-03 | GET | `/auth/csrf` | 미결정 | F-ACC-002 | ✗ (XSRF-TOKEN 쿠키로 대체) |
| API-02-04 | GET | `/me` | M P0 | F-ACC-003 | ✅ |
| API-02-05 | PUT | `/me/profile` | C P0 | F-ACC-003 | ✅ |
| API-02-06 | POST | `/auth/logout` | M P0 | F-ACC-002 | ✅ |
| API-02-07 | PATCH | `/me/profile` | C P1 | F-ACC-005 | ✅ |
| API-02-08 | GET | `/me/withdrawal-eligibility` | C P1 | F-ACC-006 | ✅ |
| API-02-09 | POST | `/me/withdrawal` | C P1 | F-ACC-006 | ✅ |
| API-03-01 | POST | `/production-jobs` | C P0 | F-APP-001 | ✅ |
| API-03-02 | GET | `/production-jobs` | C/O P0 | F-APP-007 / F-APP-001 | ✅ |
| API-03-03 | GET | `/production-jobs/{jobId}` | C/O P0 | F-APP-007 | ✅ |
| API-03-04 | POST | `/production-jobs/{jobId}/submission-request` | O* P0 | F-APP-002 | ✅ |
| API-03-05 | POST | `/production-jobs/{jobId}/submissions` | C P0 | F-APP-003 / F-APP-005 | ✅ |
| API-03-06 | GET | `/production-jobs/{jobId}/submissions` | C/O P0 | F-APP-004 | ✅ |
| API-03-07 | GET | `/submissions/{submissionId}/file` | C/O P0 | F-APP-004 | ✅ |
| API-03-08 | PUT | `/submissions/{submissionId}/test-questions` | O* P0 | F-APP-004 / F-GEN-005 | ✅ |
| API-03-09 | POST | `/production-jobs/{jobId}/revision-request` | O* P0 | F-APP-005 / F-GEN-009 | ✅ |
| API-03-10 | POST | `/production-jobs/{jobId}/paid-revision-complete` | O* P0 | F-GEN-009 | ✗ |
| API-03-11 | POST | `/production-jobs/{jobId}/cancel` | C P0 | F-APP-006 | ✅ |
| API-03-12 | POST | `/production-jobs/{jobId}/quotes` | O* P0 | F-QUO-001 / F-QUO-003 | ✅ 최초 견적만(재등록 #73 ✗) |
| API-03-13 | GET | `/production-jobs/{jobId}/quotes` | C/O P0 | F-QUO-003 | ✅ |
| API-03-14 | POST | `/quotes/{quoteId}/agree` | C P0 | F-QUO-002 | ✅ |
| API-03-15 | POST | `/bots/{botId}/replacement-jobs` | C P1 | F-REP-001 | ✗ |
| API-04-01 | POST | `/quotes/{quoteId}/payment-orders` | C P0 | F-PAY-001 / F-REP-002 | ✅ |
| API-04-02 | GET | `/token-products` | C P0 | F-TOK-002 | ✅ |
| API-04-03 | POST | `/bots/{botId}/token-orders` | C P0 | F-TOK-002 | ✅ |
| API-04-04 | GET | `/payment-orders/{orderId}` | C/O P0 | F-PAY-001 / F-PAY-003 | ✅ |
| API-04-05 | POST | `/payment-orders/{orderId}/confirm` | C P0 | F-PAY-002 / F-PAY-005 | ✅ |
| API-04-06 | POST | `/webhooks/portone` | S P0 | F-PAY-002 / F-PAY-005 | ✅ |
| API-04-07 | GET | `/payments` | C/O P0 | F-PAY-003 / F-PAY-004 | ✅ |
| API-04-08 | GET | `/payments/{paymentId}` | C/O P0 | F-PAY-003 | ✅ |
| API-04-09 | POST | `/admin/payment-orders/{orderId}/reconcile` | O P0 | F-PAY-002 / F-PAY-005 | ✗ |
| API-05-01 | GET | `/production-jobs/{jobId}/generation-runs` | O P0 | F-GEN-001 | ✅ |
| API-05-02 | POST | `/production-jobs/{jobId}/generation-retry` | O* P0 | F-GEN-007 | ◐ 본문 없음 |
| API-05-03 | GET | `/production-jobs/{jobId}/test-runs` | O P0 | F-GEN-005 | ✅ |
| API-05-04 | GET | `/test-runs/{runId}` | O P0 | F-GEN-005 | ✅ |
| API-05-05 | PUT | `/production-jobs/{jobId}/candidate-settings` | O* P0 | F-GEN-006 | ✗ |
| API-05-06 | POST | `/production-jobs/{jobId}/test-runs` | O* P0 | F-GEN-005 / F-GEN-006 | ✅ |
| API-05-07 | POST | `/production-jobs/{jobId}/inspection-questions` | O* P0 | F-GEN-008 | ✅ |
| API-05-08 | POST | `/production-jobs/{jobId}/approve` | O* P0/P1 교체 | F-GEN-010 / F-REP-003 | ✅ 최초 승인만(교체 ✗) |
| API-05-09 | POST | `/production-jobs/{jobId}/impossible` | O* P0 | F-GEN-011 | ✅ 최초 제작만(교체 ✗) |
| API-05-10 | POST | `/production-jobs/{jobId}/impossible-withdrawal` | O* P0 | F-GEN-011 | ✅ |
| API-06-01 | GET | `/bots` | C P0 | F-BOT-001 | ✅ |
| API-06-02 | GET | `/bots/{botId}` | C P0 | F-BOT-001 | ✅ |
| API-06-03 | GET | `/bots/{botId}/installation` | C P0 | F-BOT-002 | ✅ |
| API-06-04 | GET | `/bots/{botId}/origins` | C P0 | F-BOT-003 | ✅ |
| API-06-05 | POST | `/bots/{botId}/origins` | C P0 | F-BOT-003 | ✅ |
| API-06-06 | DELETE | `/bots/{botId}/origins/{originId}` | C P0 | F-BOT-003 | ✅ |
| API-06-07 | PUT | `/bots/{botId}/activation` | C P0 | F-BOT-006 | ✅ |
| API-06-08 | PATCH | `/bots/{botId}/settings` | C P1 | F-BOT-007 | ✅ |
| API-06-09 | GET | `/bots/{botId}/wallet` | C P0 | F-TOK-005 | ✅ |
| API-06-10 | GET | `/bots/{botId}/token-ledger` | C P0 | F-TOK-005 | ✅ |
| API-06-11 | GET | `/widget/loader.js` (루트) | V P0 | F-BOT-010 | ✅ |
| API-06-12 | GET | `/widget/{publicId}` (루트) | V P0 | F-BOT-010 | ✅ |
| API-06-13 | POST | `/widget/{publicId}/sessions` | V P0 | F-BOT-004 | ✅ |
| API-06-14 | POST | `/widget/{publicId}/questions` | V P0 | F-BOT-005 / F-BOT-008 / F-BOT-009 / F-BOT-011 / F-TOK-003 / F-STAT-002 | ✅ |
| API-07-01 | POST | `/payments/{paymentId}/refund-requests` | C P0/P1 | F-REF-001 / F-REF-004 | ✅ 최초 제작·일반 토큰(교체 ✗) |
| API-07-02 | GET | `/refund-requests` | C/O P0 | F-REF-002 | ◐ 운영자만 |
| API-07-03 | GET | `/refund-requests/{refundId}` | C/O P0 | F-REF-002 / F-REF-003 | ✅ |
| API-07-04 | POST | `/refund-requests/{refundId}/cancel` | C P0/P1 | F-REF-001 / F-REF-004 | ✅ |
| API-07-05 | POST | `/refund-requests/{refundId}/approve` | O P0 | F-REF-002 | ✅ |
| API-07-06 | POST | `/refund-requests/{refundId}/reject` | O P0 | F-REF-002 | ✅ |
| API-07-07 | POST | `/refund-items/{itemId}/reconcile` | O P0 | F-REF-002 | ✅ |
| API-07-08 | POST | `/refund-items/{itemId}/retry` | O P0 | F-REF-002 / F-REF-005 / F-PAY-005 | ✅ |
| API-08-01 | GET | `/support-rooms` | M P0 | F-CHAT-001 / F-CHAT-006 | ✅ |
| API-08-02 | GET | `/support-rooms/{roomId}` | M P0 | F-CHAT-001 / F-CHAT-004 | ✅ |
| API-08-03 | GET | `/support-rooms/{roomId}/messages` | M P0 | F-CHAT-003 / F-CHAT-006 | ✅ |
| API-08-04 | GET | `/support-rooms/{roomId}/work-events` | M P0 | F-CHAT-004 | ✅ |
| API-08-05 | GET | `/admin/assignment-targets` | O P0 | F-CHAT-008 | ✗ |
| API-08-06 | POST | `/support-rooms/{roomId}/transfer` | O* P0 | F-CHAT-008 | ✗ |
| API-08-07 | POST | `/support-rooms/{roomId}/force-transfer` | O P0 | F-CHAT-008 | ✗ |
| API-08-08 | POST | `/support-rooms/general` | C P1 | F-CHAT-007 | ✗ |
| API-08-09 | POST | `/support-rooms/{roomId}/close` | O* P1 | F-CHAT-007 | ✗ |
| API-08-10 | PUT | `/support-rooms/{roomId}/read` | M P1 | F-CHAT-005 | ✗ |
| API-09-01 | GET | `/notifications` | M P0 | F-NOT-002 | ✅ |
| API-09-02 | GET | `/notifications/unread-count` | M P0 | F-NOT-002 | ✅ |
| API-09-03 | POST | `/notifications/acknowledge` | M P0 | F-NOT-002 | ✅ |
| API-09-04 | PUT | `/notifications/{id}/read` | M P1 | F-NOT-003 | ✗ |
| API-09-05 | PUT | `/notifications/read-all` | M P1 | F-NOT-003 | ✗ |
| API-09-06 | GET | `/admin/dashboard/pending` | O P0 | F-STAT-001 | ✅ |
| API-09-07 | GET | `/dashboard` | C P1 | F-STAT-003 | ✗ |
| API-09-08 | GET | `/admin/dashboard` | O P1 | F-STAT-004 | ✗ |
| API-09-09 | GET | `/admin/members` | O P1 | F-STAT-004 | ✗ |
| API-09-10 | GET | `/admin/bots` | O P1 | F-STAT-004 | ✗ |
| API-10-01 | GET | `/board/posts` | M P0 | F-BRD-001 | ✅ |
| API-10-02 | GET | `/board/posts/{postId}` | M P0 | F-BRD-001 | ✅ |
| API-10-03 | POST | `/admin/board/posts` | O P0 | F-BRD-002 / F-BRD-004 | ✅ |
| API-10-04 | PUT | `/admin/board/posts/{postId}` | O P0 | F-BRD-002 / F-BRD-004 | ✅ |
| API-10-05 | DELETE | `/admin/board/posts/{postId}` | O P0 | F-BRD-002 | ✅ |
| API-10-06 | GET | `/board/posts/{postId}/comments` | M P0 | F-BRD-003 | ✅ |
| API-10-07 | POST | `/board/posts/{postId}/comments` | M P0 | F-BRD-003 | ✅ |
| API-10-08 | DELETE | `/board/comments/{commentId}` | M P0 | F-BRD-003 | ✅ |

구현 열: ✅ 구현(dev 머지) · ◐ 일부 구현(차이는 부록 B) · ✗ 미구현. 표에 없는 구현 경로: `POST /auth/refresh`(API-02-10, JWT 부록), `GET /bots/{botId}/token-usage?days=30`(일별 사용량, #71, 부록 B.6), `GET /submissions/{submissionId}/file/content`(로컬 전용 열람, 부록 B), `GET /api/health`(헬스체크), STOMP `SEND /app/rooms/{roomId}/messages`(12장).
## 4. 계정 및 인증 API

**관련 문서** · [기능명세서 · 2.1 계정](./functional-spec.md#21-계정) · [업무 규칙 · 2.1 계정 및 탈퇴](./business-rules.md#21-계정-및-탈퇴) · [상세설계서 · 3. 인증·인가 및 회원 관리](./detailed-design.md#3-인증인가-및-회원-관리)

### API-02-01 — GET `/oauth2/authorization/google` (루트)

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | 공개 P0 |
| 요청 | OAuth 시작 |
| 응답 및 조건 | redirect |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-ACC-002](./functional-spec.md#f-acc-002-공통-google-로그인-p0) / [F-ACC-004](./functional-spec.md#f-acc-004-운영자-로그인-p0) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 · AC-32 · AC-62 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-02 — GET `/login/oauth2/code/google` (루트)

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | 공개 P0 |
| 요청 | 프레임워크 callback |
| 응답 및 조건 | 역할별 화면 redirect |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-ACC-002](./functional-spec.md#f-acc-002-공통-google-로그인-p0) / [F-ACC-004](./functional-spec.md#f-acc-004-운영자-로그인-p0) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 · AC-32 · AC-62 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-03 — GET `/auth/csrf`

> **구현(12-14): 만들지 않음.** CSRF 토큰은 Spring Security `csrf.spa()`가 응답마다 `XSRF-TOKEN` 쿠키(HttpOnly 꺼짐)로 내려 주고, 프론트 `apiClient`가 상태 변경 요청에 `X-XSRF-TOKEN` 헤더로 붙인다. 별도 발급 경로가 필요 없어 이 API는 폐기 후보다.

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | 미결정 |
| 요청 | 기존 경로 후보; 유지 여부 미결정 |
| 응답 및 조건 | 원본 계약: 기존 경로 후보; 유지 여부 미결정 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-ACC-002](./functional-spec.md#f-acc-002-공통-google-로그인-p0) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-04 — GET `/me`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | 없음 |
| 응답 및 조건 | MemberView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-ACC-003](./functional-spec.md#f-acc-003-필수정보-및-워크스페이스-p0) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 · AC-62 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-05 — PUT `/me/profile`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | email,name,phone |
| 응답 및 조건 | MemberView; 최초 workspace 원자 생성 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-ACC-003](./functional-spec.md#f-acc-003-필수정보-및-워크스페이스-p0) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 · AC-62 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-06 — POST `/auth/logout`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | 없음 |
| 응답 및 조건 | 204, 인증 및 WS 접근 차단. 구현(#66): Refresh 쿠키가 현재 인증과 일치하면 DB 인증 행을 폐기하고, 일치 여부와 관계없이 쿠키를 만료시킨다. 이미 연결된 STOMP를 끊는 처리는 아직 없다(#143, 부록 B.8) |
| 성공 상태 | 204 (조건 충돌 시 오류 계약 적용) |
| 기능 | [F-ACC-002](./functional-spec.md#f-acc-002-공통-google-로그인-p0) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-07 — PATCH `/me/profile`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | email,name,phone 선택 |
| 응답 및 조건 | MemberView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-ACC-005](./functional-spec.md#f-acc-005-회원정보-수정-p1) |
| 업무 규칙·완료 기준 | BR-ACC-01 · AC-37 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-02-08 — GET `/me/withdrawal-eligibility`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | 없음 |
| 응답 및 조건 | eligible, blockers[{type,botId,refId}], forfeitSummary{basicTokens,paidTokens,totalTokens} |
| 성공 상태 | 200 |
| 기능 | [F-ACC-006](./functional-spec.md#f-acc-006-회원-탈퇴-p1) |
| 업무 규칙·완료 기준 | BR-ACC-02 · BR-DATA-01 · AC-48 · AC-54 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 계약 (#70, 2026-12-27 대조)** — `blockers[].type` 코드와 의미

| type | 의미 |
|---|---|
| `OPEN_JOB` | 진행 중인 제작 업무가 있음 |
| `OPEN_REFUND` | 진행 중인 환불이 있음 |
| `PENDING_CHARGE` | 결과를 확인 중인 충전 결제가 있음 |
| `REFUNDABLE_CHARGE` | 사용하지 않아 환불할 수 있는 충전 건이 있음 |
| `SETTLEMENT_PENDING` | 환불이 끝난 챗봇에 정산되지 않은 충전 토큰이 남음 |

### API-02-09 — POST `/me/withdrawal`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | {agreeForfeit:true} |
| 응답 및 조건 | 204 또는 409; 신청 접수 및 재검증, 완료 시 JWT/STOMP 차단 |
| 성공 상태 | 204 (조건 충돌 시 오류 계약 적용) |
| 기능 | [F-ACC-006](./functional-spec.md#f-acc-006-회원-탈퇴-p1) |
| 업무 규칙·완료 기준 | BR-ACC-02 · BR-DATA-01 · AC-48 · AC-54 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 계약 (#70, 2026-12-27 대조)**

- 막는 조건이 없으면 바로 탈퇴를 완료하고 `204`와 함께 Refresh 쿠키를 만료시킨다. 남은 토큰은 원장에 `FORFEIT`로 남기고, 모든 챗봇을 `WITHDRAWN`으로 바꾸고, 인증 행을 폐기한다.
- 막는 조건이 있으면 신청만 접수(회원 상태 `WITHDRAWAL_REQUESTED`)하고 `409 WITHDRAWAL_BLOCKED`를 반환한다. 조건을 정리한 뒤 같은 요청을 다시 보내면 완료된다. 자동으로 완료되지는 않는다.
- 신청 후에는 신규 제작 신청과 충전 주문이 `409 WITHDRAWAL_REQUESTED`로 막힌다.

### 공통 처리 계약

- P0: 클라이언트와 운영자는 공통 Google OAuth/OIDC 로그인만 사용한다. 배포 담당자가 검증된 Google 발급자 및 고유 사용자 식별자(issuer + sub)로 운영자를 사전 등록하며, 신규 계정은 클라이언트(CLIENT) 권한만 부여한다. 이메일 일치로 권한을 부여하지 않고 운영자 등록·권한 변경 API는 제공하지 않는다. 일반 이메일·비밀번호 가입 및 로그인은 이번 개발 범위에서 제외한다. 클라이언트 이메일·이름·전화번호 필수, 최초 로그인 후 누락 정보 입력 및 완료 시 워크스페이스 중복 없이 생성.
- P0: 클라이언트당 워크스페이스 하나, 워크스페이스당 여러 챗봇. 비회원은 서비스 소개·공통 로그인 화면 접근 가능.
- P1: 회원정보 수정, 탈퇴 신청 및 서비스 이용 종료. 진행 중인 업무 및 환불 가능한 충전 건 처리 후 서비스 이용을 종료한다. 환불 불가 잔여 토큰은 포기 동의를 받는다. 모든 소유 챗봇을 강제 비활성화하고 설치 코드 이용 및 계정 접근을 차단한다. 기존 발급 JWT를 이용한 관리 API 및 STOMP 접근도 차단한다. 탈퇴 신청 전 확인창에 철회 불가를 안내하고 최종 확인 시에만 접수한다. 신청 후 철회할 수 없다. 접수 후 신규 제작·교체·충전을 제한하되 기존 서비스와 방문자 질문은 다른 이용 제한 조건에 따라 유지한다. 기존 업무·환불·로그인·마이페이지·문의·내역 조회는 완료 전까지 허용한다.
- P3: 탈퇴 데이터 삭제·비식별화 자동화, 법정 보존 데이터 분리 자동화, 백업 복원 시 삭제 데이터 재처리 및 재가입 정책. 실제 개인정보 처리 의무는 개발 우선순위와 별개로 준수한다.
- P3: 일반 회원가입·로그인, 이메일 인증 및 비밀번호 재설정 제외.

## 5. 제작·자료·견적 API

**관련 문서** · [기능명세서 · 2.2 신청·자료](./functional-spec.md#22-신청자료) · [상세설계서 · 4. 제작·자료 제출·견적](./detailed-design.md#4-제작자료-제출견적) · [ERD · 4.8 `production_jobs` — APP/REP](./erd.md#48-production_jobs--apprep) · [기능명세서 · 2.3 견적](./functional-spec.md#23-견적) · [업무 규칙 · 2.4 견적](./business-rules.md#24-견적) · [ERD · 4.11 `quotes` — QUO](./erd.md#411-quotes--quo)

### API-03-01 — POST `/production-jobs`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | {} |
| 응답 및 조건 | JobView,roomId (자동 생성); 진행 INITIAL 존재 시 409 INITIAL_JOB_EXISTS |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-001](./functional-spec.md#f-app-001-제작-신청-p0) |
| 업무 규칙·완료 기준 | BR-SUB-01 · AC-38 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-02 — GET `/production-jobs`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | status,kind,cursor,limit |
| 응답 및 조건 | JobView 목록(소유/전체). 운영자 항목은 `customerName`·`siteName` 추가 (#36) |
| 성공 상태 | 200 |
| 기능 | [F-APP-007](./functional-spec.md#f-app-007-운영자-제작-상세-p0) / [F-APP-001](./functional-spec.md#f-app-001-제작-신청-p0) |
| 업무 규칙·완료 기준 | BR-APP-01 · AC-65 · BR-SUB-01 · AC-38 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**#36 계약 (2026-12-14 합의 반영)**

- 조회 범위: 운영자는 담당 여부와 관계없이 전체 작업, 고객은 본인 워크스페이스 작업만 조회한다. 고객 응답은 기존 `JobView`를 유지한다(#33).
- 요청: 두 역할 모두 `status`·`kind`·`cursor`·`limit`. `status`는 원본 업무 상태(`ProductionJobStatus`) 기준으로 필터링한다.
- 정렬·페이지: `createdAt DESC, id DESC`, `limit` 기본 30·허용 1~100. `data`는 `{items, nextCursor}`, 마지막 페이지의 `nextCursor`는 `null`, 결과가 없으면 `{"items":[],"nextCursor":null}`.
- 다른 조회 범위·필터에서 발급된 커서 또는 형식이 잘못된 커서는 `400 VALIDATION_FAILED`.
- 운영자 목록 항목은 `JobView`와 같은 수준에 `customerName`·`siteName`을 추가한다(14.2 "#36 1차 배포 DTO").

### API-03-03 — GET `/production-jobs/{jobId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | 없음 |
| 응답 및 조건 | JobDetail (역할별 필드) |
| 성공 상태 | 200 |
| 기능 | [F-APP-007](./functional-spec.md#f-app-007-운영자-제작-상세-p0) |
| 업무 규칙·완료 기준 | BR-APP-01 · AC-65 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**#36 계약 (2026-12-14 합의 반영)**

- 접근: 운영자는 담당 여부와 관계없이 조회, 고객은 본인 워크스페이스 작업만 조회. 타 고객 작업과 미존재 작업은 같은 `404 RESOURCE_NOT_FOUND`.
- 응답 `data`: `JobView` 공통 필드 + `latestSubmission`·`latestQuote`·`pendingOrder`·`allowedActions`. 운영자 응답은 `paymentSummary`를 추가한다(필드·`null` 규칙은 14.2 "#36 1차 배포 DTO").
- `displayStatus`는 목록과 상세가 같은 규칙으로 계산하며, 견적 만료와 결제 결과 미확정이 겹치면 `결제 확인 중`을 반환한다.
- `allowedActions`는 요청자 역할·담당 여부·작업 상태와 해당 변경 API의 선행 조건을 반영한다. 미배정 작업의 최초 처리 가능 여부도 변경 API 규칙을 따른다.
- 부수 효과 없음: 두 GET 요청(03-02·03-03)은 담당 배정, 업무 상태 변경, 이력 기록, `WORK_CHANGED` 발행 없이 응답한다.
- 생성·검수 요약과 `workEvents`는 1차 응답에서 키를 생략하고 #79에서 제공한다(업무 카드 이력은 API-08-04 사용).

#### #281 견적·결제 허용 동작 확장

`allowedActions`는 현재 제작 작업의 상태, 요청자 권한, 견적 상태 및 유효기간, 결제 주문 상태를 반영한 업무 동작 코드 배열이다.

| 동작 코드 | 역할 | 노출 조건 |
|---|---|---|
| `REQUEST_SUBMISSION` | 운영자 | 담당 또는 미배정 작업이며 `CONSULTING` 상태 |
| `REQUEST_REVISION` | 운영자 | 담당 또는 미배정 작업이며 `REVIEWING` 상태이고 현재 제출본 ID가 존재 |
| `SUBMIT_MATERIALS` | 고객 | 본인 작업이며 `SUBMISSION_REQUIRED` 또는 `REVISION_REQUIRED` 상태 |
| `CANCEL_JOB` | 고객 | 본인 작업이며 결제 전 취소 가능 상태이고 확정 결제 및 미확정 주문이 없음 |
| `REGISTER_QUOTE` | 운영자 | 담당 또는 미배정 작업이며 `REVIEWING` 상태, 유효한 현재 제출본 존재, 기존 견적 및 미확정 주문 없음, 테스트 질문 검토 조건 충족 |
| `AGREE_QUOTE` | 고객 | 본인 작업이며 `QUOTED` 상태, 현재 견적이 `OFFERED` 상태이고 견적 유효기간 이내 |
| `CREATE_PAYMENT_ORDER` | 고객 | 본인 작업이며 `QUOTED` 상태, 현재 견적이 `AGREED` 상태이고 견적 유효기간 이내이며 신규 주문 생성 제한 조건을 충족 |
| `CONTINUE_PAYMENT` | 고객 | 본인 작업의 현재 견적에 연결된 주문이 `CREATED` 상태이고 진행 슬롯이 1, 승인 시작 기록 없음, 주문 유효시간 이내 |
| `CHECK_PAYMENT_RESULT` | 고객 | 본인 작업에 연결된 `PENDING` 또는 `UNKNOWN` 주문의 PG 결과 대조 가능 |
| `MARK_IMPOSSIBLE` | 운영자 | 담당 또는 미배정 작업이며 제작 결제가 있고 제작 불가 판정이 가능한 상태(API-05-09) (#80) |
| `WITHDRAW_IMPOSSIBLE` | 운영자 | 담당 또는 미배정 작업이며 `IMPOSSIBLE` 상태이고 자동 등록된 환불이 `REQUESTED` 또는 `APPROVED`(PG 실행 전) (#80) |

견적 등록에 필요한 테스트 질문 검토 조건은 다음과 같다.

- 활성 고객 질문이 5개 이상 존재한다.
- 모든 활성 고객 질문에 기대 페이지가 설정되어 있다.
- 활성 범위 밖 질문이 정확히 2개 존재한다.
- 활성 범위 밖 질문에는 기대 페이지가 설정되어 있지 않다.
- 검토 조건 미충족 시에도 작업 상세를 조회할 수 있으며 `REGISTER_QUOTE`를 생략한다.

결제 허용 동작의 시간 및 주문 상태 규칙은 다음과 같다.

- 견적 유효기간은 등록 시점부터 7일이며 서버 `Clock` 기준 `now < expiresAt`일 때 유효하다.
- 결제 주문 유효시간은 생성 시점부터 30분이며 서버 `Clock` 기준 `now <= expiresAt`일 때 최초 승인을 시작할 수 있다.
- 유효기간 내 생성한 기존 주문에는 주문의 별도 유효시간을 적용한다.
- 현재 견적의 만료된 미승인 `CREATED` 주문은 신규 주문 생성 트랜잭션에서 만료 처리 및 진행 슬롯 해제가 가능하다.
- 승인 시작 기록이 있거나 `PENDING`, `UNKNOWN` 상태인 미확정 주문은 신규 주문 생성을 제한한다.
- 견적 또는 주문 유효시간이 지나도 `PENDING`, `UNKNOWN` 주문의 PG 결과 대조를 허용한다.
- `FAILED`로 확정되어 진행 슬롯이 해제된 주문은 신규 주문 생성을 제한하지 않는다. 신규 주문은 현재 견적의 유효 조건을 충족해야 한다.

비담당 운영자에게는 빈 `allowedActions` 배열을 반환한다. 미배정 작업의 최초 유효 조작은 허용하며 실제 담당 배정은 변경 API에서 수행한다.

상세 조회는 읽기 전용으로 처리한다. 담당 배정, 주문 만료 처리, 상태 변경, 이력 저장 및 `WORK_CHANGED` 발행은 발생하지 않는다. 실제 변경 API는 요청자의 소유권, 역할, 담당 여부, 상태 및 유효기간을 다시 검증한다.

### API-03-04 — POST `/production-jobs/{jobId}/submission-request`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | {} |
| 응답 및 조건 | JobView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-002](./functional-spec.md#f-app-002-자료-제출-요청-p0) |
| 업무 규칙·완료 기준 | BR-SUB-01 · AC-38 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-05 — POST `/production-jobs/{jobId}/submissions`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | multipart file,metadata |
| 응답 및 조건 | SubmissionView,roomId |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-003](./functional-spec.md#f-app-003-자료-제출-p0) / [F-APP-005](./functional-spec.md#f-app-005-보완-요청재제출-p0) |
| 업무 규칙·완료 기준 | BR-SUB-02 · BR-SUB-03 · BR-SUB-04 · AC-1 · AC-38 · AC-39 · BR-GEN-05 · AC-41 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-06 — GET `/production-jobs/{jobId}/submissions`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | cursor |
| 응답 및 조건 | SubmissionView 목록 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-004](./functional-spec.md#f-app-004-자료-조회검토-p0) |
| 업무 규칙·완료 기준 | BR-SUB-03 · BR-OPS-02 · AC-39 · AC-68 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-07 — GET `/submissions/{submissionId}/file`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | 없음 |
| 응답 및 조건 | url,expiresAt (5분; 소유/업무 검증) |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-004](./functional-spec.md#f-app-004-자료-조회검토-p0) |
| 업무 규칙·완료 기준 | BR-SUB-03 · BR-OPS-02 · AC-39 · AC-68 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-08 — PUT `/submissions/{submissionId}/test-questions`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | questions[{id?,text,kind,expectedPages,enabled}] |
| 응답 및 조건 | 질문 목록; 검토 중/결제 후 보완 검토 중/검수 중, 실행 중 제외 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-004](./functional-spec.md#f-app-004-자료-조회검토-p0) / [F-GEN-005](./functional-spec.md#f-gen-005-자동-테스트-p0) |
| 업무 규칙·완료 기준 | BR-SUB-03 · BR-OPS-02 · AC-39 · AC-68 · BR-GEN-02 · AC-7 · AC-8 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-09 — POST `/production-jobs/{jobId}/revision-request`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | reason |
| 응답 및 조건 | JobView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-005](./functional-spec.md#f-app-005-보완-요청재제출-p0) / [F-GEN-009](./functional-spec.md#f-gen-009-결제-후-보완-p0) |
| 업무 규칙·완료 기준 | BR-SUB-03 · BR-GEN-05 · AC-39 · AC-41 · AC-67 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-10 — POST `/production-jobs/{jobId}/paid-revision-complete`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | submissionId |
| 응답 및 조건 | runId,status (202); PAID_REVISION_REVIEW만 |
| 성공 상태 | 202 (원본에 미확정 표시가 있으면 보류) |
| 기능 | [F-GEN-009](./functional-spec.md#f-gen-009-결제-후-보완-p0) |
| 업무 규칙·완료 기준 | BR-GEN-05 · AC-41 · AC-67 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-11 — POST `/production-jobs/{jobId}/cancel`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | reason(선택) |
| 응답 및 조건 | JobView; 결제 전만 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-APP-006](./functional-spec.md#f-app-006-신청-취소-p0) |
| 업무 규칙·완료 기준 | BR-QTE-02 · BR-PAY-02 · AC-41 · AC-49 · AC-63 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-03-12 — POST `/production-jobs/{jobId}/quotes`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | submissionId,amount,reason |
| 응답 및 조건 | QuoteView; 최초 견적 등록으로 검토 통과 확정 / 새 견적 |
| 성공 상태 | 201 |
| 기능 | [F-QUO-001](./functional-spec.md#f-quo-001-견적-등록-p0) / [F-QUO-003](./functional-spec.md#f-quo-003-견적-변경만료재안내-p0) |
| 업무 규칙·완료 기준 | BR-QTE-01 · AC-2 · AC-3 · BR-QTE-02 · BR-QTE-03 · BR-PAY-02 · AC-40 · AC-63 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**#37 최초 등록 계약 (2026-12-14 합의 반영)**

- 최초 등록 조건: 작업 상태가 `REVIEWING`이고 요청의 `submissionId`가 해당 작업의 `current_submission_id`와 일치해야 한다. 충족하지 않으면 `409 INVALID_STATE`.
- 성공 처리: `201 QuoteView`. 같은 트랜잭션에서 7일 유효한 `OFFERED` 견적을 저장하고 현재 견적 참조(`current_quote_id`)를 갱신하며 작업을 `REVIEWING → QUOTED`로 전이하고 `QUOTE_REGISTERED` 카드 이력을 기록한다. 최초 견적 등록 성공으로 해당 제출본의 검토 통과를 확정한다.
- 새 견적(변경·만료 후 재등록) 계약은 #73의 기존 범위를 따른다.
- 구현(2026-12-27 대조): 이미 견적이 있는 작업은 만료됐더라도 새 견적을 등록할 수 없고 `409 INVALID_STATE`를 반환한다(재등록은 #73에서 구현 예정). 미확정 결제가 있으면 `409 PAYMENT_PENDING`이다. 고객에게는 `QUOTE_OFFERED` 알림을 한 번 보낸다.

### API-03-13 — GET `/production-jobs/{jobId}/quotes`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | 없음 |
| 응답 및 조건 | QuoteView 목록 |
| 성공 상태 | 200 |
| 기능 | [F-QUO-003](./functional-spec.md#f-quo-003-견적-변경만료재안내-p0) |
| 업무 규칙·완료 기준 | BR-QTE-02 · BR-QTE-03 · BR-PAY-02 · AC-3 · AC-40 · AC-63 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 최신순 전체 목록이며 페이지를 나누지 않는다.

### API-03-14 — POST `/quotes/{quoteId}/agree`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | {} |
| 응답 및 조건 | QuoteView; 최신 유효 견적만 |
| 성공 상태 | 200 |
| 기능 | [F-QUO-002](./functional-spec.md#f-quo-002-견적-동의-p0) |
| 업무 규칙·완료 기준 | BR-QTE-01 · BR-QTE-02 · AC-40 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 같은 견적에 다시 동의하면 이력을 추가하지 않고 현재 견적을 그대로 돌려준다. 이전 견적은 `409 QUOTE_INVALIDATED`, 기간이 지난 견적은 `409 QUOTE_EXPIRED`이다. 7일이 지난 견적은 1분마다 도는 `QuoteExpiryScheduler`가 `EXPIRED`로 바꾼다.

### API-03-15 — POST `/bots/{botId}/replacement-jobs`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | {} |
| 응답 및 조건 | JobView,roomId; 기존 방 재사용 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-REP-001](./functional-spec.md#f-rep-001-pdf-교체-신청-p1) |
| 업무 규칙·완료 기준 | BR-REP-01 · AC-43 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### 공통 처리 계약

- P0: 제작 신청 즉시 상담방 자동 생성. 1:1 상담 필수. 운영자 제출 요청 이후에만 전용 제출 페이지 접근 가능.
- P0: 텍스트형 PDF 1개, 최대 20MB·100페이지, 실제 PDF 파일 형식 및 텍스트 추출 가능 여부 검사. 사이트명, 공식 연락처 또는 문의 링크, 테스트 질문 5개 이상을 함께 제출한다. OCR은 제외.
- P0: 제출 완료 후 기존 채팅방으로 복귀한다. 운영자는 PDF 및 제출 정보를 조회하고 테스트 질문을 추가·수정할 수 있다. PDF 본문은 운영자가 직접 수정하지 않는다.
- P0: 최초 제출 후 운영자 보완 요청이 있을 때만 재제출 가능. 보완 사유 직접 입력 및 재제출 버튼 제공. 횟수 제한 없음. 모든 제출본과 정보 이력 보존. 자료 보강이 필요하면 운영자가 보완을 요청한다. 고객이 재제출하면 작업은 다시 `REVIEWING`이 된다. 최초 견적 등록 성공으로 해당 제출본의 검토 통과를 확정한다(#37). 결제 전 미확정 주문이 없는 경우 클라이언트 신청 취소 가능.
- PDF 원본은 비공개 S3, DB에는 키·파일명·크기·쪽수·SHA-256·시각 등 메타데이터 저장.
- P0: 진행 중 최초 제작은 워크스페이스당 한 건만 허용하며 기존 챗봇 관리는 가능하다. 발급 챗봇이 없으면 빈 목록을 안내한다. 최초 신청은 workspace 락 아래 INITIAL 비종료 작업 조회 후 bot/room/job 원자 생성. 진행 중이면 409 INITIAL_JOB_EXISTS 및 본인 기존 jobId 안내. COMPLETED/CANCELED/REFUNDED만 종료로 간주. 교체는 별도 bot 단위 제한.
- 공식 문의처는 연락처 텍스트 또는 절대 HTTP/HTTPS URL 중 하나 이상 필수이며 프론트엔드·백엔드에서 검증한다. 전화번호·이메일은 텍스트로 입력하며 서버에서 URL을 호출하지 않는다.

- P0: 운영자가 최종 금액과 산정 사유를 직접 등록한다. 고정 가격표는 추후 확정. 견적은 검토한 제출 버전과 연결한다.
- P0: 채팅방 견적 카드 및 사이트 알림. 별도 견적 동의 후 결제 가능. 견적 유효기간 7일, 만료 시 업무 카드의 견적 재안내 요청 버튼으로 기존 상담 메시지 전송(별도 API·요청 상태 없음), 운영자가 새 견적 등록 후 클라이언트 재동의.
- P0: 결제 전(진행 결제 없음) 견적 협의 및 자료 변경 시 기존 견적 무효화, 이력 보존, 최신 유효 견적만 결제 가능. 자료 변경 시 재검토 후 새 견적 등록. 새 견적은 다시 동의하도록 한다.


## 6. 결제 및 PG API

**관련 문서** · [기능명세서 · 2.4 결제](./functional-spec.md#24-결제) · [업무 규칙 · 2.5 결제](./business-rules.md#25-결제) · [상세설계서 · 6. 결제 및 PG 연동](./detailed-design.md#6-결제-및-pg-연동)

### API-04-01 — POST `/quotes/{quoteId}/payment-orders`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | {} |
| 응답 및 조건 | OrderView |
| 성공 상태 | 201 |
| 기능 | [F-PAY-001](./functional-spec.md#f-pay-001-제작-주문-및-결제-p0) / [F-REP-002](./functional-spec.md#f-rep-002-교체-견적결제생성-p1) |
| 업무 규칙·완료 기준 | BR-PAY-01 · BR-PAY-02 · AC-3 · AC-4 · AC-63 · BR-REP-01 · BR-REP-02 · AC-26 · AC-43 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**#37·#38 신규 제작 주문 검증 계약 (2026-12-14 합의 반영)**

작업 소유 고객은 현재 견적이 `AGREED`이고 서버 현재 시각이 견적 만료 시각보다 이른 경우에 신규 제작 주문을 생성할 수 있다. 주문 금액과 통화는 서버가 검증한 견적에서 가져온다.

| 조건 | 응답 |
|---|---|
| 요청 견적이 현재 견적이 아니거나 `INVALIDATED` 상태 | `409 QUOTE_INVALIDATED` |
| 현재 견적이 `EXPIRED` 상태이거나 `now >= expiresAt` | `409 QUOTE_EXPIRED` |
| 현재 견적이 기간 내이지만 아직 `OFFERED` 상태 (미동의) | `409 INVALID_STATE` |
| 미확정 주문이 있어 신규 주문을 만들 수 없음 | `409 PAYMENT_PENDING` |

미동의 견적의 `INVALID_STATE`는 #38의 API 계약과 테스트에 포함한다. 이미 생성된 주문의 승인·대조에는 주문의 별도 유효시간(30분)과 기존 PG 처리 계약을 적용한다. 호출 위치는 [상세설계 6장](./detailed-design.md#6-결제-및-pg-연동).

### API-04-02 — GET `/token-products`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | 없음 |
| 응답 및 조건 | products[{code,quantity,amount,currency}] |
| 성공 상태 | 200 |
| 기능 | [F-TOK-002](./functional-spec.md#f-tok-002-충전-p0) |
| 업무 규칙·완료 기준 | BR-TOK-03 · AC-24 · AC-51 · AC-52 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-04-03 — POST `/bots/{botId}/token-orders`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | productCode |
| 응답 및 조건 | OrderView |
| 성공 상태 | 201 |
| 기능 | [F-TOK-002](./functional-spec.md#f-tok-002-충전-p0) |
| 업무 규칙·완료 기준 | BR-TOK-03 · AC-24 · AC-51 · AC-52 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 챗봇이 발급 완료 상태가 아니거나 환불로 막혀 있으면 409, 탈퇴를 신청한 회원은 `409 WITHDRAWAL_REQUESTED`이다. 같은 챗봇에 결제하지 않은 충전 주문이 여러 개 생기는 것은 막지 않는다.

### API-04-04 — GET `/payment-orders/{orderId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | 없음 |
| 응답 및 조건 | OrderView |
| 성공 상태 | 200 |
| 기능 | [F-PAY-001](./functional-spec.md#f-pay-001-제작-주문-및-결제-p0) / [F-PAY-003](./functional-spec.md#f-pay-003-최소-결제-조회-p0) |
| 업무 규칙·완료 기준 | BR-PAY-01 · BR-PAY-02 · AC-3 · AC-4 · AC-63 · BR-PAY-03 · AC-47 · AC-67 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 운영자 응답에는 `customerId`·`customerName`·`productionJobId`를 채운다(결제 상세 O10용, #370).

- `customerId`: 주문한 챗봇이 속한 워크스페이스 소유자의 회원 ID. 제작 주문과 토큰 충전 주문 모두 같다.
- `customerName`: 조회 시점의 이름. 이름이 없거나 탈퇴한 회원이면 항목을 생략한다.
- `productionJobId`: 주문에 저장된 견적으로 찾은 제작 작업 ID. 토큰 충전 주문처럼 연결된 작업이 없으면 `null`이다.
- 고객 본인 조회와 주문 생성 응답에서는 `customerId`·`customerName` 항목을 생략하고 `productionJobId`는 `null`이다.

### API-04-05 — POST `/payment-orders/{orderId}/confirm`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | {paymentToken?} |
| 응답 및 조건 | OrderView (수동 승인 요청 또는 기존 결과 대조; 202 미확정; 정확한 공급자 필드 검증 조건) |
| 성공 상태 | 200(결과 확정), 202(PG 결과 미확정) |
| 기능 | [F-PAY-002](./functional-spec.md#f-pay-002-결제-검증웹훅-p0) / [F-PAY-005](./functional-spec.md#f-pay-005-지연-결제-복구-p0) |
| 업무 규칙·완료 기준 | BR-PAY-01 · BR-PAY-02 · AC-4 · AC-5 · AC-24 · AC-63 · AC-63b · AC-63c · BR-REF-03 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 승인이 거절되면 `409 PAYMENT_APPROVAL_FAILED`, PG 거래 정보가 주문과 맞지 않으면 `409 PAYMENT_CONFIRMATION_REJECTED`, 30분이 지난 주문은 `409 ORDER_EXPIRED`이다. 포트원 설정이 없는 환경은 `503 PAYMENT_GATEWAY_UNAVAILABLE`이다. 이미 승인을 시작한 주문에 `paymentToken` 없이 다시 보내면 PG 결과만 조회한다. 30분이 지난 주문은 PG 승인을 호출하지 않는다. 유효한 승인 기록 없이 PG에서 성공한 결제(지연 결제)를 기록하고 환불을 등록하는 처리는 없다(#75, [단계별 상태](./functional-spec.md#f-pay-005-지연-결제-복구-p0)).

### API-04-06 — POST `/webhooks/portone`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | S P0 |
| 요청 | 원문+서명 헤더 |
| 응답 및 조건 | 2xx 수신/중복; 검증 실패 4xx, 일시 실패 5xx |
| 성공 상태 | 204 |
| 기능 | [F-PAY-002](./functional-spec.md#f-pay-002-결제-검증웹훅-p0) / [F-PAY-005](./functional-spec.md#f-pay-005-지연-결제-복구-p0) |
| 업무 규칙·완료 기준 | BR-PAY-01 · BR-PAY-02 · AC-4 · AC-5 · AC-24 · AC-63 · AC-63b · AC-63c · BR-REF-03 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 서명이 틀리거나 형식이 잘못되면 400, 결과를 아직 확정할 수 없으면 `503 WEBHOOK_PROCESSING_UNAVAILABLE`로 응답해 포트원이 다시 보내게 한다. 처리하는 유형은 `Transaction.Paid`와 `Transaction.Failed`뿐이고, 같은 이벤트는 한 번만 반영한다. 승인 전에 먼저 도착한 웹훅은 503이 될 수 있다(재전송으로 처리됨). 결제창을 닫아 승인이 시작되지 않은 주문의 실패 웹훅도 503으로 응답해 포트원이 같은 알림을 반복해서 보낸다(3차 통합 테스트에서 확인, 결제·토큰 영향 없음, 정상 수신으로 바꾸는 후속 작업 필요). 유효한 승인 기록이 없는 결제 성공 웹훅은 다시 보내도 503이며, 결제 행이나 환불 요청을 만들지 않는다(#75).

### API-04-07 — GET `/payments`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | cursor,limit; P1 kind,status,기간 |
| 응답 및 조건 | PaymentView 목록. refundRequestId(nullable): 가장 최근 환불 요청 ID, 환불 상세(C12) 링크용. 반려 포함, 고객 취소·판정 철회된 요청은 제외. 제작비 환불로 막힌 충전 결제는 그 환불 요청 ID |
| 성공 상태 | 200 |
| 기능 | [F-PAY-003](./functional-spec.md#f-pay-003-최소-결제-조회-p0) / [F-PAY-004](./functional-spec.md#f-pay-004-전체-결제환불-내역-p1) |
| 업무 규칙·완료 기준 | BR-PAY-03 · AC-47 · AC-67 · BR-PAY-01 · BR-PAY-02 · AC-29 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-04-08 — GET `/payments/{paymentId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | 없음 |
| 응답 및 조건 | PaymentView. refundRequestId(nullable): 가장 최근 환불 요청 ID, 환불 상세(C12) 링크용. 반려 포함, 고객 취소·판정 철회된 요청은 제외. 제작비 환불로 막힌 충전 결제는 그 환불 요청 ID |
| 성공 상태 | 200 |
| 기능 | [F-PAY-003](./functional-spec.md#f-pay-003-최소-결제-조회-p0) |
| 업무 규칙·완료 기준 | BR-PAY-03 · AC-47 · AC-67 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-04-09 — POST `/admin/payment-orders/{orderId}/reconcile`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | {} |
| 응답 및 조건 | OrderView; 서버 조회만 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-PAY-002](./functional-spec.md#f-pay-002-결제-검증웹훅-p0) / [F-PAY-005](./functional-spec.md#f-pay-005-지연-결제-복구-p0) |
| 업무 규칙·완료 기준 | BR-PAY-01 · BR-PAY-02 · AC-4 · AC-5 · AC-24 · AC-63 · AC-63b · AC-63c · BR-REF-03 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 아직 구현하지 않았다(#75). 미확정 결제는 고객의 API-04-05 재호출이나 웹훅으로만 확정된다.

### 공통 처리 계약

- P0: 운영자가 최종 금액과 산정 사유를 직접 등록한다. 고정 가격표는 추후 확정. 견적은 검토한 제출 버전과 연결한다.
- P0: 채팅방 견적 카드 및 사이트 알림. 별도 견적 동의 후 결제 가능. 견적 유효기간 7일, 만료 시 업무 카드의 견적 재안내 요청 버튼으로 기존 상담 메시지 전송(별도 API·요청 상태 없음), 운영자가 새 견적 등록 후 클라이언트 재동의.
- P0: 결제 전(진행 결제 없음) 견적 협의 및 자료 변경 시 기존 견적 무효화, 이력 보존, 최신 유효 견적만 결제 가능. 자료 변경 시 재검토 후 새 견적 등록. 새 견적은 다시 동의하도록 한다.
- P0: 포트원 V2 테스트 결제, 카드 및 간편결제 목표. 유효기간 내 실패 결제 재시도 가능. 서버에서 주문·금액·통화·완료 상태 확인, 검증된 웹훅과 콜백의 공통 확정 로직, 중복 처리 방지.
- P0: 최초 제작·토큰 충전 결제. P1: PDF 교체 결제, 결제·환불 내역 조회. 환불 신청에 필요한 최소 결제 조회(상품·유형·일시·금액·상태·환불 가능 여부 및 신청 진입)는 P0에 포함한다.
- P0: 유효 견적에 동의한 주문의 결제 유효시간은 초기 30분이다. PG 결과 확정 전 견적 변경·신청 취소를 제한한다. 포트원 V2 수동 승인(선택 PG 채널 기술 검증 조건)을 사용한다. 서버가 유효 주문을 잠금 내 검증하고 expires_at 이하 시각에 승인 처리를 확정·기록한 뒤 락 밖에서 승인 API를 호출한다. 해당 승인에 대한 PG 성공 및 거래 정보 일치 확인 시 정상 반영한다(웹훅 지연 무관). 유효한 승인 확정 기록 없이 승인된 지연 결제는 결제 기록만 남기고 제작·충전 미반영, LATE_PAID 및 LATE_PAYMENT 환불 요청을 중복 없이 등록하고 운영자에게 알린다. 활성 운영자 승인 후 전액 환불하며 반려·고객 취소 불가. 환불 완료 확인 전 동일 제작·교체 작업 및 동일 챗봇 충전의 해당 범위 신규 결제 차단. 다른 챗봇은 허용한다. UNKNOWN은 대조만, 확정 실패만 재시도. 미확정 주문은 시간만으로 종료하지 않는다. 환불 완료 후 유효 견적이면 재결제, 아니면 새 견적; 충전은 새 주문. PG 지원 미확인 또는 미지원 시 구현 보류 및 대체 정책 별도 승인.
지연 결제 발생 시 고객에게 미반영 및 환불 대기 안내, 운영자에게 승인 필요 알림을 제공한다. 환불 완료 전 해당 결제 버튼을 제한하고 운영자 환불 상세에서 승인·대조·확정 실패 재시도를 제공하되 반려는 제공하지 않는다.
- 웹훅 RECEIVED/PROCESSING/PROCESSED/FAILED 상태 분리, 미완료 재처리(재기동 PROCESSING 복구), 성공 반영과 처리 완료 동일 TX.
- 결제 조회 productName은 주문 스냅샷을 제공한다.

## 7. RAG 생성·검수 API

**관련 문서** · [기능명세서 · 2.5 RAG 생성·검수](./functional-spec.md#25-rag-생성검수) · [업무 규칙 · 2.6 RAG 생성 및 검수](./business-rules.md#26-rag-생성-및-검수) · [상세설계서 · 7. RAG 생성 및 자동 테스트](./detailed-design.md#7-rag-생성-및-자동-테스트)

### API-05-01 — GET `/production-jobs/{jobId}/generation-runs`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | cursor |
| 응답 및 조건 | GenerationRun 목록 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-GEN-001](./functional-spec.md#f-gen-001-생성-작업-등록실행-p0) |
| 업무 규칙·완료 기준 | BR-GEN-03 · AC-5 · AC-11 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-05-02 — POST `/production-jobs/{jobId}/generation-retry`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | {chunkSize?,chunkOverlap?} |
| 응답 및 조건 | runId,status (202) |
| 성공 상태 | 202 (원본에 미확정 표시가 있으면 보류) |
| 기능 | [F-GEN-007](./functional-spec.md#f-gen-007-실패-재시도-p0) |
| 업무 규칙·완료 기준 | BR-GEN-03 · AC-11 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-05-03 — GET `/production-jobs/{jobId}/test-runs`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | cursor |
| 응답 및 조건 | TestRun 목록 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-GEN-005](./functional-spec.md#f-gen-005-자동-테스트-p0) |
| 업무 규칙·완료 기준 | BR-GEN-02 · AC-7 · AC-8 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-05-04 — GET `/test-runs/{runId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | 없음 |
| 응답 및 조건 | TestRun,results |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-GEN-005](./functional-spec.md#f-gen-005-자동-테스트-p0) |
| 업무 규칙·완료 기준 | BR-GEN-02 · AC-7 · AC-8 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-05-05 — PUT `/production-jobs/{jobId}/candidate-settings`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | retrievalSettings |
| 응답 및 조건 | settingId; candidate_setting_id 갱신, 검수 후보만 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-GEN-006](./functional-spec.md#f-gen-006-설정-조정재테스트-p0) |
| 업무 규칙·완료 기준 | BR-GEN-03 · AC-9 · AC-42 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-05-06 — POST `/production-jobs/{jobId}/test-runs`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | {} |
| 응답 및 조건 | runId,status (202) |
| 성공 상태 | 202 (원본에 미확정 표시가 있으면 보류) |
| 기능 | [F-GEN-005](./functional-spec.md#f-gen-005-자동-테스트-p0) / [F-GEN-006](./functional-spec.md#f-gen-006-설정-조정재테스트-p0) |
| 업무 규칙·완료 기준 | BR-GEN-02 · AC-7 · AC-8 · BR-GEN-03 · AC-9 · AC-42 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-05-07 — POST `/production-jobs/{jobId}/inspection-questions`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | question |
| 응답 및 조건 | outcome, answer, reason, sources[{chunkId,page,title,excerpt}] |
| 성공 상태 | 200 |
| 기능 | [F-GEN-008](./functional-spec.md#f-gen-008-검수-채팅근거-조회-p0) |
| 업무 규칙·완료 기준 | BR-GEN-04 · AC-42 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 작업이 `INSPECTION` 상태이고 최신 자동 테스트가 통과했을 때만 쓸 수 있다. 근거 본문은 200자까지 보여 준다. 고객 토큰과 질문 통계는 바뀌지 않는다.

### API-05-08 — POST `/production-jobs/{jobId}/approve`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0/P1 교체 |
| 요청 | {manualInspectionConfirmed:true} |
| 응답 및 조건 | {job:JobView, botId, activeVersionId} |
| 성공 상태 | 200 |
| 기능 | [F-GEN-010](./functional-spec.md#f-gen-010-최초-최종-승인-p0) / [F-REP-003](./functional-spec.md#f-rep-003-교체-승인버전-전환-p1) |
| 업무 규칙·완료 기준 | BR-GEN-04 · AC-10 · AC-19 · AC-42 · BR-REP-02 · AC-26 · AC-43 · AC-44 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 최신 테스트가 통과하지 않았거나 테스트 뒤 질문·설정·제출본이 바뀌었으면 `409 TEST_NOT_PASSED`, 두 번째 승인은 `409 INVALID_STATE`이다.

### API-05-09 — POST `/production-jobs/{jobId}/impossible`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | reason |
| 응답 및 조건 | {job:JobView, refundRequestId} |
| 성공 상태 | 200 |
| 기능 | [F-GEN-011](./functional-spec.md#f-gen-011-제작-불가-판정-p0) |
| 업무 규칙·완료 기준 | BR-GEN-05 · BR-REF-06 · AC-64 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 결제한 최초 제작 작업이 `PAID`, `GENERATING`, `TESTING`, `GENERATION_FAILED`, `TEST_FAILED`, `INSPECTION`, `PAID_REVISION_REVIEW` 중 하나일 때만 판정할 수 있다. 환불 요청은 판정 회차마다 한 번 자동 등록되고, PG 환불은 운영자가 따로 승인해야 실행된다. 고객 알림에는 판정 사유를 넣지 않는다.

### API-05-10 — POST `/production-jobs/{jobId}/impossible-withdrawal`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | reason |
| 응답 및 조건 | JobView; PG 시작 전만 |
| 성공 상태 | 200 |
| 기능 | [F-GEN-011](./functional-spec.md#f-gen-011-제작-불가-판정-p0) |
| 업무 규칙·완료 기준 | BR-GEN-05 · BR-REF-06 · AC-64 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### 공통 처리 계약

- P0: 결제 검증 후 자동 생성 작업 한 건 등록. PDF 페이지 보존 추출, 조항·번호 제목·Q/A 파싱, 길이 기반 대체 청킹, 제목 경로·페이지 메타데이터, 임베딩 및 키워드 색인.
- P0: 의미 기반 코사인 검색(Dense) + 키워드 검색(Sparse, MySQL FULLTEXT ngram) + 가중 검색 순위 결합(RRF). 고객별 활성 지식 버전 격리. 임계값은 평가로 결정하고 운영자가 조정 가능.
- P0: 자동 테스트는 아래 세 기준 모두 충족해야 통과. 서비스 토큰 차감 없음. LLM은 범위 밖 질문이 근거 임계값을 넘을 때만 호출(#354).

| 자동 테스트 | 통과 기준 |
|---|---|
| 고객 테스트 질문 | 활성 질문 중 80% 이상이 실제 검색 근거 판정 통과 및 상위 3개 청크의 예상 근거 페이지 포함 |
| 범위 밖 질문(운영자가 제출 자료별 정확히 2개 지정) | 2개 모두 거절(FALLBACK, 문의처 안내). 근거 부족이거나, 근거 임계값을 넘어도 실제 답변 흐름에서 거절하면 통과(#354) |
| 추출 실패 페이지 | 전체의 10% 이하 |

- 추출 실패는 빈 텍스트 또는 추출 오류를 포함한다. 빈 페이지·이미지·스캔 페이지도 포함하며 텍스트 추출 가능한 표는 성공으로 본다. 분모는 전체 페이지이며 OCR은 제외한다.

- P0: 자동 테스트 미통과 시 운영자 검색 설정 조정 및 재테스트. 청크 변경 시 재생성. 생성 실패 시 운영자 알림 및 수동 재시도. 작업·설정·테스트 이력 보존.
- 사용자 시나리오 및 업무 규칙 [BR-GEN-02](./business-rules.md#26-rag-생성-및-검수) / 자동 테스트 판정 / 기능명세서 [F-GEN-005](./functional-spec.md#f-gen-005-자동-테스트-p0) / [`AC-7`](./prd.md#ac-7): 운영자가 최신 제출 PDF의 각 활성 고객 테스트 질문에 기대 근거 페이지(1부터 시작, 복수 가능)를 지정한다. 실제 검색과 동일한 근거 판정 및 최종 상위 3개 청크 중 기대 페이지와 page_start~page_end가 하나라도 겹치면 해당 질문 PASS로 판정한다. 전체 활성 고객 질문 5개 이상, 기대 페이지 누락 시 테스트 준비 불가. 검색 통과율 80% 이상, 범위 밖 2/2 FALLBACK, 추출 실패율 10% 이하 모두 충족해야 한다. LLM은 범위 밖 질문이 근거 임계값을 넘을 때만 호출(#354), 서비스 토큰 차감 없음. 페이지 일치가 문장 정확성을 보장하지 않으므로 운영자 실제 답변 검수 필수.
- 운영자가 최신 제출 자료 검토 시 활성 CUSTOMER 질문 5개 이상(기대 페이지 필수), OUTSIDE 질문 정확히 2개(기대 페이지 없음)를 지정. 견적 및 결제 후 보완 완료 전에 검증. 실제 검색 근거 판정과 기대 페이지 교집합으로 고객 질문 평가, 범위 밖은 실제 답변 흐름의 거절(FALLBACK) 2/2. LLM은 범위 밖 질문이 근거 임계값을 넘을 때만 호출(#354), 서비스 토큰 차감 없음. 검색·AI 오류는 통과 아님.
- 테스트 결과 계약: test_results.question_id는 고객 질문 FK, 범위 밖 질문도 운영자 지정 질문 FK 사용. reason_code는 필수 판정 코드; 질문·기대 페이지 스냅샷과 검색 청크/페이지 증거를 보존한다.
- 결제 후 재제출은 PAID_REVISION_REVIEW에서 담당자 검토 완료 후 기존 결제 유지, 새 생성 등록. generation-retry는 청킹 설정(길이/중첩) 선택 입력 허용, 실패 또는 검수/테스트 미통과 상태에서만, 최신 제출 기준 새 후보 생성. 진행 실행 중 중복 금지.
- job 락 아래 테스트 실행 슬롯 1개, QUEUED/RUNNING/SUCCEEDED/FAILED(실행 상태), 품질 passed 별도. 질문 수정마다 submission.question_revision 증가, 실행 시 질문 전체 스냅샷과 revision 저장. 실행 중 수정 금지 또는 409, 재기동 시 미완료 실행 실패 처리 후 명시 재실행. 승인 시 최신 revision·지식·검색 설정·품질 통과 확인.
- 생성 실패, 테스트 실행 실패, 품질 미통과를 구분하며 자동 반려하지 않는다. 재시작 시 미완료 생성·테스트 실행은 실패 처리하고 명시적으로 재시도한다.
- P0: 운영자가 근거와 실제 검수 채팅을 확인한 뒤 최종 승인. 자동 테스트 통과 필수. 검수 채팅 비용은 플랫폼 부담, 클라이언트 토큰 차감 없음. 출처는 운영자 검수 화면에만 표시.
- 후보 설정 포인터: production_jobs.candidate_setting_id는 동일 bot의 불변 bot_settings FK. 검수 설정 수정 시 새 revision과 후보 포인터를 같은 TX로 갱신한다. 운영 설정은 승인 전 변경하지 않는다. 승인 시 최신 제출·후보 지식 버전·후보 설정·최신 테스트 통과 및 담당 권한을 재검증하고 활성 포인터를 원자 변경한다. 질문/기대 페이지 변경 시 기존 테스트는 승인 근거로 사용하지 않는다.
- 최종 승인 요청 manualInspectionConfirmed=true 필수, 담당자·후보·테스트 ID·시각 업무 이벤트 기록. 제작 불가 판정 회차 증가 및 jobId+회차 키 사용, 활성 요청 하나만 허용. 철회 후 새 판정 가능.
- P0: 결제 후 보완 필요 시 기존 계약 범위 안에서 운영자 요청→클라이언트 재제출→추가 결제 없이 재생성. 결제 당시 견적 및 제출 자료를 기준으로 운영자가 계약 범위 초과 여부를 판단하고 사유를 기록하여 상담방으로 안내한다. 기존 계약 이행에 필요한 최종 승인 전 보완은 무료이며, 초과 요청은 별도 협의하고 임의 추가 청구하지 않는다. 별도 추가 결제 기능은 이번 범위에 포함하지 않는다.
- 운영자가 플랫폼 귀책 제작 불가 사유를 기록하고 판정하면 제작 진행을 중단하고 환불 요청을 한 번 자동 등록하며 클라이언트에게 안내한다. 별도 운영자 승인 후에만 PG 환불을 실행한다. 최초 제작 P0, 교체 P1이며 교체 실패 시 기존 챗봇과 토큰을 유지한다.
- 제작 불가 판정과 제작 업무 조작은 담당 운영자만 가능하다. 교체 실패 시 기존 챗봇 유지 원칙은 최초 제작 환불 정산에 포함되는 경우를 제외한다.
- 제작 불가 자동 등록 환불은 클라이언트 임의 취소 및 운영자 일반 반려를 허용하지 않는다. PG 처리 시작 전 제작 가능성이 확인된 경우에만 운영자가 사유를 기록하여 판정을 철회하고 환불 요청을 종료한 뒤 제작을 재개한다. PG 처리 시작 후 철회 불가. PG 실패 시 제작 중단을 유지하고 대조·재처리한다. 교체 건은 기존 챗봇과 토큰을 유지한다.
- P0: 승인 즉시 챗봇 활성화, 설치 코드 발급, 기본 토큰 100개 최초 1회 지급 및 사이트 알림. 재시작 시 중단 생성 작업 실패 처리 후 수동 재시도.

## 8. 챗봇 관리 및 위젯 API

**관련 문서** · [기능명세서 · 2.6 설치·질문](./functional-spec.md#26-설치질문) · [업무 규칙 · 2.7 챗봇 설치 및 방문자 질문](./business-rules.md#27-챗봇-설치-및-방문자-질문) · [상세설계서 · 9. 방문자 질문 및 멀티 턴](./detailed-design.md#9-방문자-질문-및-멀티-턴)

### API-06-01 — GET `/bots`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | cursor |
| 응답 및 조건 | BotView 목록. 운영 중(`ISSUED`) 챗봇 뒤에, 완성된 뒤 환불로 종료된(`REVOKED`) 챗봇(#359). 완성 전에 환불된 챗봇과 탈퇴로 끝난 챗봇은 제외 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-001](./functional-spec.md#f-bot-001-챗봇-목록상태-p0) |
| 업무 규칙·완료 기준 | BR-APP-01 · AC-18 · AC-65 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-02 — GET `/bots/{botId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | 없음 |
| 응답 및 조건 | BotView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-001](./functional-spec.md#f-bot-001-챗봇-목록상태-p0) |
| 업무 규칙·완료 기준 | BR-APP-01 · AC-18 · AC-65 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-03 — GET `/bots/{botId}/installation`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | 없음 |
| 응답 및 조건 | publicId,scriptCode,origins |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-002](./functional-spec.md#f-bot-002-설치-코드안내-p0) |
| 업무 규칙·완료 기준 | BR-BOT-01 · AC-18 · AC-34 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-04 — GET `/bots/{botId}/origins`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | 없음 |
| 응답 및 조건 | origin 목록 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-003](./functional-spec.md#f-bot-003-허용-도메인-관리-p0) |
| 업무 규칙·완료 기준 | BR-BOT-01 · BR-OPS-02 · AC-12 · AC-58 · AC-68 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-05 — POST `/bots/{botId}/origins`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | origin |
| 응답 및 조건 | id,origin |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-003](./functional-spec.md#f-bot-003-허용-도메인-관리-p0) |
| 업무 규칙·완료 기준 | BR-BOT-01 · BR-OPS-02 · AC-12 · AC-58 · AC-68 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-06 — DELETE `/bots/{botId}/origins/{originId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | 없음 |
| 응답 및 조건 | 204 |
| 성공 상태 | 204 (조건 충돌 시 오류 계약 적용) |
| 기능 | [F-BOT-003](./functional-spec.md#f-bot-003-허용-도메인-관리-p0) |
| 업무 규칙·완료 기준 | BR-BOT-01 · BR-OPS-02 · AC-12 · AC-58 · AC-68 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-07 — PUT `/bots/{botId}/activation`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | active:boolean |
| 응답 및 조건 | BotView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-006](./functional-spec.md#f-bot-006-활성화비활성화-p0) |
| 업무 규칙·완료 기준 | BR-BOT-04 · AC-52 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-08 — PATCH `/bots/{botId}/settings`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | siteName,contactText,contactUrl,botName,color,welcome (보낸 항목만 변경, 생략·null은 그대로) |
| 응답 및 조건 | BotView (변경 후 값) |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-007](./functional-spec.md#f-bot-007-기본정보디자인-수정-p1) |
| 업무 규칙·완료 기준 | BR-BOT-07 · AC-25 |
| 검증 | siteName 200자·botName 100자·welcome 500자·contactText 500자·contactUrl 2048자 이하. color `#RRGGBB`. contactUrl은 절대 http/https. 문의처는 contactText·contactUrl 중 하나 이상(빈 문자열 `""`로 한쪽을 지울 수 있고 둘 다 지우면 400). siteName·botName·welcome·color는 공백만 보내면 400. 바꿀 항목이 하나도 없으면 400 |
| 오류 | 400 `VALIDATION_FAILED`, 남의 챗봇 404 `RESOURCE_NOT_FOUND`, 승인 전·활성 설정 없음 409 `INVALID_STATE`. 수동 비활성·환불 차단 중에도 수정 가능 |
| 반영 방식 | 설정은 불변 스냅샷이라 새 revision을 만들어 `bots.active_setting_id`를 교체(챗봇 행 잠금). 진행 중인 질문은 시작 때 고정한 설정으로 끝까지 처리되고 다음 질문부터 새 설정 적용. 값이 그대로면 새 revision을 만들지 않음 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-11 — GET `/widget/loader.js` (루트)

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | V P0 |
| 요청 | 정적 JS |
| 응답 및 조건 | 원본 계약: 정적 JS |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-010](./functional-spec.md#f-bot-010-방문자-위젯-ui-p0) |
| 업무 규칙·완료 기준 | BR-BOT-06 · AC-66 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-12 — GET `/widget/{publicId}` (루트)

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | V P0 |
| 요청 | iframe HTML, 동적 CSP frame-ancestors |
| 응답 및 조건 | 원본 계약: iframe HTML, 동적 CSP frame-ancestors |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-010](./functional-spec.md#f-bot-010-방문자-위젯-ui-p0) |
| 업무 규칙·완료 기준 | BR-BOT-06 · AC-66 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-13 — POST `/widget/{publicId}/sessions`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | V P0 |
| 요청 | parentOrigin |
| 응답 및 조건 | token,expiresAt,publicSettings |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-BOT-004](./functional-spec.md#f-bot-004-위젯-인증요청-제한-p0) |
| 업무 규칙·완료 기준 | BR-BOT-01 · BR-BOT-02 · AC-12 · AC-18 · AC-33 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-14 — POST `/widget/{publicId}/questions`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | V P0 |
| 요청 | Bearer + QuestionRequest |
| 응답 및 조건 | QuestionResponse |
| 성공 상태 | 200 |
| 기능 | [F-BOT-005](./functional-spec.md#f-bot-005-자료-기반-답변-처리-p0) / [F-BOT-008](./functional-spec.md#f-bot-008-제한형-멀티-턴-p0) / [F-BOT-009](./functional-spec.md#f-bot-009-임시-맥락-관리-p0) / [F-BOT-011](./functional-spec.md#f-bot-011-동시-ai-처리-제한-p0) / [F-TOK-003](./functional-spec.md#f-tok-003-예약확정반환-p0) / [F-STAT-002](./functional-spec.md#f-stat-002-질문-결과-기록-p0) |
| 업무 규칙·완료 기준 | BR-BOT-03 · BR-OPS-02 · AC-13 · AC-14 · AC-16 · AC-17 · AC-21 · AC-66 · AC-68 · BR-BOT-05 · AC-59 · AC-69 · AC-60 · BR-BOT-02 · AC-33 · AC-55 · AC-55a · BR-TOK-01 · BR-TOK-02 · BR-STAT-01 · AC-30 · AC-54 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — `outcome`이 `ANSWERED`가 아니면 `answer`는 null, `chargedTokens`는 0이다. 동시에 처리하는 AI 질문이 10건을 넘으면 `429 AI_CONCURRENCY_LIMIT`, 같은 `requestKey`를 다시 보내면 `409 QUESTION_IN_PROGRESS` 또는 `QUESTION_ALREADY_PROCESSED`이다. 90초가 지나 예약이 회수된 질문은 `ERROR`로 끝나고 차감하지 않는다.

### 공통 처리 계약

- P0: 방문자 위젯 열기·닫기, 환영 메시지, 질문 입력·전송, 응답 대기·답변·오류·토큰 부족 및 문의처 표시.
- P0: 동일 웹페이지에는 챗봇 종류와 무관하게 최초 정상 초기화된 위젯 하나만 유지한다. 다른 페이지·사이트는 허용한다.
- P0: 소유자에게 설치 코드 복사·설치 안내·개발자 전달 안내 제공. 공통 JS 로더 + 공개 ID + iframe. 공개 ID로 관리 API 접근 불가. 챗봇당 여러 허용 도메인, 클라이언트 직접 등록·수정·삭제. CSP frame-ancestors 등으로 허용 도메인 제한.
- P0: 쿠키 없는 단기 위젯 인증 토큰, 질문 앞뒤 공백 제거 후 최대 500자(내부 공백·줄바꿈 포함), 빈 입력 및 초과 입력은 잘라내지 않고 거절하며 미차감. 프론트엔드·백엔드 동일 검증, 제한형 멀티 턴 기반. 위젯 분당 10회·IP 분당 30회, 토큰 발급 API도 IP 제한. 방문자 질문 원문 및 답변 이력은 서버 DB·로그에 저장하지 않는다(P2 제한적 캐시 예외).
- P0: 활성 상태와 가용 토큰 확인, 활성 자료 버전 내 검색, 근거 부족 시 공식 문의처 안내. 유효 답변 생성 전 토큰 예약, 인용 ID 검증 성공 시 확정 차감, 실패 시 반환. 공식 문의처는 설정에서 조회. 외부 API 호출은 DB 트랜잭션 밖에서 수행.
- P0: 클라이언트 직접 활성화·비활성화. 토큰 부족 또는 환불 상태 등 서비스 제한을 우회할 수 없다. 방문자에게 출처 표시하지 않음. 클라이언트 미리보기 미제공.
- P1: 사이트명·공식 문의처·챗봇 이름·대표 색상·환영 메시지 수정 즉시 반영. 도메인 수정은 P0.

- P0: 비로그인 제한형 멀티 턴. 최근 대화 맥락을 이용해 후속 질문을 독립적인 검색 질문으로 재구성(Query Rewriting)하고 기존 RAG를 재사용한다. 이전 대화는 의도 파악에만 활용하며 답변 근거는 현재 활성 지식 자료에서 검색한다. 정상 답변당 1토큰 정책 유지.
- 최근 5개 문답을 React 메모리에 임시 보관하고 새로고침·새 대화 시작 시 초기화, 동일 페이지 위젯 접기/열기 시 유지한다. 정상 답변 및 근거 부족 안내만 포함하며 토큰 부족·오류·빈도 및 동시 처리 제한은 제외한다. 서버는 맥락 길이·형식을 제한하고 신뢰하지 않는 입력으로 처리한다. 방문자 계정·영구 대화 이력 테이블은 추가하지 않는다. 재구성에 실패하면 원래 질문으로 검색하지 않고 `ERROR`로 처리하며 예약한 토큰을 반환한다(C-11 확정, RAG-D03).
- 질문 시작 시 활성 지식 버전 및 답변 설정을 고정하고 신규 질문부터 변경을 적용한다. 응답 전달 실패 : 정상 답변과 차감 커밋 후 네트워크 전달 실패는 차감 유지. 동일 요청 재호출은 중복 차감 금지, 원문 미저장으로 답변 재생 불가. 생성 실패·예약 만료는 반환, 늦은 결과 확정 금지.
- 질문 키는 botId+requestKey 범위, bot 잠금 아래 예약/결과 양쪽 조회 및 최종 결과 원자 기록. 원문 재생 없음.

마이페이지에서 교체 신청 → 최초 제작 상담방 재사용 → 상담 및 자료 요청 → 전용 페이지 제출·복귀 → 검토·보완 → 새 견적·동의 → 별도 결제 → 자동 생성·테스트 → 운영자 승인 → 활성 지식 버전 전환.

- 교체마다 추가 결제 필수. 운영자가 견적 산정. 동일 교체 계약 내 보완은 추가 결제 없음.
- 누적 교체 횟수 제한 없음, 챗봇당 동시에 한 건만 진행. 최초 상담방은 재사용하되 작업·견적·결제 이력은 구분한다.
- 교체 승인 전에는 기존 버전으로 답변(활성화·잔액 등 조건 충족 시). 승인 후 같은 공개 ID와 설치 코드에서 새 버전 사용. 기존 토큰 유지, 기본 토큰 추가 지급 없음.
- 실패 시 기존 챗봇 유지, 보완 및 재제출 가능. 플랫폼 귀책으로 완료 불가 시 교체 결제 전액 환불. 이전 버전은 보존하며 복원 및 챗봇 삭제 기능은 P3.
- 교체 승인 시 bot 락 아래 최신 운영 설정의 siteName/contactText/contactUrl/botName/color/welcomeMessage와 검수 후보 검색 설정을 병합하여 새 불변 setting revision 생성, 활성 지식과 함께 전환. 교체 제출의 사이트명·문의처는 검토 자료이며 최신 운영 표시값을 덮어쓰지 않는다. 최초 승인에는 제출값 사용. 검색 설정이 달라지면 재테스트 필수, 표시값만 변경되면 검색 테스트 유효. 질문 시작 스냅샷 유지.

기존 RDS MySQL에 일치 기반 답변 캐시를 추가한다. 별도 DB 또는 Redis 불필요. 질문 원문 미저장, 질문 해시와 답변만 제한적 저장 허용. 최대 7일 보관, 자료·답변 관련 설정 변경 즉시 무효화. 챗봇 및 활성 지식 버전별 격리. 정상 캐시 답변도 1토큰 차감하며 권한·활성 상태·요청 제한·잔액 검사를 우회하지 않는다. 맥락에 독립적이고 개인정보가 없는 재사용 가능한 정상 답변만 캐싱한다. 새 대화의 독립적인 첫 질문 중 적합한 질문으로 제한한다. 맥락 의존 질문은 캐시 조회·저장 없이 RAG 처리한다. 재구성 질문 기반 및 의미 기반 캐싱은 P3. 개인정보 포함 답변 저장 방지, 해시 보호, 무효화 경합은 [상세설계서](./detailed-design.md)에서 검토한다.

## 9. 토큰 API

**관련 문서** · [기능명세서 · 2.8 토큰](./functional-spec.md#28-토큰) · [업무 규칙 · 2.9 서비스 토큰](./business-rules.md#29-서비스-토큰) · [상세설계서 · 10. 토큰 및 동시성 제어](./detailed-design.md#10-토큰-및-동시성-제어)

### API-06-09 — GET `/bots/{botId}/wallet`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | 없음 |
| 응답 및 조건 | WalletView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-TOK-005](./functional-spec.md#f-tok-005-잔액-및-거래-이력-p0) |
| 업무 규칙·완료 기준 | BR-TOK-02 · AC-29 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-06-10 — GET `/bots/{botId}/token-ledger`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0 |
| 요청 | cursor |
| 응답 및 조건 | LedgerView 목록 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-TOK-005](./functional-spec.md#f-tok-005-잔액-및-거래-이력-p0) |
| 업무 규칙·완료 기준 | BR-TOK-02 · AC-29 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### 공통 처리 계약

- P0: 서비스 토큰은 AI 모델 과금 토큰과 별개. 정상 답변당 1개, 근거 부족·오류·검수·자동 테스트는 차감하지 않음. 기본 100개 먼저 사용, 이후 유료 충전 건 먼저 충전된 건부터 사용(FIFO). 챗봇별 지갑, 이동 불가, 유효기간 없음.
- P0: 최초 제작 완료 후 충전 가능. 충전 상품은 3종(100개/3,000원, 500개/10,000원, 1,000개/18,000원). 클라이언트 수동 비활성 상태에서도 충전 가능. 충전 후 토큰 부족 제한은 자동 해제하되 이전 질문은 자동 재전송하지 않으며 방문자가 직접 재전송한다. 수동 비활성·환불 제한은 유지한다.
- P0: 예약→확정/반환, 잔액 음수 방지, 1분마다 만료 예약 회수, 늦은 응답 중복 확정 금지. 충전·사용·반환·환불 이력 보존. 잔액 부족 시 공식 문의처 및 이용 불가 안내.
- P1: 잔액 10개 이하 진입 및 0개 도달 시 각각 1회 사이트 알림, 충전으로 해당 기준 초과 시 재설정. 일별 사용량 조회. 운영자 직접 조정·자동 충전·구독 제외.
충전 주문은 6장 참조.

## 10. 환불 API

**관련 문서** · [기능명세서 · 2.9 환불](./functional-spec.md#29-환불) · [업무 규칙 · 2.10 환불 및 정산](./business-rules.md#210-환불-및-정산) · [상세설계서 · 11. 환불 및 정산](./detailed-design.md#11-환불-및-정산)

### API-07-01 — POST `/payments/{paymentId}/refund-requests`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0/P1 |
| 요청 | reason |
| 응답 및 조건 | RefundView; 유형 서버 결정; 정상 제작 완료 후 최초 제작비는 플랫폼 귀책 예외 심사만 허용 |
| 성공 상태 | 201 |
| 기능 | [F-REF-001](./functional-spec.md#f-ref-001-최초-제작-환불-신청-p0) / [F-REF-004](./functional-spec.md#f-ref-004-일반-토큰-환불-p1) |
| 업무 규칙·완료 기준 | BR-REF-01 · BR-REF-03 · BR-REF-06 · AC-47 · AC-64 · AC-47a · AC-64c · BR-REF-04 · AC-20 · AC-22 · AC-23b · AC-45 · AC-46 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 제작비 환불은 작업이 `COMPLETED`일 때만 고객이 신청할 수 있다(완료 전에는 운영자의 제작 불가 판정으로 등록). 토큰 충전 건은 하나도 쓰지 않았을 때만 신청할 수 있고, 신청 즉시 그 충전 건이 잠긴다. 조건이 맞지 않으면 `409 REFUND_NOT_ELIGIBLE`이다.

### API-07-02 — GET `/refund-requests`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | cursor,status,kind |
| 응답 및 조건 | RefundView 목록 |
| 성공 상태 | 200 |
| 기능 | [F-REF-002](./functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) |
| 업무 규칙·완료 기준 | BR-REF-03 · BR-REF-04 · BR-REF-05 · BR-REF-06 · AC-46 · AC-64 · AC-47a · AC-63b · AC-64c |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-07-03 — GET `/refund-requests/{refundId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C/O P0 |
| 요청 | 없음 |
| 응답 및 조건 | RefundView,items |
| 성공 상태 | 200 |
| 기능 | [F-REF-002](./functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) / [F-REF-003](./functional-spec.md#f-ref-003-최초-환불-및-예외-토큰-정산-p0) |
| 업무 규칙·완료 기준 | BR-REF-03 · BR-REF-04 · BR-REF-05 · BR-REF-06 · AC-46 · AC-64 · AC-47a · AC-63b · AC-64c · BR-REF-02 · AC-22 · AC-47 · AC-23a |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-07-04 — POST `/refund-requests/{refundId}/cancel`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P0/P1 |
| 요청 | {} |
| 응답 및 조건 | RefundView; 승인 전 고객 신청 건만(미사용 토큰 및 제작 완료 후 플랫폼 귀책 예외 환불; 자동 등록 및 LATE_PAYMENT 제외) |
| 성공 상태 | 200 |
| 기능 | [F-REF-001](./functional-spec.md#f-ref-001-최초-제작-환불-신청-p0) / [F-REF-004](./functional-spec.md#f-ref-004-일반-토큰-환불-p1) |
| 업무 규칙·완료 기준 | BR-REF-01 · BR-REF-03 · BR-REF-06 · AC-47 · AC-64 · AC-47a · AC-64c · BR-REF-04 · AC-20 · AC-22 · AC-23b · AC-45 · AC-46 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-07-05 — POST `/refund-requests/{refundId}/approve`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | {} |
| 응답 및 조건 | RefundView (202); 승인만 기록, 실행은 정산 준비 후 별도 내부 선점; LATE_PAYMENT도 활성 운영자 승인 필수, 전액 환불 및 반려 불가 |
| 성공 상태 | 202 |
| 기능 | [F-REF-002](./functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) |
| 업무 규칙·완료 기준 | BR-REF-03 · BR-REF-04 · BR-REF-05 · BR-REF-06 · AC-46 · AC-64 · AC-47a · AC-63b · AC-64c |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 승인은 기록만 하고, 실제 PG 환불은 10초마다 도는 `RefundExecutionRunner`가 실행한다. 처리 중인 질문의 토큰이 남아 있으면 정리될 때까지 다음 주기로 미룬다(`settlementHold`).

### API-07-06 — POST `/refund-requests/{refundId}/reject`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | reason |
| 응답 및 조건 | RefundView; LATE_PAYMENT 반려 불가 |
| 성공 상태 | 200 |
| 기능 | [F-REF-002](./functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) |
| 업무 규칙·완료 기준 | BR-REF-03 · BR-REF-04 · BR-REF-05 · BR-REF-06 · AC-46 · AC-64 · AC-47a · AC-63b · AC-64c |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — 반려 사유는 고객 알림에만 들어가고 환불 요청 행에는 저장하지 않는다.

### API-07-07 — POST `/refund-items/{itemId}/reconcile`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | {} |
| 응답 및 조건 | RefundItemView |
| 성공 상태 | 200 |
| 기능 | [F-REF-002](./functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) |
| 업무 규칙·완료 기준 | BR-REF-03 · BR-REF-04 · BR-REF-05 · BR-REF-06 · AC-46 · AC-64 · AC-47a · AC-63b · AC-64c |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

**구현 (2026-12-27 대조)** — PG 환불을 다시 부르지 않고 취소 누적액만 조회해 확정한다. 결과를 모르는 항목은 `RefundReconcileRunner`가 5분마다 자동으로도 대조한다.

### API-07-08 — POST `/refund-items/{itemId}/retry`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | {} |
| 응답 및 조건 | RefundItemView (202); 최초 제작·교체 귀책 및 LATE_PAYMENT 확정 실패만; 일반 토큰 환불 제외 |
| 성공 상태 | 202 |
| 기능 | [F-REF-002](./functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) / [F-REF-005](./functional-spec.md#f-ref-005-교체-환불-p1) / [F-PAY-005](./functional-spec.md#f-pay-005-지연-결제-복구-p0) |
| 업무 규칙·완료 기준 | BR-REF-03 · BR-REF-04 · BR-REF-05 · BR-REF-06 · AC-46 · AC-64 · AC-47a · AC-63b · AC-64c · BR-REF-01 · AC-44 · BR-PAY-02 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### 공통 처리 계약

환불은 최초 제작비 환불(수반 토큰 및 미완료 교체비 정산 포함), 교체비 환불, 일반 토큰 환불로 구분한다. 지연 결제 전액 환불은 별도의 거래 복구 절차이다. 정상 제작된 챗봇은 플랫폼 측 귀책으로 계약된 서비스 제공이 불가능한 경우를 제외하고 제작비를 환불하지 않는다.

| 유형 | 조건 및 금액 | 우선순위 |
|---|---|---|
| 챗봇 생성 비용 · 최초 제작 | 플랫폼 귀책으로 완료 불가 또는 계약상 서비스 제공 불가: 전액 | P0 |
| 토큰 구매 비용 · 예외 | 플랫폼 귀책 최초 제작 환불에 수반: 해당 챗봇 유료 충전 결제 건별 미환불액 전액(사용분 포함) | P0 |
| 토큰 구매 비용 · 일반 | 전체 미사용 충전 건만 전액, 일부 사용 또는 미완료 예약 시 불가 | P1 |
| 챗봇 생성 비용 · PDF 교체 | 플랫폼 귀책 완료 불가: 해당 추가 교체 결제만 전액, 최초 제작비·토큰 환불 없음, 기존 챗봇 및 토큰 유지 | P1 |
| 최초 제작 환불에 수반되는 미완료 교체비 | 결제 완료·미완료 교체 비용의 미환불 전액 | P0 정산(교체 기능 P1) |
| 지연 결제 | 혜택 미지급, 전액 환불 | P0 |

- 마이페이지 결제 내역에서 사유 입력 후 신청, 운영자 승인·반려, 고객 신청 건(미사용 토큰 및 제작 완료 후 플랫폼 귀책 예외 환불)은 운영자 승인 전까지만 취소 가능(자동 등록 환불 및 지연 결제 제외). 별도 수수료 없음. 사이트 알림으로 결과 안내.
- 일반 토큰 환불은 요청 즉시 대상 충전 건 잠금. 사용 또는 미완료 예약이 있으면 요청 제한. 승인 시 재검증. 충전 건당 성공 환불 중복 금지. 확정 실패 후 새 신청 가능. 반려·취소·PG 확정 실패 시 잠금 해제. 거래 결과 미확정 시 잠금 유지 및 PG 대조.
- 일반 토큰 환불 실패 (P1): 일반 토큰 환불 확정 실패 시 lot 잠금 해제, 기존 요청 종료, 새 요청에서 미사용·미예약·미환불 재검증. 기존 실패 요청 retry 금지. 최초 제작·교체 귀책 환불의 실패 항목 재처리와 UNKNOWN 대조는 유지한다.
- 최초 제작 환불 성공 시 챗봇 비활성화 및 기본 토큰 회수, 유료 충전은 결제 건별로 미환불액 전액을 환불한다(사용한 토큰 포함, 일반 환불이 끝난 건 제외). 예: 500개/10,000원 중 150개 사용 시 10,000원. 일반 환불은 같은 사례에서 불가.
- 정상 최초 제작 완료 후 단순 변심·클라이언트 귀책은 최초 제작비 환불 불가. 플랫폼 귀책 문제로 계약상 서비스 제공 불가인 경우에만 예외적으로 기존 결제 상세에서 사유를 제출하고 운영자가 귀책을 검토하여 승인/반려한다(신규 일반 환불 기능 아님). 제작 완료 전 제작 불가 판정은 기존 자동 요청 및 별도 승인 유지. 예외 신청 접수부터 기존 최초 환불 차단·보류 규칙 적용, 반려 또는 운영자 승인 전 고객 취소 시 환불 차단만 해제하고 기존 운영 조건(수동 비활성화·토큰 잔액 등)을 유지하며 보류 업무를 재개한다. 승인 후 고객 취소 불가. 취소 후 환불 가능 조건을 재검증하여 신규 요청을 생성할 수 있다. 승인과 취소는 기존 잠금 순서 및 동일 환불 요청 행 잠금 아래 상태를 재검증하여 먼저 확정된 처리만 인정한다.
- 최초 제작 환불 접수 즉시 신규 질문·충전·교체·일반 토큰 환불 및 기존 일반 환불 신규 승인/PG 선점 차단. 아직 PG 선점하지 않은 일반 환불은 기존 상태와 lot 잠금을 보존하여 보류한다. 이미 선점/UNKNOWN 거래는 결과 확정까지 대기하고 성공분 제외, 확정 실패 잔량 포함. 기존 예약·미확정 충전·교체 주문도 정리한다. 승인만으로 기존 요청을 종료하거나 잠금을 해제하지 않는다. 동일 payment의 미확정 환불이 있으면 새 PG 호출 금지.
- 최초 환불 접수 시 진행 교체의 기존 상태를 보존하고 bot.refund_block으로 조작·승인·새 작업 선점을 차단한다. 이미 실행 중인 작업은 결과를 안전하게 기록하되 활성 전환 금지. 승인 후에도 종료 보류. 미확정 결제/환불 결과와 예약을 모두 정리한 뒤 최초 환불 PG 실행 시작 트랜잭션에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING 및 비용 잔여 전액 포함(해당 환불 성공 시 REFUNDED), 보류 일반 요청 CANCELED(통합 사유) 및 잠금 이전, 정산 확정과 pg_started_at 기록을 원자 처리한다. 과거 정상 완료 교체 제외. PG 시작 전 제작 불가 판정의 적법한 철회 또는 고객 신청 건의 승인 전 취소·반려 시 환불 차단만 해제하고 기존 운영 조건을 유지하며 보류 작업 재개; 이미 확정된 외부 거래는 되돌리지 않는다.
- 최초 환불 정산 대상은 최초 제작비 전액, 유료 충전 결제 미환불액 전액(사용분 포함), 진행 중 결제 완료·미완료 교체 비용의 미환불 전액이다. 과거 정상 완료 교체 제외. 기존 예약·충전/교체 주문·진행 환불·지연 결제 취소 결과를 확정하고 성공 환불분 제외. PG 실행 시작 TX에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING(해당 비용 환불 성공 시 REFUNDED), 과거 COMPLETED 유지. 신규 일반 환불만 차단하며 정산에 필요한 기존 PG 대조 및 지연 결제 운영자 승인 환불/확정 실패 재시도는 허용한다.
- **확정:** PG 실행 시작은 외부 호출 시각이 아니라 `refund_requests.pg_started_at` 최초 기록 및 첫 실행 시도 선점이 커밋된 시점이다. 승인과 실행 시작을 분리한다. bot 및 관련 업무/결제/환불/지갑 행을 기존 잠금 순서로 잠그고 재검증한다. 철회가 먼저 커밋되면 실행 금지, 실행 시작이 먼저 커밋되면 철회 금지. 외부 호출은 커밋 후 수행하며 장애 시 기존 시도 대조·복구를 사용한다. 보류는 별도 종료 상태가 아니라 최초 환불 차단 조건으로 표현한다. 철회 시 원래 상태를 무조건 덮어쓰지 않고 대기 중 확정된 PG 결과 및 유효기간을 반영해 재개한다. 일반 환불 lot 잠금은 실행 시작 시 정산으로 이전하며 중간 가용화 금지.
- 결제 건별 환불 결과와 시도 이력을 관리하고 성공 건은 재실행하지 않는다. 일반 토큰 환불을 제외한 확정 실패 건만 재처리하며 모든 대상 성공 후 완료한다.
- PG 성공 확정 후 원장 및 잔액 반영, 중복 승인·취소 방지. 외부 호출 중 DB 락 유지 금지. 실제 상용 환불 정책의 법적 적합성 및 PG 부분 취소 지원은 별도 검증 필요.
- 환불 승인·반려·PG 결과 대조는 모든 활성 운영자에게 허용한다. 제작 불가 자동 환불의 일반 반려 금지는 유지한다.
- 업무별 멱등성 : 범용 멱등성 테이블 및 범용 응답 재생 보장 제외. 업무별 UNIQUE·상태 검증·트랜잭션으로 중복 반영 방지. 저장된 결과를 식별 가능한 업무만 기존 결과 반환, 그 외 상태 충돌 및 조회 안내.

## 11. 상담 REST API

**관련 문서** · [기능명세서 · 2.10 상담](./functional-spec.md#210-상담) · [업무 규칙 · 2.11 실시간 채팅](./business-rules.md#211-실시간-채팅)

### API-08-01 — GET `/support-rooms`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | cursor,type,status,limit; P1 search |
| 응답 및 조건 | {items:RoomView[],nextCursor,hasMore}; 운영자 O13 유형별 limit=5, 최근 활동순 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-001](./functional-spec.md#f-chat-001-상담방-목록입장-p0) / [F-CHAT-006](./functional-spec.md#f-chat-006-이전-메시지검색-p1) |
| 업무 규칙·완료 기준 | BR-CHAT-01 · AC-28 · BR-CHAT-03 · AC-50b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-02 — GET `/support-rooms/{roomId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | 없음 |
| 응답 및 조건 | RoomView,currentCard |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-001](./functional-spec.md#f-chat-001-상담방-목록입장-p0) / [F-CHAT-004](./functional-spec.md#f-chat-004-업무-카드-p0) |
| 업무 규칙·완료 기준 | BR-CHAT-01 · AC-28 · BR-CHAT-02 · AC-49 · AC-70 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-03 — GET `/support-rooms/{roomId}/messages`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | afterSeq(복구) 또는 beforeSeq(P1 이전),limit |
| 응답 및 조건 | messages,hasMore |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-003](./functional-spec.md#f-chat-003-재접속-복구-p0) / [F-CHAT-006](./functional-spec.md#f-chat-006-이전-메시지검색-p1) |
| 업무 규칙·완료 기준 | BR-CHAT-03 · AC-49 · AC-50a · AC-50b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-04 — GET `/support-rooms/{roomId}/work-events`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | cursor |
| 응답 및 조건 | 역할별 업무 이력 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-004](./functional-spec.md#f-chat-004-업무-카드-p0) |
| 업무 규칙·완료 기준 | BR-CHAT-02 · AC-49 · AC-70 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

#### 업무 카드 이력 조회 규칙

- `GET /support-rooms/{roomId}/work-events`는 기존 상담방 접근 권한을 먼저 확인합니다. 접근할 수 없는 상담방은 `404 RESOURCE_NOT_FOUND`를 반환하며, 이 확인은 `cursor` 검증보다 먼저 수행합니다.
- 요청자 역할은 서버 인증 정보를 기준으로 판단합니다.
- 고객과 운영자에게 반환하는 업무 이력 유형은 `SUBMISSION_REQUESTED`, `SUBMISSION_RECEIVED`, `REVISION_REQUESTED`, `JOB_CANCELED`, `QUOTE_REGISTERED`, `QUOTE_AGREED`, `QUOTE_EXPIRED`, `PAYMENT_CONFIRMED`, `JOB_IMPOSSIBLE`, `JOB_IMPOSSIBLE_WITHDRAWN`의 10종입니다. 앞의 8종은 #281에서, 뒤의 2종은 #80에서 추가했습니다.
- 공통 항목은 `id`, `jobId`, `type`, `fromStatus`, `toStatus`, `createdAt`입니다. `id`와 `jobId`는 문자열입니다. `fromStatus`와 `toStatus`는 항상 응답에 포함하며, 저장값이 없으면 `null`입니다.
- 고객 응답에는 `REVISION_REQUESTED`의 `reason`만 값이 있을 때 포함합니다. 제작 불가 판정 사유(`JOB_IMPOSSIBLE`)는 고객에게 보내지 않습니다. 운영자 응답에는 `actorId`와 저장된 `reason`을 각각 값이 있을 때 포함합니다. 값이 없으면 항목 자체를 생략합니다.
- `detail`과 `event_key`는 응답에서 제외합니다. 이벤트 발생 당시의 대상 식별자는 이벤트 유형별 공개 필드로 제공합니다.
- 공개 범위를 먼저 적용한 뒤 `createdAt DESC, id DESC` 순서로 페이지를 분할합니다. 페이지 크기는 30건이며 `limit` 요청 값은 받지 않습니다. 첫 페이지에서는 `cursor`를 생략하고, 다음 페이지에서는 직전 응답의 불투명한 `nextCursor`를 `cursor`로 전달합니다. 다음 페이지가 없으면 `nextCursor`는 `null`입니다.
- `cursor`는 발급한 상담방과 요청자 역할에 묶입니다. 형식이 잘못되었거나 다른 상담방 또는 다른 역할에서 발급된 `cursor`는 `400 VALIDATION_FAILED`를 반환합니다.
- 접근 가능한 상담방에 표시할 이력이 없으면 `200 OK`와 `{"data":{"items":[],"nextCursor":null}}`를 반환합니다.
- 이력은 읽기 전용으로 표시합니다. 카드 버튼의 활성 여부는 현재 업무 상태와 요청자 권한을 반영한 `allowedActions`를 기준으로 판단합니다.

#### 이벤트별 대상 식별자

| 이벤트 유형 | 응답 필드 | 형식 |
|---|---|---|
| `SUBMISSION_RECEIVED` | `submissionId` | JSON 문자열 |
| `REVISION_REQUESTED` | `submissionId` | JSON 문자열 |
| `QUOTE_REGISTERED` | `quoteId` | JSON 문자열 |
| `QUOTE_AGREED` | `quoteId` | JSON 문자열 |
| `QUOTE_EXPIRED` | `quoteId` | JSON 문자열 |
| `PAYMENT_CONFIRMED` | `paymentId` | JSON 문자열 |

- 고객과 운영자 모두 해당 이벤트의 대상 식별자를 제공받습니다.
- 신규 이력은 `detail`에 대상 식별자를 명시적으로 저장합니다. 기존 이력은 `event_key`에 기록된 식별자를 사용합니다.
- 대상 식별자는 이벤트 발생 당시의 제출본, 견적 또는 결제를 가리킵니다.
- 서버는 대상이 해당 이벤트의 제작 작업에 속하는지 검증합니다.
- 대상 식별자가 유효하지 않거나 존재하지 않는 경우, 다른 제작 작업의 대상인 경우, `detail`과 `event_key`의 식별자가 불일치하는 경우에는 해당 식별자 필드를 생략합니다.
- 이벤트에 적용되지 않는 식별자 필드는 생략합니다.
- `SUBMISSION_REQUESTED`는 최초 제출 이전의 이벤트이므로 `submissionId`가 존재하지 않습니다.

보완 요청에 대한 고객 응답 예시입니다.

```json
{
  "data": {
    "items": [
      {
        "id": "120",
        "jobId": "45",
        "type": "REVISION_REQUESTED",
        "submissionId": "78",
        "fromStatus": "REVIEWING",
        "toStatus": "REVISION_REQUIRED",
        "reason": "고객 문의처를 추가해 주세요.",
        "createdAt": "2026-12-08T03:30:00Z"
      }
    ],
    "nextCursor": null
  }
}
```

### API-08-05 — GET `/admin/assignment-targets`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | 없음 |
| 응답 및 조건 | 활성 운영자 id,name 목록 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-008](./functional-spec.md#f-chat-008-담당-운영자-이관-p0) |
| 업무 규칙·완료 기준 | BR-CHAT-01 · AC-70 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-06 — POST `/support-rooms/{roomId}/transfer`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P0 |
| 요청 | targetAdminId,reason |
| 응답 및 조건 | RoomView; 현재 담당자만 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-008](./functional-spec.md#f-chat-008-담당-운영자-이관-p0) |
| 업무 규칙·완료 기준 | BR-CHAT-01 · AC-70 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-07 — POST `/support-rooms/{roomId}/force-transfer`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | targetAdminId,reason(필수) |
| 응답 및 조건 | RoomView; 예외 복구 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-008](./functional-spec.md#f-chat-008-담당-운영자-이관-p0) |
| 업무 규칙·완료 기준 | BR-CHAT-01 · AC-70 |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-08 — POST `/support-rooms/general`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | {} |
| 응답 및 조건 | RoomView |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-007](./functional-spec.md#f-chat-007-일반-문의-생성종료-p1) |
| 업무 규칙·완료 기준 | BR-CHAT-02 · AC-50b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-09 — POST `/support-rooms/{roomId}/close`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O* P1 |
| 요청 | {} |
| 응답 및 조건 | RoomView; 일반 문의 현재 담당자만 |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-007](./functional-spec.md#f-chat-007-일반-문의-생성종료-p1) |
| 업무 규칙·완료 기준 | BR-CHAT-02 · AC-50b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-08-10 — PUT `/support-rooms/{roomId}/read`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P1 |
| 요청 | lastReadSeq |
| 응답 및 조건 | readState |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-CHAT-005](./functional-spec.md#f-chat-005-읽음미확인-수-p1) |
| 업무 규칙·완료 기준 | BR-CHAT-03 · AC-50b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### 공통 처리 계약

- P0: 제작 상담방 자동 생성, PDF 교체 시 재사용. 제작·일반 상담 모두 최초 메시지 전송 또는 업무 조작 성공 시 담당 운영자 한 명만 배정한다. 비담당 운영자는 해당 상담방 및 제작 업무 조회만 가능하며 송신·업무 조작은 차단한다(환불 권한 및 강제 이관 예외). 정상 이관은 현재 담당자만 다른 활성 운영자에게 수행한다. 제작 종료 후에도 담당자와 클라이언트의 텍스트 송수신은 허용한다. 소유 클라이언트와 운영자는 조회·구독 가능, 송신은 담당자와 소유자만 가능(미배정 최초 처리 예외). 메시지 DB 저장 후 전송, 재접속 시 누락 조회 및 ID 중복 제거.
- 강제 인계 (P0): 정상 인계는 현재 담당자만 수행한다. 장기 부재·비활성 등 예외에는 활성 운영자가 강제 인계할 수 있다. 사유 필수, 이전/신규 담당자·실행자·시각·강제 여부 감사 기록, 상담방 잠금 후 재검증. 자동 해제 금지. 담당자의 해당 상담방 마지막 성공 메시지 전송 또는 업무 카드 조작 이후 24시간 이상 경과하거나 담당 계정이 비활성인 경우에만 활성 운영자가 사유를 입력하여 강제 인계할 수 있다. 최초 배정·인계 시 기준 시각을 초기화하고 조회·읽음·로그인·실패·중복 재전송은 갱신하지 않는다. 상담방 잠금 후 서버 Clock으로 재검증하며 자동 인계는 없다.
- 공개 읽음 커서 (P1): 담당 운영자가 읽은 위치만 클라이언트 공개 읽음 커서에 반영하며, 인계 전후 공개 커서는 감소하지 않는다. 신규 담당자의 개인 미읽음은 별도로 유지한다.
- 위젯 응답 contactText/contactUrl nullable, 결제 조회 productName(주문 스냅샷) 제공. 공유 READ_CHANGED에는 clientVisibleReadSeq(담당 운영자가 읽은 위치) 및 operatorVisibleReadSeq(고객이 읽은 위치) 중 변경된 공개 커서만 전달, 운영자 개인 위치는 본인 REST만.
- P0: 채팅방 목록, 텍스트 메시지만 지원, 수정·삭제 불가. 업무 카드(제출·보완·견적·동의·결제 등)는 이력 보존, 현재 유효 카드만 조작 가능. 업무 처리는 REST, 결과 전달은 STOMP 권장.
- P1: 일반 문의방 별도 생성 및 종료, 제작 상담방은 유지. 읽음 여부·실시간 미확인 수, 최근 30개 조회 후 이전 메시지 추가 로딩, 운영자 고객명·사이트명·신청번호 검색. 온라인 상태 표시 제외.
- P1: 클라이언트당 열린 일반 문의방 한 개만 허용하며 동시 생성도 방지한다. 기존 열린 방으로 이동하고 종료 후 새 방을 생성할 수 있다. 기간 제한 없음, 담당 운영자만 종료 가능, 제작 상담방에는 영향 없음.

## 12. WebSocket/STOMP 계약

**관련 문서** · [기능명세서 · 2.10 상담](./functional-spec.md#210-상담) · [상세설계서 · 5. 상담 및 담당자 관리](./detailed-design.md#5-상담-및-담당자-관리)



- WSS `/ws`, JWT 인증 및 Origin 검증. **확정·구현:** CONNECT 프레임 `Authorization: Bearer <accessToken>` 헤더로 인증(`StompAccessInterceptor` → `AccessTokenAuthenticator`), Origin은 Spring 기본 동일 origin 검사(`addEndpoint("/ws")`에 허용 origin 추가 없음), HTTP 업그레이드 `GET /ws`는 인증 없이 허용. SUBSCRIBE `/topic/rooms/{roomId}` (소유/운영자), `/user/queue/chat-acks`, `/user/queue/chat-errors` (본인만). SEND `/app/rooms/{roomId}/messages`만 허용, 브로커 직접 SEND 금지. P1 읽음은 REST 후 이벤트. 인증 만료·폐기 및 탈퇴 완료 후 송수신 차단; 현재 구현은 CONNECT·SUBSCRIBE·SEND 때마다 인증을 다시 확인하는 방식이다. 이미 구독 중인 연결을 로그아웃·만료 시점에 끊는 처리는 아직 없다(#143).
- SEND body `{"clientMessageId":"uuid","text":"안녕하세요"}`. senderId/role은 Principal. 텍스트 2000자, 20회/분/회원(구현: `ChatSendRateLimiter` 60초 창 20회), 프레임 16KiB 초기 제안. HTML 실행 금지. room 락→담당 검증/최초 지정→seq 할당→메시지 저장/담당 이력→커밋→발행. 동일 room/sender/clientMessageId는 기존 ack, 신규 변경 권한은 재검증. 다른 운영자 동시 전송은 ROOM_ASSIGNED_TO_OTHER.
- 공통 이벤트 `{type,eventId,roomId,occurredAt,payload}`. MESSAGE_CREATED payload `{id,seq,senderId,senderRole,text,createdAt,clientMessageId}`; ASSIGNMENT_CHANGED `{assignedAdmin:{id,name}}`; WORK_CHANGED `{jobId}`; ROOM_CLOSED `{}`; READ_CHANGED(P1)는 공유 토픽에 개인 읽음 위치를 싣지 않고 공개 커서 변경 시 `{clientVisibleReadSeq?,operatorVisibleReadSeq?}` 중 변경된 공개 커서만 발행한다. 개인 읽음은 본인 REST 응답으로 확인한다. 업무 변경 이벤트에는 권한별 조작 데이터 넣지 않고 REST room/job 재조회. ACK `{clientMessageId,messageId,seq}`; ERROR `{clientMessageId,code,message,requestId}`. 오류는 개인 큐, 연결 자체 오류는 STOMP ERROR.
- 제작 결제의 신규 주문 생성, 최초 승인 시작(`CREATED → PENDING`), 결제 확정 실패 및 성공 반영 시 해당 제작 상담방으로 `WORK_CHANGED`를 발행한다(#281).
- 만료된 미승인 주문을 종료하고 신규 주문을 생성하는 경우에는 신규 주문 저장과 같은 트랜잭션에서 변경 신호를 한 번 등록한다.
- 동일 주문 재조회, 이미 처리된 승인·성공·실패 요청의 반복, 토큰 충전 경로에서는 제작 업무 변경 신호를 추가로 발행하지 않는다.
- 변경 트랜잭션이 커밋된 후 `/topic/rooms/{roomId}`로 발행하며 롤백된 변경은 발행하지 않는다.
- payload는 기존 `{jobId}` 계약을 사용한다. 수신자는 API-03-03 및 API-08-04 등을 재조회하여 현재 화면을 갱신한다.
- 재연결: 먼저 구독하고 이벤트 버퍼링→REST room 및 afterSeq 조회(페이지 끝까지)→seq 중복 제거/정렬→버퍼 적용. seq는 문자열 정수 비교. 누락/업무 이벤트 역순 시 REST 재조회. 커밋 후 발행 실패 가능, REST 복구가 기준; 내구성 브로커 보장 없음. heartbeat 10초/재접속 지수 backoff 최대 30초 제안.

운영자 문의 목록은 공통 createdAt 정렬의 예외이다. 문의 목록은 제작/일반 각각 5개씩 독립 서버 페이지네이션(이전/다음 커서, 현재 페이지 표시)을 적용한다. 최근 메시지 시각 내림차순, 메시지 없는 방은 생성 시각, 동률은 방 ID 내림차순. 유형별 커서 이력 및 필터를 분리하고 채팅방 복귀 시 유지한다. 목록 실시간 이벤트 또는 재진입 시 첫 페이지 갱신, 이전 페이지는 현재 목록을 유지하고 새로고침 안내; 메시지·읽음 상태는 표시된 방만 갱신하며 중복 제거한다. 채팅방 내부 메시지 페이지네이션과 별개다. 커서는 type/status/search 및 lastActivityAt,id를 포함하여 검증한다. 기존 클라이언트 목록 기본 limit는 유지한다. 목록 갱신은 30초 폴링 및 방 복귀 시 재조회, 구독 중인 방 이벤트로 보조한다.

관련 기능: F-CHAT-002, F-CHAT-003, F-CHAT-005, F-CHAT-008. 이벤트별 payload는 위 계약 적용.

## 13. 알림 및 통계 API

**관련 문서** · [기능명세서 · 2.11 알림](./functional-spec.md#211-알림) · [업무 규칙 · 2.12 사이트 알림](./business-rules.md#212-사이트-알림) · [상세설계서 · 13. 알림 및 통계](./detailed-design.md#13-알림-및-통계) · [기능명세서 · 2.12 통계](./functional-spec.md#212-통계) · [업무 규칙 · 2.13 대시보드 및 통계](./business-rules.md#213-대시보드-및-통계)

### API-09-01 — GET `/notifications`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | cursor |
| 응답 및 조건 | items,unreadCount |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-NOT-002](./functional-spec.md#f-not-002-알림-목록폴링-p0) |
| 업무 규칙·완료 기준 | BR-NOT-01 · AC-57 · AC-57a |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-02 — GET `/notifications/unread-count`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | 없음 |
| 응답 및 조건 | count (30초 폴링) |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-NOT-002](./functional-spec.md#f-not-002-알림-목록폴링-p0) |
| 업무 규칙·완료 기준 | BR-NOT-01 · AC-57 · AC-57a |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-03 — POST `/notifications/acknowledge`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | ids:[string] |
| 응답 및 조건 | 204; 실제 열람한 본인 알림만 |
| 성공 상태 | 204 (조건 충돌 시 오류 계약 적용) |
| 기능 | [F-NOT-002](./functional-spec.md#f-not-002-알림-목록폴링-p0) |
| 업무 규칙·완료 기준 | BR-NOT-01 · AC-57 · AC-57a |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-04 — PUT `/notifications/{id}/read`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P1 |
| 요청 | {} |
| 응답 및 조건 | 204 |
| 성공 상태 | 204 (조건 충돌 시 오류 계약 적용) |
| 기능 | [F-NOT-003](./functional-spec.md#f-not-003-전체-알림읽음이동-p1) |
| 업무 규칙·완료 기준 | BR-NOT-01 · AC-51 · AC-57b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-05 — PUT `/notifications/read-all`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P1 |
| 요청 | {} |
| 응답 및 조건 | 204 |
| 성공 상태 | 204 (조건 충돌 시 오류 계약 적용) |
| 기능 | [F-NOT-003](./functional-spec.md#f-not-003-전체-알림읽음이동-p1) |
| 업무 규칙·완료 기준 | BR-NOT-01 · AC-51 · AC-57b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-06 — GET `/admin/dashboard/pending`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | 없음 |
| 응답 및 조건 | counts,workItems |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-STAT-001](./functional-spec.md#f-stat-001-운영자-대기-업무-p0) |
| 업무 규칙·완료 기준 | BR-APP-01 · AC-57 · AC-65 · AC-57a |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-07 — GET `/dashboard`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | C P1 |
| 요청 | botId(선택),period |
| 응답 및 조건 | bots,ongoingJobs,dailyUsage,outcomes |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-STAT-003](./functional-spec.md#f-stat-003-클라이언트-대시보드-p1) |
| 업무 규칙·완료 기준 | BR-STAT-01 · BR-STAT-02 · AC-29 · AC-30 · AC-57b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-08 — GET `/admin/dashboard`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P1 |
| 요청 | period,granularity(day/week/month) |
| 응답 및 조건 | members,bots,payments,refunds,top10,outcomes,usageSeries[{startDate,tokens}] |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-STAT-004](./functional-spec.md#f-stat-004-운영자-대시보드-p1) |
| 업무 규칙·완료 기준 | BR-STAT-01 · BR-STAT-02 · AC-29 · AC-30 · AC-57b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-09 — GET `/admin/members`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P1 |
| 요청 | cursor,limit |
| 응답 및 조건 | items[{id,name,status}],nextCursor,hasMore |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-STAT-004](./functional-spec.md#f-stat-004-운영자-대시보드-p1) |
| 업무 규칙·완료 기준 | BR-STAT-01 · BR-STAT-02 · AC-29 · AC-30 · AC-57b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### API-09-10 — GET `/admin/bots`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P1 |
| 요청 | cursor,limit |
| 응답 및 조건 | items[{id,name,status,workspaceId,usedTokens}],nextCursor,hasMore |
| 성공 상태 | 원본 계약 참조; 미표기 시 공통 상태 규칙 적용 |
| 기능 | [F-STAT-004](./functional-spec.md#f-stat-004-운영자-대시보드-p1) |
| 업무 규칙·완료 기준 | BR-STAT-01 · BR-STAT-02 · AC-29 · AC-30 · AC-57b |

공통 인증·소유권·상태 오류는 2장 및 15장 적용. 도메인별 조건은 이 절의 공통 처리 계약 및 14장 DTO 참조.

### 공통 처리 계약

사이트 알림만 지원. 이메일 발송·SMTP·재시도 제외. 회원 이메일 정보는 유지.

| 수신자 | 발생 조건 |
|---|---|
| 운영자 | 신규 제작·교체 신청, 자료 제출 완료, 생성 실패, 자동 테스트 미통과, 환불 신청 |
| 클라이언트 | 자료 제출·보완 요청, 견적 안내·만료, 결제 완료, 제작·교체 완료, 토큰 부족 기준 도달, 환불 결과 |

**구현된 알림 (2026-12-27 대조, `NotificationType` 16종)**

| 수신자 | 유형 |
|---|---|
| 운영자 | `PRODUCTION_REQUESTED` 제작 신청, `SUBMISSION_COMPLETED` 자료 제출, `PAYMENT_RECEIVED` 결제 완료·생성 시작, `GENERATION_FAILED` 생성 실패, `INSPECTION_READY` 검수 대기, `REFUND_REQUESTED` 환불 신청 |
| 클라이언트 | `SUBMISSION_REQUESTED` 자료 요청, `REVISION_REQUESTED` 보완 요청, `QUOTE_OFFERED` 견적 안내, `PAYMENT_COMPLETED` 결제 완료, `PRODUCTION_COMPLETED` 제작 완료, `PRODUCTION_IMPOSSIBLE` 제작 불가 판정·철회, `TOKEN_LOW` 토큰 10개 이하, `TOKEN_EMPTY` 토큰 0개, `REFUND_RESULT` 환불 결과 |

- `AUTO_TEST_FAILED`(자동 테스트 미통과)는 유형과 화면 문구만 있고 **보내는 코드가 없다.** 자동 테스트가 미통과하면 `AutoTestTx`가 작업 상태만 `TEST_FAILED`로 바꾸며, 운영자는 대시보드 대기 업무(생성 실패에 함께 집계)에서 확인한다. 위 표의 견적 만료 알림도 없다.
- 알림을 누르면 관련 화면으로 이동한다(#84 일부, 프론트 `notificationRoute.ts`). 개별·전체 읽음 API(09-04·05)는 아직 없다.

- P0: 핵심 업무 알림, 공통 헤더 아이콘·미확인 개수·목록, 30초 REST 폴링. P1: 전체 알림 항목, 개별·전체 읽음, 관련 화면 이동. 채팅 미확인 수는 실시간 별도 처리. P0 핵심 알림: 최초 제작 신청, 자료 요청·제출·보완, 견적 안내, 결제 완료, 생성 실패·자동 테스트 미통과, 제작 완료, 최초 환불 신청·결과. 나머지 알림은 P1.
- 알림 확인 처리 (P0): 알림 목록을 실제 열람하면 화면에 조회된 본인 알림만 확인 처리한다. 백그라운드 폴링은 확인 처리하지 않는다. P1 개별·전체 읽음 및 이동 유지. 지연 결제 운영자 알림도 P0이다.
- P0: 클라이언트 챗봇 관리 목록, 운영자 처리 대기 업무 현황 및 제작 작업 목록·상세(자료·견적·결제·생성·검수·이력 조회), 결제 상세 및 대기 업무 클릭 시 필터 목록 이동. P1: 클라이언트 전체 챗봇·진행 작업, 개별 챗봇 잔액·예약량·일별 사용량·답변 결과 분포(최근 30일). 운영자 회원·챗봇 현황, 결제·환불 통계, 토큰 사용량 상위 10개, 오늘/최근 7일/최근 30일/이번 달 선택.

운영자 사이드 메뉴는 대시보드(O01), 제작(O02), 문의(O13), 결제(O10), 환불(O08), 공지(O16) 6개를 노출한다(공지는 2026-12-15, 결제는 O10 구현 때 추가. O17은 O16 내부 화면). [화면설계서](./screens.md) 기준 O03/O05/O06/O07은 선택한 제작 작업 내부 화면, O04/O12는 문의 상세 채팅방, O09는 환불 상세, O11은 대시보드 하위 화면이다. O12 일반 문의 채팅 및 O11 상세 통계는 P1. O13 제작 문의는 P0, 일반 문의 영역은 P1. 기존 상담 업무 카드와 제작 상세 양쪽에서 동일 권한·상태 검증으로 업무 조작 가능하며 기존 API를 재사용한다.

문의 목록은 제작/일반 각각 5개씩 독립 서버 페이지네이션(이전/다음 커서, 현재 페이지 표시)을 적용한다. 최근 메시지 시각 내림차순, 메시지 없는 방은 생성 시각, 동률은 방 ID 내림차순. 유형별 커서 이력 및 필터를 분리하고 채팅방 복귀 시 유지한다. 목록 실시간 이벤트 또는 재진입 시 첫 페이지 갱신, 이전 페이지는 현재 목록을 유지하고 새로고침 안내; 메시지·읽음 상태는 표시된 방만 갱신하며 중복 제거한다. 채팅방 내부 메시지 페이지네이션과 별개다.

대시보드 기본 대기 업무 및 제작/문의/환불/결제 상세 이동은 P0, 회원·챗봇 목록과 토큰/응답 상세 통계 및 일별·주별·월별 차트는 P1(추가 조회 계약). Recharts 유지. KST 기준 달력 일/월 및 월요일 시작 주, 사용량은 확정 차감 원장 기준. 카드 선택 시 해당 필터의 상세 화면으로 이동한다.

- P1: 오늘은 시간별, 최근 7일·30일 및 이번 달은 일별 집계한다. KST 기준 오늘 포함, 이번 달은 1일부터 현재까지이다.
- P0: 질문 결과 기록. 외부 사이트 방문자용 질문 API에서 허용 도메인·위젯 인증·입력 형식(앞뒤 공백 제거 후 내부 공백 포함 500자 이하)·운영 가능 상태·빈도 및 동시 처리 제한을 통과한 요청만 집계한다. 수동 비활성·승인 전·환불 제한, 인증 실패, 잘못된 입력, 제한 초과, 검수·자동 테스트는 제외한다. 토큰 부족은 운영 가능 상태의 예외로 집계한다. 요청당 최종 결과 하나(ANSWERED 정상 답변 및 유효 캐시, FALLBACK 근거·맥락 부족, INSUFFICIENT_TOKEN 토큰 부족, ERROR 처리 오류·타임아웃)를 기록한다. 정상 답변만 1토큰 차감한다. 챗봇 ID·결과·시각을 저장하고 원문은 저장하지 않는다. 거절 요청은 필요 시 운영 로그에 분리한다.
- P1: 네 결과 유형을 양쪽 대시보드에 표시하며 합계는 집계 대상 건수와 일치한다. 날짜 기준 KST, 집계 시각 표시.

## 14. 공통 DTO 명세

원본 DTO 필드와 세부 조건을 보존한다. 앞 장의 고정 PRD 정책이 상충 문구보다 우선한다.

### 14.1 도메인 1

MemberView: id,role,status,email,name,phone,workspaceId(nullable). 연락 이메일은 로그인 식별자와 별개. 소개 화면은 정적, 일반 가입 P3 제외.

### 14.2 도메인 2

JobView: id,kind,botId,roomId,status,displayStatus,assignedAdminId,createdAt,updatedAt. JobDetail 추가: latestSubmission,latestQuote,pendingOrder,allowedActions,workEvents(페이지), 운영자 전용 생성/검수 요약. displayStatus는 업무 규칙 상태 전이 조합 계산, 결제 확인 우선. allowedActions는 서버 권한/상태에서 계산하며 보안 검증 대체 아님. 제출 metadata JSON: siteName,contactText,contactUrl,testQuestions:[string]. PDF 1개 20MB/100쪽, 텍스트 추출 가능, 질문 5개 이상. 재제출은 동일 POST, 이전 버전 보존. SubmissionView: id,jobId,version,fileName,sizeBytes,pageCount,siteName,contactText,contactUrl,testQuestions:[{id,text,kind,expectedPages,enabled}],createdAt. QuoteView: id,jobId,submissionId,amount,currency,reason,status,expiresAt,agreedAt. 7일, 새 견적은 이전 무효화(재등록은 #73에서 구현 예정, 현재는 작업당 견적 1건), 진행 결제 중 변경/취소 금지. 견적 만료 카드의 재안내 요청 버튼은 12장의 기존 STOMP SEND 계약으로 일반 텍스트 메시지(견적 재안내를 요청합니다.)를 전송한다. 별도 API 및 요청 상태는 없으며 새 견적 등록과 재동의는 기존 계약을 사용한다. 결제 후 계약 내 보완은 revision-request + submissions 재사용, 기존 결제 유지; 초과 별도 협의. PDF 업로드/파싱 실패 시 DB 상태 미변경 및 고아 파일 정리.

#### #36 1차 배포 DTO (2026-12-14 합의 반영)

모든 ID는 JSON 문자열이다. 아래 필드는 `JobView`와 같은 객체에 배치한다(구현: `AdminJobListItem`, `JobDetail.Customer`·`JobDetail.Admin`).

| 필드 | 제공 범위 | 형식과 출처 |
|---|---|---|
| `customerName` | 운영자 목록 | 작업 워크스페이스 소유자의 회원 이름(계정 모듈 조회 계약 `findWorkspaceOwnerNames`). 이름이 없으면 `null` |
| `siteName` | 운영자 목록 | 현재 제출본의 사이트명. 제출본 또는 사이트명이 없으면 `null` |
| `latestSubmission` | 공통 상세 | 현재 제출본의 `SubmissionView`. 없으면 `null` |
| `latestQuote` | 공통 상세 | 현재 견적의 `QuoteView`. 없으면 `null` |
| `pendingOrder` | 공통 상세 | 해당 제작 작업의 `PENDING`·`UNKNOWN` 주문 또는 현재 견적의 `CREATED` 주문 요약 `{id,quoteId,status,amount,currency,expiresAt}`. 미확정 결과 대조 주문을 우선 선택하며 대상이 없으면 `null` |
| `paymentSummary` | 운영자 상세 | 결제 모듈이 조회한 작업 결제 요약 `{id,orderId,status,amount,currency,paidAt}`. 운영자 응답에서 데이터가 없으면 `null`, 고객 응답에서는 키 생략 |
| `allowedActions` | 공통 상세 | 요청자에게 허용된 업무 동작 코드 배열. 없으면 `[]` |

- `pendingOrder`는 작업 및 봇 소속이 일치하는 주문을 대상으로 조회한다.
- `PENDING`·`UNKNOWN` 주문을 우선하고 이후 진행 슬롯, 생성 시각, ID의 내림차순으로 선택한다.
- `CREATED` 주문은 유효시간이 지나도 요약에 포함될 수 있다. 실제 버튼 활성 여부는 `allowedActions`를 기준으로 판단한다.
- 견적 및 결제 관련 `allowedActions` 코드·노출 조건은 API-03-03의 #281 견적·결제 허용 동작 확장 계약을 참조한다.

팀 확인 항목(미정): O02 고객·사이트 칸에 위 값을 쓰고 값이 없으면 `—` 표시, O03에서 주문·결제 요약만으로 표시 가능한지와 결제가 여러 건일 때 요약 선택 기준.

상세 `pendingOrder` 후보 상태와 `allowedActions` 코드·노출 조건은 #281에서 확정했다. 목록 및 상세의 `displayStatus`는 현재 견적의 `PENDING`·`UNKNOWN` 주문을 기준으로 결제 확인 중 상태를 판단한다. 환불이 진행됐거나 끝난 작업은 환불 표시를 가장 먼저 쓴다.

### 14.3 도메인 3

OrderView: id,botId,quoteId,kind,amount,currency,pgPaymentId,status,expiresAt,tokenQuantity,paymentId(nullable),pgCheckout{storeId,channelKey}(공개 설정만, 포트원 설정이 없는 환경은 null),productionJobId, 운영자 전용 customerId·customerName. PaymentView: id,orderId,botId,kind,productName,amount,currency,paidAt,status,refundedAmount,refundEligible,refundIneligibleReason,refundRequestId(nullable). refundIneligibleReason 값: UNSUPPORTED_PAYMENT_KIND, NO_REFUNDABLE_BALANCE, PAYMENT_NOT_PAID, NOT_INITIAL_PRODUCTION, PRODUCTION_NOT_COMPLETED, PAYMENT_ALREADY_REFUNDED, REFUND_REQUEST_BLOCKS_APPLICATION, TOKENS_USED. 상품 100/3000·500/10000·1000/18000, 서버 가격 고정. 주문 30분, PG 미확정이면 UNKNOWN/PENDING 유지, 시간만으로 실패 처리 금지. 서버 조회 금액·통화·거래 ID·상태 일치 확인 후 결제/생성 또는 충전 원장 원자 반영. 콜백·웹훅·대조 동일 서비스, 중복/역순 방어. 늦은 성공 업무 정책 확정, PG SDK 필드·서명·수동 승인·결과 조회·취소는 테스트 채널로 검증했다([검증 결과](./portone-v2-validation-results.md)). 환불 접수 전 진행 충전은 대조 완료 후 정산 대상으로 포함한다.

### 14.4 도메인 4

GenerationRun: id,versionId,status,startedAt,finishedAt,errorCode. TestRun: id,versionId,settingId,status,searchPassRate,outOfScopePassed,extractionFailureRate,passed,results[{questionId,passed,reasonCode,reason,expectedPages,matchedPages}]. sources: chunkId,page,title,excerpt (운영자 검수 전용, excerpt 200자). ApprovalView: job,botId,activeVersionId. ImpossibleView: job,refundRequestId. 자동 생성/추출/임베딩/검색/자동 테스트는 내부 서비스, 외부 실행 API 없음. 최신 후보·설정 자동 테스트 통과 필수(검색 80% 이상, 범위 밖 2/2, 추출 실패 10% 이하). 검수/자동 테스트 서비스 토큰 미차감. 최초 승인 기본 100 한 번, 교체 승인 기존 코드/잔액 유지. retrievalSettings 정확한 필드/범위는 검색 평가 후 상세설계 확정.

### 14.5 도메인 5

BotView: id,botName,siteName,lifecycle,manualActive,refundBlocked,serviceAvailable,displayStatus,activeVersionId,wallet,ongoingJobId. WalletView: available(실제 사용 가능),reserved,refundLocked,basicAvailable,paidAvailable; ERD wallet.available은 잠금 포함이므로 API에서 차감 계산. LedgerView: id,type,quantity,lotId,createdAt. type 값은 BASIC_GRANT, PURCHASE_GRANT, RESERVE, CONFIRM, RETURN, RECOVER(환불 회수), FORFEIT(탈퇴 포기). TokenUsageView: from,to,total,days[{date,used}](KST, 확정 차감 기준). 토큰 충전 대상은 발급 완료·환불 차단 아닌 봇, 수동 비활성/부족 가능. 원장 수정 API 없음. 설치 코드 최초 승인 이후만. origin 정확한 scheme/host/port, wildcard 금지. 위젯 iframe 부모 origin은 postMessage origin/source 및 CSP로 검증; 요청 body만으로 인증하지 않으며 비브라우저 위조 방지 한계 명시. 토큰 10분, 발급 IP 10/min, 질문 위젯 토큰 10/min·IP 30/min. 질문 앞뒤 공백 제거 후 내부 공백·줄바꿈 포함 500자 이하, 빈 입력·초과 거절. 요청 `{requestKey:"uuid",question:"배송 기간은?",context:[]}`; P0 context 최근 5쌍 `{question,answer}`, 각 답변 최대 4000자 제안, 전체 body 64KiB 제안. 서버 원문 저장/로그 금지. 응답 `{outcome:"ANSWERED",answer:"...",chargedTokens:1,contactText:null,contactUrl:null}`; FALLBACK/INSUFFICIENT_TOKEN/ERROR는 200 업무 결과, 0 차감, 문의처 또는 안전 안내. 사전 인증/상태/입력/빈도/동시 제한은 HTTP 오류 및 집계 제외. 부족 우선 검사→동시 슬롯(초기 10)→원자 예약 재검사; 부족이면 집계 1건. 개별 AI 30초, 전체 요청 60초, 예약 90초, 1분 회수. 동일 requestKey 재호출은 원문 미저장으로 답변 재생 불가: 409 QUESTION_ALREADY_PROCESSED/IN_PROGRESS, 재차감 금지. P2 캐시 적중도 1 차감, 별도 관리 API 없음. 방문자 출처 미노출.

### 14.6 도메인 6

RefundView: id,botId,kind,status,reason,requestedAt,estimatedAmount,finalAmount(nullable),pgStartedAt(nullable),settlementHold,items,allowedActions. RefundItemView: id,paymentId,amount,status,retryable(재시도 버튼 표시용); 운영자에게만 PG 시도 이력/오류. 최초 제작 귀책 전액+유료 충전 결제 미환불액 전액(사용분 포함), 기본 현금 환불 없음. 접수 즉시 신규 질문·충전·교체·일반 환불 차단, 기존 예약 및 접수 전 미확정 충전 주문을 모두 정리하고 성공 충전분까지 포함한 뒤 금액 확정 및 PG 실행. 최초 환불 정산 대상은 최초 제작비 전액, 유료 충전 결제 미환불액 전액(사용분 포함), 진행 중 결제 완료·미완료 교체 비용의 미환불 전액이다. 과거 정상 완료 교체 제외. 기존 예약·충전/교체 주문·진행 환불·지연 결제 취소 결과를 확정하고 성공 환불분 제외. PG 실행 시작 TX에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING(해당 비용 환불 성공 시 REFUNDED), 과거 COMPLETED 유지. 신규 일반 환불만 차단하며 정산에 필요한 기존 PG 대조 및 지연 결제 운영자 승인 환불/확정 실패 재시도는 허용한다. 일반 토큰 미사용 묶음 전체만(P1), 잠금 및 재검증. 교체 귀책 해당 결제만(P1). 자동 제작 불가 환불은 일반 취소/반려 불가, 판정 철회 별도. 성공 항목 재실행 금지, UNKNOWN은 대조만 수행. 최초 제작·교체 귀책 및 LATE_PAYMENT 확정 실패 항목만 재시도; 일반 토큰 환불 확정 실패는 잠금 해제 후 새 신청 필요. 전 항목 성공 후 완료. 금액은 서버 산정. PG 호출 전 PROCESSING 커밋.

### 14.7 도메인 7

RoomView: id,type,status,lastActivityAt,assignedAdmin:{id,name}|null,canSend,canTransfer,canForceTransfer,lastAdminActionAt,forceTransferAvailableAt,activeJobId,lastMessage,lastSeq,unreadCount(P1). currentCard: jobId,displayStatus,quoteSummary,allowedActions[]; 역할별 계산, 비담당은 안내만. 입력란 위 고정, 과거 이력 별도, 일반 문의 카드 없음. 종료 제작방은 텍스트 허용, 업무 조작 금지. 일반 문의 CLOSED 읽기 전용. 공개 읽음 커서는 인계 후 감소하지 않는다. 강제 인계는 활성 운영자, 예외 사유 필수 및 감사 기록.



### 14.8 도메인 8

NotificationView: id,type,message,resourceType,resourceId,createdAt,readAt(P0). title은 두지 않고 프론트가 type으로 제목을 표시한다; message는 DB summary. P0 핵심 이벤트 및 P1 추가 이벤트는 업무 규칙 알림 정책. 이메일 없음. P0 목록 열람 시 실제 표시된 본인 알림 ID만 확인 처리한다. GET 및 폴링은 변경하지 않는다. 통계 네 결과 ANSWERED/FALLBACK/INSUFFICIENT_TOKEN/ERROR, 일별 사용량 원장 기준, 질문 원문 없음. 내 챗봇 내부 대시보드, 토큰 결제 독립 메뉴. 운영자 TOP10 기간 사용량. 집계 API는 내부 데이터 조회만.

## 15. 오류 코드

| HTTP | code | 의미 |
|---|---|---|
| 400 | VALIDATION_FAILED, INVALID_ORIGIN, INVALID_PDF | 입력/파일 오류 |
| 401 | UNAUTHENTICATED, WIDGET_TOKEN_EXPIRED | 인증 필요 |
| 403 | FORBIDDEN, CSRF_INVALID(적용 미결정), ORIGIN_NOT_ALLOWED, PROFILE_REQUIRED | 권한/보안 |
| 404 | RESOURCE_NOT_FOUND | 없음 또는 타 고객 |
| 409 | INVALID_STATE, ROOM_ASSIGNED_TO_OTHER, ROOM_CLOSED | 업무/담당 충돌 |
| 409 | QUOTE_EXPIRED, QUOTE_INVALIDATED, PAYMENT_PENDING, ORDER_EXPIRED | 견적/결제 충돌 |
| 409 | BOT_UNAVAILABLE, REFUND_BLOCKED, REFUND_NOT_ELIGIBLE, RESERVATION_PENDING | 운영/환불 충돌 |
| 409 | TEST_NOT_PASSED, REPLACEMENT_IN_PROGRESS, IDEMPOTENCY_CONFLICT | 검수/중복 |
| 409 | QUESTION_ALREADY_PROCESSED, QUESTION_IN_PROGRESS | 질문 재호출 |
| 409 | COMMENTS_DISABLED | 게시판 댓글 비허용 글 (부록 C) |
| 413 | PAYLOAD_TOO_LARGE | 파일/프레임/본문 초과 |
| 429 | RATE_LIMITED, AI_CONCURRENCY_LIMIT | 사전 제한, Retry-After 가능 |
| 500 | INTERNAL_ERROR | 내부 오류, 세부 노출 금지 |
| 503 | SERVICE_UNAVAILABLE | 일시 장애 |
| 409 | WITHDRAWAL_REQUESTED, WITHDRAWAL_BLOCKED | 탈퇴 신청 후 신규 업무 제한 / 정리할 항목이 남아 탈퇴 완료 불가 (#70) |
| 409 | PAYMENT_APPROVAL_FAILED, PAYMENT_CONFIRMATION_REJECTED | PG 승인 실패 / PG 거래 정보가 주문과 불일치 |
| 503 | PAYMENT_GATEWAY_UNAVAILABLE, WEBHOOK_PROCESSING_UNAVAILABLE | 결제사 설정 없음·연결 불가 / 웹훅을 아직 확정할 수 없음(재전송 필요) |

PG 금액 불일치 등은 내부 대조 기록 및 안전한 오류로 처리, 결제 성공 표시 금지. 방문자 처리 시작 후 AI 오류는 ERROR 업무 결과로 구분. 모든 오류 코드의 상세 메시지는 프론트 번역 가능, 서버 code 기준 분기.

| HTTP | code | 의미 |
|---|---|---|
| 409 | INITIAL_JOB_EXISTS | 본인 기존 작업 안내. **구현:** 공통 오류 형식에 `detail:{jobId,roomId}`(문자열 ID)를 추가해 응답 |

**구현된 오류 코드 (2026-12-27 dev 대조):** 위 표 중 실제 `ErrorCode` enum으로 존재하는 것은 아래뿐이다. 나머지는 해당 기능 구현 때 추가한다.

| enum | code (HTTP) |
|---|---|
| `CommonErrorCode` | VALIDATION_FAILED(400), UNAUTHENTICATED(401), FORBIDDEN(403), RESOURCE_NOT_FOUND(404), INVALID_STATE(409), PAYLOAD_TOO_LARGE(413), RATE_LIMITED(429), INTERNAL_ERROR(500), SERVICE_UNAVAILABLE(503) |
| `AccountErrorCode` | PROFILE_REQUIRED(403), WITHDRAWAL_REQUESTED(409), WITHDRAWAL_BLOCKED(409) |
| `ChatbotErrorCode` | INVALID_ORIGIN(400), REFUND_BLOCKED(409), QUESTION_ALREADY_PROCESSED(409), QUESTION_IN_PROGRESS(409) |
| `WidgetErrorCode` | WIDGET_TOKEN_EXPIRED(401), ORIGIN_NOT_ALLOWED(403), AI_CONCURRENCY_LIMIT(429), BOT_UNAVAILABLE(409) |
| `ApplicationErrorCode` | INITIAL_JOB_EXISTS(409), INVALID_PDF(400), PAYMENT_PENDING(409), QUOTE_INVALIDATED(409), QUOTE_EXPIRED(409) |
| `KnowledgeErrorCode` | TEST_NOT_PASSED(409) |
| `PaymentErrorCode` | PAYMENT_PENDING(409), ORDER_EXPIRED(409), PAYMENT_APPROVAL_FAILED(409), PAYMENT_CONFIRMATION_REJECTED(409), WEBHOOK_PROCESSING_UNAVAILABLE(503), PAYMENT_GATEWAY_UNAVAILABLE(503) |
| `RefundErrorCode` | REFUND_NOT_ELIGIBLE(409) |
| `SupportErrorCode` | ROOM_ASSIGNED_TO_OTHER(409) |
| `BoardErrorCode` | COMMENTS_DISABLED(409) |

- CSRF 실패는 별도 `CSRF_INVALID`가 아니라 `FORBIDDEN`(403)으로 응답한다(`GlobalExceptionHandler`가 `AccessDeniedException`을 공통 처리).
- 게시판: COMMENTS_DISABLED(409)는 `BoardErrorCode`로 구현했다(부록 C).
- 미구현: ROOM_CLOSED, RESERVATION_PENDING, REPLACEMENT_IN_PROGRESS, IDEMPOTENCY_CONFLICT, CSRF_INVALID(위 CSRF 항목대로 FORBIDDEN 사용).
- 오류 응답 `requestId`는 `RequestIdFilter`가 요청마다 서버에서 새로 만든 값이며 응답 헤더 `X-Request-Id`와 같다(클라이언트가 보낸 값은 쓰지 않음). `fieldErrors`는 입력 검증 실패에만 붙는다.

## 16. 기능·화면·업무 규칙 추적

**관련 문서** · [PRD · 5. 완료 기준](./prd.md#5-완료-기준) · [상세설계서 · 17. 테스트 및 기능 추적](./detailed-design.md#17-테스트-및-기능-추적) · [ERD · 11. 기능 추적 및 검증](./erd.md#11-기능-추적-및-검증)

| 기능 그룹 | API 절 | 화면 | 핵심 테스트 |
|---|---|---|---|
| ACC | 2 | P01/P02/P04/C16 | OAuth 역할/소유/프로필 |
| APP/QUO/REP | 3,5 | C02~06/C13/O02~07 | 제출 버전/견적 만료/교체 |
| PAY | 4 | C06/C10/C11/O10 | 중복 웹훅/금액/UNKNOWN |
| GEN | 5 | O07 | 자동 테스트/승인/재시도 |
| BOT/TOK/CACHE | 6 | C01/C07~10/C15/V01 | 도메인/경합/버전/원장 |
| REF | 7 | C12/O08~09 | 예약/부분 실패/재시도 |
| CHAT | 8 | C03/C04/C14/O04 | 담당 경합 AC70/인계/복구 |
| NOT/STAT | 9 | N01/C17/O01/O11 | 소유권/집계/폴링 |
| BRD | 부록 C (API-10) | C18/O16/O17 | 운영자 전용 작성/댓글 허용/본문 텍스트 처리/소프트 삭제 |
| OPS | 전 절 | 공통 | CI/보안/부하/보존; 별도 공개 관리 API 없음 |

P0 먼저 구현, P1/P2는 기능 플래그/미등록 경로로 분리. 내부 생성·스케줄러·원장·캐시·삭제 작업은 외부 조작 API 미제공. 계약 테스트: 성공/실패/타 고객/비담당/상태 경합/재전송/재연결, MySQL 통합 및 PG sandbox 검증. OpenAPI 기계 판독 YAML과 DTO 실제 코드 생성은 후속 구현 단계에서 동기화; 본 문서는 Markdown 계약 초안이며 실행 검증 없음.

개별 API의 F·BR·AC는 개정 기능명세에서 연결한 초안이며 전수 검증 전이다. 기존 화면 그룹 매핑은 유지하되 개별 화면 연결은 후속 검증한다.

## 17. 미결정 사항 및 기술 검증

### 미확정 및 검증 항목

- 멀티 턴 최근 5쌍·React 임시 저장·초기화 방식은 확정. 연속 질문 품질, 추가 AI 비용·전체 응답 지연 및 작업량 검증 필요. 기존 자동 검색 테스트 유지, P0 연속 질문 평가 필수.
- C-01 확정 (2026-12-07, #12): 답변 `claude-haiku-5-5`(Anthropic), 임베딩 `voyage-4`(Voyage AI), 운영 클라이언트 구현 완료. C-10 근거 임계값 0.25 적용(#193, #230에서 0.35 → 0.25). C-12 JWT는 보안정책 부록으로 결정. 근거·데이터 정책은 [PRD 9장](./prd.md#9-미확정-사항-및-기술-검증-항목).
- **C-04 확정 (2026-12-08, #23):** EC2는 t4g.small(2 vCPU·2GiB, 시드니 ap-southeast-2, Ubuntu 24.04 LTS Arm64, CPU 크레딧 standard, `-Xmx1g` + 스왑 2GB)로 시작한다. M2(12/12) 직후와 기본 기능 완성 후(12/21~22) 두 차례 측정해 부족하면 4GiB로 한 단계 상향할 수 있다.
- 실제 AI 비용·한도(C-02, PoC 1차 확인. PDF 쪽수·질문 난도별 가격 산정 실험은 계획 단계 — [PRD 9장](./prd.md#9-미확정-사항-및-기술-검증-항목)), EC2 성능 측정(C-04 상향 판단). 기술 버전은 [기술 스택](./tech-stack.md) 1장으로 고정됨.
- 포트원 테스트 채널의 수동 승인·부분 취소·멱등성은 검증을 마쳤다(C-05~C-07, [검증 결과](./portone-v2-validation-results.md)). 실제 결제 채널 계약, 상용 환불·개인정보 법적 적합성은 남음. 임시 상품 가격은 확정 판매가가 아님.
- 결제 유효시간 30분, 예약 정리 및 항목별 환불 정책은 확정. 늦은 PG 성공, 실제 부분 취소 복구, 법정 보존 및 캐시 개인정보 검증은 남음.
- 운영자 사전 등록, 담당자 종료·읽음 기준, [ERD](./erd.md) 및 [API 명세서](./api.md) 계약은 승인됨. 실제 구현 검증은 남음.
- 일정 및 담당자별 작업량, P1 착수 시점 팀 승인 필요.
- [기술 스택 문서](./tech-stack.md)는 2026-12-14 실제 세팅 기준으로 개정(v2). 환불·교체·캐시 관련 AC 참조 개정은 남음.
- C-01(AI 제공자·모델), C-04(EC2 사양), C-10(근거 임계값), C-11(질문 재구성 실패), C-12(JWT)는 확정·적용, C-03(기술 버전)은 사실상 확정([PRD 9장](./prd.md#9-미확정-사항-및-기술-검증-항목)). C-05~C-07(수동 승인·채널·부분 환불)은 테스트 채널로 검증했다. C-02, C-08, C-09, C-13~C-16 미확정: 비용·한도·한국어 품질, 제작 가격, 토큰 판매가, 질문 키 보존 기간, 개인정보·법률, 캐시 개인정보·경합, 일정. 기술 검증 또는 팀 승인 후 확정한다.
- 업무 카드 이력(API-08-04): `work_events.event_key`의 이벤트별 생성 규칙, 동일 조작의 중복 이력 방지 및 이벤트별 대상 식별자 계약은 #281에서 확정했다. 기존 `(job_id, id)` 인덱스를 사용하는 `createdAt DESC, id DESC` 페이지 분할 쿼리의 실행 계획 확인은 남아 있다. 상세는 [ERD 12장](./erd.md#12-미결정-사항-및-기술-검증)을 참조한다.


JWT 회의 항목은 보안정책 부록으로 결정됐고 회전·폐기까지 구현했다(#66, 부록 B.2). 연결 중인 STOMP의 강제 종료만 남았다(#143). `/auth/csrf`는 만들지 않고 `XSRF-TOKEN` 쿠키로 대체했다(폐기 후보). C-10 근거 임계값은 dense 최고 코사인 0.25로 적용(#193·#230, [검색 평가 결과](search-eval-results.md)). PG 실제 필드, context 상한(5쌍·답변 4,000자), 오류 부가 필드 위치 및 개별 성공 상태는 구현으로 확정됐다(부록 B). 도메인 수정은 기존 POST/DELETE 조합의 적합성 및 별도 수정 API 필요 여부 검토(신규 경로 미확정).

## 18. 변경 이력

v0.9: 인터뷰 9개 A 반영, 기존 경로 보존, API ID 및 상세 계약 추가, PRD 확정 정책 통합. OpenAPI 별도 작성.

v3 (2026-12-27): dev 최신 코드(2026-12-25 저녁) 대조. 3장 구현 열, 02-06·08·09, 03-12~14, 04-01~09, 05-07~10, 06-14, 07-01~08의 구현 메모와 성공 상태, 13장 알림 16종·운영자 메뉴 6개, 14장 DTO, 15장 구현된 오류 코드, 17장, 부록 B 전체, 부록 C(구현 완료)를 갱신. 04-04 운영자 전용 항목(#370), 04-06 실패 웹훅 503(3차 통합 테스트), 지연 결제 AC-63c 연결 추가. 경로·ID·제목은 바꾸지 않음.

#281 (2026-12-19): API-08-04 공개 이벤트 및 대상 식별자 확장, API-03-03 견적·결제 allowedActions와 pendingOrder 계약 보완, 제작 결제 변경 신호 발행 규칙 추가. (결제 담당 반영 요청, 2026-12-27 반영. 요청 작성 뒤 #80에서 추가된 제작 불가 이벤트 2종과 동작 코드 2종을 함께 넣음)

v2.2 (2026-12-15): 게시판 API 설계 추가 — 3장 목록에 API-10-01~08, 15장 `COMMENTS_DISABLED`, 16장 BRD 행, 부록 C(API 계약·DTO·오류), 12장·사이드 메뉴 문구(운영자 메뉴 5개). 공지 P0(12/18 이전 구현·시연 범위), 이벤트 P2.

v2.1 (2026-12-14): 팀 제안 반영 — API-03-02·03-03에 #36 목록·상세 계약, 14.2에 #36 1차 배포 DTO, API-03-12에 #37 최초 등록 조건·성공 처리, 5장 공통 처리 계약의 견적 등록 문구 교체, API-04-01에 #37·#38 신규 제작 주문 검증 오류 표 추가.

v2 (2026-12-14): dev 최신 코드 대조. 머리말·2장(JWT·CSRF·PROFILE_REQUIRED 허용 경로)·3장(구현 열)·API-02-03·02-06·12장(STOMP CONNECT)·15장(구현된 오류 코드)·17장 갱신, 부록 B(구현 현황 및 명세와의 차이) 추가. 경로·ID는 바꾸지 않음.

v1 (2026-12-08): API-08-04에 업무 카드 이력 조회 규칙(공개 유형·역할별 필드·30건 커서 페이지·커서 오류 400·빈 목록 응답) 추가. 설계 문서 수정 제안 반영, dev 코드(`WorkEventQueryService`, `SupportRoomWorkEventsTest`) 대조. 17장에 C-04 확정(EC2 t4g.small, #23)을 PRD 9장과 같게 반영.

## 부록. JWT 인증 API 계약

C-12 중 발급·갱신·폐기 및 STOMP 인증에는 이 절을 적용한다. REST 기본 경로는 기존 `/api/v1`을 따른다.

- **API-02-02** · 기존 Google OAuth 콜백 성공 시 현재 인증을 생성하고 Refresh 쿠키를 설정한다. 기존 역할별 화면으로 리다이렉트한다. 리다이렉트 URL에는 토큰을 넣지 않는다.
- **API-02-10** · `POST /auth/refresh` (전체 경로 `/api/v1/auth/refresh`). 브라우저는 로그인 직후 최초 발급, 페이지 새로고침 후 인증 복원 및 이후 갱신에 이 경로를 사용한다. 요청 본문 없이 Refresh 쿠키와 적용되는 CSRF 증명을 전송한다. 유효하면 `200`, `{"data":{"accessToken":"…","expiresIn":1800}}`과 회전된 Refresh 쿠키를 반환한다. `expiresIn`은 초 단위이며 절대 인증 만료가 먼저 도래하면 그에 맞춰 줄인다. 누락·만료·폐기·불일치는 공통 형식 `401`이며 CSRF 실패는 `403`이다. 토큰 발급 응답은 `Cache-Control: no-store`를 적용한다. 회전 후 옛 쿠키를 다시 쓰면 401이며 현재 인증은 유지한다(구현 #66). 프로필 미완료 계정에서도 갱신을 허용하며 발급 후 기존 접근 제한을 적용한다.
- **API-02-06** · 기존 `POST /auth/logout`은 해당 요청과 일치하는 현재 인증을 폐기하고 Refresh 쿠키를 만료시킨다. 정상 응답은 기존 `204`다. 쿠키로 인증하는 요청에는 CSRF 방어를 적용한다.
- 관리 HTTP 요청과 `/ws`의 STOMP CONNECT 프레임은 `Authorization: Bearer <accessToken>`을 사용한다. 폐기되거나 만료된 인증의 연결은 종료하며(자동 종료는 미구현 #143), 새 Access Token으로 재연결할 수 있다. 기존 화면·목적지·권한·누락 조회 계약을 따른다.

[JWT 적용 기준](./security-policy.md#부록-jwt-인증-적용-기준)

---

## 부록 B. 구현 현황 및 명세와의 차이 (2026-12-14 dev 기준)

> **2026-12-27 갱신:** 제목의 날짜는 다른 문서의 링크를 지키려고 그대로 두었다. 아래 내용은 dev 최신 코드(2026-12-25 저녁) 기준이다.

> 경로는 모두 `/api/v1` 아래(루트 표시 제외). 컨트롤러 이름은 `backend/src/main/java/com/ragdesk/platform/` 기준 패키지. "차이"는 본문 계약과 다른 현재 동작이며, 명세를 바꿀지 코드를 바꿀지는 담당자가 정한다.

### B.1 공통

| 항목 | 현재 구현 |
|---|---|
| 성공 응답 | `ApiResponse` → `{"data":…}`. 목록은 `CursorPage` → `{"items":[],"nextCursor":null}` |
| 오류 응답 | `ErrorResponse` → `{code,message,requestId,fieldErrors?}` (NON_NULL). `INITIAL_JOB_EXISTS`만 `detail` 추가 |
| ID | BIGINT는 JSON 문자열. 요청 경로의 ID는 Long |
| 커서 | 마지막 항목 id(또는 정렬 키)를 Base64url로 감싼 불투명 문자열. 형식 오류는 400 `VALIDATION_FAILED` |
| 페이지 크기 | 기본 30·최대 100(`limit` 받는 API). `limit`을 받지 않고 30건 고정: 05-01, 05-03, 06-10, 07-02, 08-04, 10-06. 10-01은 10건씩 번호 페이지 |
| 인증 | 위 2장. 로컬·테스트 프로파일에서만 개발용 헤더 `X-Dev-User-Id`·`X-Dev-Role`(`DevLoginFilter`) |
| 보안 체인 | 위젯 체인(`/widget/**`, `/api/v1/widget/**`, `/widget-assets/**`: 인증·CSRF·X-Frame-Options 없음)과 관리 체인(나머지) 2개 |
| 공개 경로 | `/api/health`, `/actuator/health`, `POST /auth/refresh`, `POST /auth/logout`, `GET /ws`, `POST /webhooks/portone`(서명 검증), 위젯 체인 |

### B.2 계정 및 인증

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 02-01·02 | Spring `oauth2Login` + `account.auth.AuthSecurityCustomizer` | state·nonce는 서버 세션 대신 서명 쿠키(`CookieOAuth2AuthorizationRequestRepository`). 성공 시 인증 행 교체 후 `rd_refresh` 쿠키 설정 → `/login`(P02)으로 리다이렉트, 프론트가 `/auth/refresh`로 Access Token을 받음. 실패 시 `/login?error` |
| 02-04 `GET /me` | `MeController` | `MemberView{id,role,status,email,name,phone,workspaceId}` — 명세와 같음 |
| 02-05 `PUT /me/profile` | `MeController` → `ProfileService` | 요청 `{email,name,phone}` 모두 필수(전화번호 형식 검사). 최초 워크스페이스 원자 생성 |
| 02-06 `POST /auth/logout` | `AuthController` → `LoginSessionService` | 204. 쿠키가 현재 인증과 일치하면 DB 인증 행 폐기(#66), 쿠키는 항상 만료. 인증 없이 허용, CSRF 적용. **차이:** 연결 중인 STOMP는 끊지 않음(#143) |
| 02-07 `PATCH /me/profile` | `MeController` | P1이지만 구현됨. 보낸 필드만 변경 |
| 02-08 `GET /me/withdrawal-eligibility` | `WithdrawalController` → `WithdrawalEligibilityService` | `{eligible,blockers[{type,botId,refId}],forfeitSummary{basicTokens,paidTokens,totalTokens}}` (#70) |
| 02-09 `POST /me/withdrawal` | `WithdrawalController` → `WithdrawalService`·`WithdrawalTx` | 요청 `{agreeForfeit:true}`. 204 완료 또는 신청 접수 후 409 `WITHDRAWAL_BLOCKED` (#70) |
| 02-10 `POST /auth/refresh` | `AuthController` → `TokenRefreshService` | `{accessToken,expiresIn}`(초), `Cache-Control: no-store`. 매번 새 Refresh 쿠키로 회전(#66), 절대 만료 7일은 그대로. 옛 쿠키 재사용은 401이고 현재 인증은 유지. 실패는 모두 401, 거절 이유는 서버 로그에만 남김 |

### B.3 제작·자료·견적

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 03-01 `POST /production-jobs` | `ProductionJobController` → `ProductionJobService.apply` | 201 `JobView`. 후보 챗봇(PROVISIONING)·제작 상담방·작업(CONSULTING, kind `INITIAL`) 원자 생성, 운영자 알림 `PRODUCTION_REQUESTED`. 진행 중이면 409 `INITIAL_JOB_EXISTS` + `detail{jobId,roomId}` |
| 03-02 `GET /production-jobs` | `ProductionJobQueryService.listJobs` | 쿼리 `status`·`kind`·`cursor`·`limit`. 고객은 `JobView`, 운영자는 `JobView` + `customerName`·`siteName`(`AdminJobListItem`) |
| 03-03 `GET /production-jobs/{jobId}` | `ProductionJobQueryService.getJob` | `JobView` + `latestSubmission`·`latestQuote`·`pendingOrder`·`allowedActions`, 운영자는 `paymentSummary` 추가. `allowedActions` 11종과 `pendingOrder` 우선순위는 본문 #281 계약대로. #36 합의대로 `workEvents`·생성/검수 요약은 키 생략(#79 예정, 업무 카드 이력은 08-04 사용) |
| 03-04 `…/submission-request` | `SubmissionFacade.requestSubmission` | 본문 없음. CONSULTING → SUBMISSION_REQUIRED, `claimForAction`, 고객 알림 |
| 03-05 `POST …/submissions` | `SubmissionFacade.submit` | multipart: 파트 `file`(정확히 1개) + `metadata`(JSON `{siteName,contactText,contactUrl,testQuestions[]}`). 201 `SubmissionView` + `roomId`. 업로드 후 DB 저장 실패 시 이번 파일만 삭제 |
| 03-06 `GET …/submissions` | `SubmissionQueryService.list` | 이력 목록, `cursor`·`limit` |
| 03-07 `GET /submissions/{id}/file` | `SubmissionFileController` | `{url,expiresAt}`, 5분. 운영은 S3 Presigned GET, 로컬·테스트는 서명 링크 `GET /submissions/{id}/file/content?expires=&sig=`(같은 로그인 사용자만, 표에 없는 추가 경로) |
| 03-08 `PUT /submissions/{id}/test-questions` | `knowledge.TestQuestionController` → `TestQuestionService.editByAdmin` | 요청 `{questions:[{id?,text,kind,expectedPages[],enabled}]}`, 응답 질문 목록. 최신 제출본이고 작업이 REVIEWING·PAID_REVISION_REVIEW·INSPECTION일 때만(테스트 진행 중 TESTING 포함 그 밖은 409). 담당 운영자 선점(`claimForAction`) 후 질문 버전(`question_revision`) +1 |
| 03-09 `…/revision-request` | `SubmissionFacade.requestRevision` | 요청 `{reason}` 필수. REVIEWING → REVISION_REQUIRED |
| 03-11 `…/cancel` | `SubmissionFacade.cancelJob` | 요청 `{reason?}`(본문 생략 가능). 미해결 주문이 있으면 409 `PAYMENT_PENDING` |
| 03-12 `POST …/quotes` | `QuoteController` → `QuoteService.offer` | 201 `QuoteView`. `REVIEWING`이고 기존 견적이 없을 때만. **차이:** 견적 변경·만료 후 재등록 없음(#73) |
| 03-13 `GET …/quotes` | `QuoteService.listHistory` | 최신순 배열 전체 |
| 03-14 `POST /quotes/{id}/agree` | `QuoteService.agree` | 고객만. 반복 호출은 같은 결과 |
| 03-10, 03-15 | — | 미구현 (결제 후 보완 완료 #80의 남은 부분, 교체 #78) |

### B.4 결제

| API | 현재 동작·차이 |
|---|---|
| 04-02 `GET /token-products` | `TokenProductController`. 로그인만 필요. `{products:[{code,quantity,amount,currency}]}` — 값은 `application.yml`의 `app.token.products`(TOKEN_500: 500개·10,000원, TOKEN_100: 100개·3,000원, TOKEN_1000: 1,000개·18,000원) |
| 04-01 `POST /quotes/{id}/payment-orders` | `PaymentOrderController` → `PaymentOrderService`. 201 `OrderView`. 같은 작업에 끝나지 않은 주문이 있으면 409 `PAYMENT_PENDING`이고, 고객은 상세의 `pendingOrder`로 결제를 이어감. 30분이 지난 결제 전 주문은 이때 만료 처리 |
| 04-03 `POST /bots/{id}/token-orders` | `TokenOrderController` → `TokenPaymentOrderService`. 201 `OrderView`. 열린 충전 주문이 여러 개 생기는 것은 막지 않음 |
| 04-04 `GET /payment-orders/{id}` | `PaymentOrderViewService`. 운영자는 고객 정보 추가 |
| 04-05 `POST /payment-orders/{id}/confirm` | `PaymentReconcileFacade`: 승인 시작 기록(TX) → PG 호출(TX 밖) → 결과 반영(TX). 200 또는 202 |
| 04-06 `POST /webhooks/portone` | `PortOneWebhookController` → `WebhookService`. 204·400·503. 이벤트 키는 `pg_events`로 중복 방지 |
| 04-07·08 `GET /payments`, `/payments/{id}` | `PaymentQueryController` → `PaymentViewService`. **차이:** 쿼리는 `cursor`·`limit`만(기간·유형 필터 없음) |
| 04-09 | 미구현 (#75). 미확정 결제를 스스로 정리하는 스케줄러와 지연 결제 처리도 없음 |

`PaymentGateway`의 실제 구현은 `PortOnePaymentGateway`이며 `prod` 프로필에서 포트원 키가 모두 있을 때만 뜬다. local·test는 `FakePaymentGateway`를 쓴다. 현재 코드는 **테스트 채널 결제만 승인·조회·환불**하도록 확인한다.

### B.5 RAG 생성·검수

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 05-01 `GET …/generation-runs` | `GenerationRunController` | 운영자만. 최신순 30건 고정 + `cursor`. 없는 작업이어도 빈 목록 |
| 05-02 `POST …/generation-retry` | `GenerationRunController` → `GenerationServiceImpl.retryGeneration` | **202** `GenerationRunView`. **차이:** 요청 본문(청킹 길이·중첩) 없음 — 같은 설정으로만(P1 #82). GENERATION_FAILED·TEST_FAILED에서만, 진행 중이면 기존 실행 반환 |
| 05-03 `GET …/test-runs` | `TestRunController` | 운영자만, 30건 고정 |
| 05-04 `GET /test-runs/{runId}` | `TestRunController` | `TestRunView{id,versionId,settingId,status,searchPassRate,outOfScopePassed,extractionFailureRate,passed,createdAt,results[]}` |
| 05-06 `POST …/test-runs` | `TestRunController` → `AutoTestService.retest` | 담당 운영자(O*). **202** `{runId,status:"RUNNING"}`, 채점은 백그라운드. TEST_FAILED·INSPECTION에서만 |
| 05-07 `POST …/inspection-questions` | `InspectionService` | 담당 운영자, `INSPECTION`에서만. `{outcome,answer,reason,sources[]}` |
| 05-08 `POST …/approve` | `ApprovalService` | 요청 `{manualInspectionConfirmed:true}`. 챗봇 활성화·기본 100개·작업 `COMPLETED`·고객 알림을 한 트랜잭션으로 |
| 05-09·10 `…/impossible`, `…/impossible-withdrawal` | `ImpossibleJudgementService` | 요청 `{reason}`, 응답 `{job,refundRequestId}`. 판정 회차마다 환불 자동 등록, 철회는 PG 실행 전까지만 (#80) |
| 05-05 | — | 미구현 (설정 조정 #82) |

### B.6 챗봇·위젯·토큰

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 06-01·02 | `BotController` → `BotManagementService` | **차이:** `BotView{id,botName,siteName,lifecycle,manualActive,refundBlocked,serviceAvailable,activeVersionId,welcome,color,contactText,contactUrl}`(마지막 4개는 표시 설정 화면 C15용, #83) — 명세의 `displayStatus`·`wallet`·`ongoingJobId` 없음. 목록은 `CursorPage`(nextCursor 항상 null, 승인 전 PROVISIONING 챗봇은 목록에서 제외) |
| 06-03 | `BotController` | `{publicId,scriptCode,origins[]}`. `scriptCode` = `<script src="{app.widget.base-url}/widget/loader.js" data-public-id="…" async></script>` (운영 값은 `WIDGET_BASE_URL`) |
| 06-04~06 | `BotController` | 목록은 `CursorPage`(nextCursor 항상 null). 추가 201 `{id,origin}`, 삭제 204. 정규화 `OriginNormalizer`(http/https, 기본 포트 보충, 경로·쿼리·사용자 정보·와일드카드 거절 → 400 `INVALID_ORIGIN`) |
| 06-07 `PUT …/activation` | `BotController` | 요청 `{active:boolean}`, 응답 `BotView`. 환불 차단 중 켜기 409 `REFUND_BLOCKED` |
| 06-08 `PATCH …/settings` | `BotController` → `BotManagementService.updateSettings` | 요청 `{siteName?,contactText?,contactUrl?,botName?,color?,welcome?}`, 응답 `BotView`. 새 `bot_settings` revision 생성 + `active_setting_id` 교체(`Bot.changeActiveSetting`, ISSUED만). 문의처 둘 다 비면 400, 환영 문구 필드명은 `welcome`(명세 초안의 `welcomeMessage`에서 변경) |
| 06-09·10 | `TokenWalletController` | 소유권 먼저(남의 챗봇 404). 지갑 없으면 모두 0. 원장 30건 고정 + `cursor` |
| 06-11 `GET /widget/loader.js` | `WidgetFrameController` | `classpath:widget/loader.js`, 짧은 캐시(5분) |
| 06-12 `GET /widget/{publicId}` | `WidgetFrameController`·`WidgetFramePage` | iframe HTML(`/widget-assets/widget-frame.js`·`.css` 참조) + 챗봇별 CSP `frame-ancestors`(허용 도메인 없으면 `'none'`). 오류도 HTML |
| 06-13 `POST /widget/{publicId}/sessions` | `WidgetSessionController` → `WidgetSessionService` | 요청 `{parentOrigin}`, 응답 `{token,expiresAt,publicSettings}`. 순서: IP 발급 제한(10회/분) → 챗봇 조회 → 도메인(형식 오류도 403 `ORIGIN_NOT_ALLOWED`) → 운영 상태(409 `BOT_UNAVAILABLE`) → 10분 토큰(HS256, 관리 JWT와 다른 파생 키) |
| 06-14 `POST /widget/{publicId}/questions` | `QuestionFacade` | 순서: 위젯 토큰·도메인 → 입력 검사(질문 500자, 맥락 5쌍) → 챗봇 상태 → 빈도 → 잔액 → 동시 처리 제한(10건) → 예약(TX) → 질문 재구성·검색·답변(TX 밖) → 확정·결과 기록(TX). `{outcome,answer,chargedTokens,contactText,contactUrl}` (#49·#81·#68) |
| `GET /bots/{botId}/token-usage` | `TokenWalletController` → `TokenUsageQueryService` | 표에 없는 추가 경로(#71). 쿼리 `days`(1~30, 기본 30). `{from,to,total,days[{date,used}]}` |

### B.7 환불

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 07-02 `GET /refund-requests` | `RefundRequestService.list` | **차이:** 운영자만(고객 403). 30건 고정, 쿼리 `cursor`·`status`·`kind` |
| 07-03 `GET /refund-requests/{id}` | `RefundRequestService.get` | 고객(본인 챗봇)·운영자 공용, `allowedActions`가 보는 사람별로 다름 |
| 07-04 `…/cancel` | `RefundRequestService.cancel` | 고객, 본문 없음. 잠금 bot → refund_request, 다른 진행 요청이 없으면 환불 차단 해제 |
| 07-05 `…/approve` | `RefundReviewService.approve` | **202**, 승인 기록만 하고 `RefundExecutionRunner`(10초 주기)가 정산 항목을 확정해 PG를 호출 |
| 07-06 `…/reject` | `RefundReviewService.reject` | 요청 `{reason}`(1~1000자). 차단 해제 + 고객 알림. 사유는 DB에 저장하지 않음. 자동 등록 환불은 반려 불가 |
| 07-01 `POST /payments/{id}/refund-requests` | `RefundApplyController` → `RefundApplyService` | 201 `RefundView`. 유형은 서버가 결정: 최초 제작(`INITIAL`), 미사용 충전(`GENERAL_TOKEN`) |
| 07-07 `POST /refund-items/{id}/reconcile` | `RefundReconcileService`·`RefundReconcileFacade` | PG 취소 누적액 조회로 확정. 5분 주기 자동 대조도 같은 코드 사용 |
| 07-08 `POST /refund-items/{id}/retry` | `RefundRetryService` | 202. 확정 실패 항목만, 일반 토큰 환불 제외. 요청 안에서 바로 PG를 호출 |

최초 제작 환불 금액은 제작비와 해당 챗봇의 충전 결제 미환불액 전액(사용한 토큰 포함)이다(#332). 교체 환불(`REPLACEMENT`)은 실행하지 않고, 지연 결제(`LATE_PAYMENT`)는 실행 코드만 있고 등록하는 곳이 없다(#75).

### B.8 상담·STOMP

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 08-01 `GET /support-rooms` | `SupportRoomController` → `SupportRoomService` | 쿼리 `type`·`status`·`cursor`·`limit`. 기본 limit 운영자 5·고객 20, 최대 100 |
| 08-02 | 같음 | **차이:** `RoomView{id,type,status,lastActivityAt,lastAdminActionAt,assignedAdmin{id,name},canSend,lastMessage,lastSeq}` — `canTransfer`·`canForceTransfer`·`forceTransferAvailableAt`·`activeJobId`·`currentCard`·`unreadCount` 없음 |
| 08-03 | 같음 | 쿼리 `afterSeq`(필수, 0 이상)·`limit`(기본 50, 최대 100) |
| 08-04 | 같음 → `WorkEventQueryService.findByRoom` | 본문 "업무 카드 이력 조회 규칙"대로 구현, 30건. 공개 유형 10종과 `submissionId`·`quoteId`·`paymentId`(#281·#80) |
| STOMP | `support.websocket.*` | 12장 대로. `MESSAGE_CREATED`·`ASSIGNMENT_CHANGED`·`WORK_CHANGED` 발행, ACK·ERROR는 개인 큐. 연결 중 토큰 만료·폐기 시 강제 종료는 미구현(#143). 로그아웃 이벤트는 발행하지만 받는 코드가 없음 |
| 08-05~10 | — | 미구현 (인계 #74, 일반 문의·읽음 P1) |

### B.9 알림·통계

| API | 구현 위치 | 현재 동작·차이 |
|---|---|---|
| 09-01 | `NotificationController` | **차이:** 응답 `{items,nextCursor,unreadCount}` — 목록과 함께 미확인 수를 줌 |
| 09-02 | 같음 | `{count}` |
| 09-03 | 같음 | 요청 `{ids:[문자열 ID, 최대 100]}`, 204. 본인 알림만 `read_at` 최초 기록 |
| 09-06 `GET /admin/dashboard/pending` | `AdminDashboardController` → `AdminDashboardQueryService` | `{counts{newApplication,materialReview,generationFailed,inspection,refundPending,unassignedInquiry},workItems[{card,targetId,status,createdAt}]}`. 최근 20건. `card` 값: `NEW_APPLICATION`(상담 중), `MATERIAL_REVIEW`(자료 검토 중), `GENERATION_FAILED`(생성 실패·자동 테스트 미통과), `INSPECTION`(검수 중), `REFUND_PENDING`(환불 승인 대기). 미배정 문의는 1차에 제작 상담방만 |
| 09-04·05, 09-07~10 | — | 미구현 (P1) |

## 부록 C. 게시판 API 설계 (2026-12-15)

**관련 문서** · [PRD · 3.12 게시판](./prd.md#312-게시판-공지-p0-이벤트-p2) · [기능명세서 · 2.15 게시판](./functional-spec.md#215-게시판) · [업무 규칙 · 2.17 게시판](./business-rules.md#217-게시판) · [ERD · 4.35 게시판 설계](./erd.md#435-게시판-설계) · [상세설계서 · 부록 C. 게시판 설계](./detailed-design.md#부록-c-게시판-설계-2026-12-15)

> **구현 완료(2026-12-27 대조).** 공지 목록·작성·수정·삭제와 댓글 8개 API가 `board` 모듈에 구현돼 있다. 이벤트(P2)는 구현하지 않았다. 제목의 "설계"와 날짜는 링크를 지키려고 그대로 두었다. 경로는 다른 API처럼 `/api/v1` 아래이다.

공통: 모든 ID는 JSON 문자열, 응답은 `{data}` 형식이다. 공지 목록(API-10-01)은 번호 페이지(`page`·`totalPages`), 댓글 목록(API-10-06)은 `cursor`(마지막 ID 기준)와 `nextCursor`를 쓴다. 인증은 JWT이며 접근 대상 `M`은 로그인한 클라이언트·운영자, `O`는 활성 운영자이다. 권한은 로그인 정보로만 판단하고 요청 본문의 값은 쓰지 않는다. 비회원·위젯 경로로는 접근할 수 없다. 공통 인증·소유권·상태 오류는 2장 및 15장 적용.

### API-10-01 — GET `/board/posts`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | category(선택, 기본 `NOTICE`), page(선택, 1부터, 기본 1), keyword(선택, 제목 검색, 100자 이하) |
| 응답 및 조건 | items:[BoardPostSummary], page, size(10 고정), totalElements, totalPages(글이 없으면 0). 게시 상태 글만, 최신순. keyword가 있으면 제목에 포함된 글만(대소문자 무시, 앞뒤 공백 제거, `%`·`_`는 글자 그대로). page가 마지막 페이지를 넘으면 빈 items. 숫자가 아니거나 1 미만·100,000 초과인 page, 100자를 넘는 keyword는 400 |
| 성공 상태 | 200 |
| 기능 | [F-BRD-001](./functional-spec.md#f-brd-001-공지-목록상세-조회-p0) |
| 업무 규칙·완료 기준 | BR-BRD-02 · AC-71 |

### API-10-02 — GET `/board/posts/{postId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | 없음 |
| 응답 및 조건 | BoardPostDetail. 삭제되었거나 없는 글은 404 `RESOURCE_NOT_FOUND` |
| 성공 상태 | 200 |
| 기능 | [F-BRD-001](./functional-spec.md#f-brd-001-공지-목록상세-조회-p0) |
| 업무 규칙·완료 기준 | BR-BRD-02 · AC-71 |

### API-10-03 — POST `/admin/board/posts`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | category(P0는 `NOTICE`만), title(100자 이하), content(5,000자 이하, 일반 텍스트), commentsEnabled(선택, 기본 true) |
| 응답 및 조건 | BoardPostDetail. 입력 오류 400 `VALIDATION_FAILED`(분류가 `NOTICE`가 아닌 경우 포함) |
| 성공 상태 | 201 |
| 기능 | [F-BRD-002](./functional-spec.md#f-brd-002-공지-작성수정삭제-p0), [F-BRD-004](./functional-spec.md#f-brd-004-글별-댓글-허용-설정-p0) |
| 업무 규칙·완료 기준 | BR-BRD-01 · BR-BRD-04 · AC-71 · AC-72 · AC-73 · AC-75 |

### API-10-04 — PUT `/admin/board/posts/{postId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | title, content, commentsEnabled (분류는 바꾸지 않는다) |
| 응답 및 조건 | BoardPostDetail. 삭제되었거나 없는 글은 404 |
| 성공 상태 | 200 |
| 기능 | [F-BRD-002](./functional-spec.md#f-brd-002-공지-작성수정삭제-p0), [F-BRD-004](./functional-spec.md#f-brd-004-글별-댓글-허용-설정-p0) |
| 업무 규칙·완료 기준 | BR-BRD-01 · BR-BRD-04 · AC-72 · AC-73 · AC-75 |

### API-10-05 — DELETE `/admin/board/posts/{postId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | O P0 |
| 요청 | 없음 |
| 응답 및 조건 | 204. 상태만 `DELETED`로 바꾸는 소프트 삭제. 이미 삭제되었거나 없는 글은 404 |
| 성공 상태 | 204 |
| 기능 | [F-BRD-002](./functional-spec.md#f-brd-002-공지-작성수정삭제-p0) |
| 업무 규칙·완료 기준 | BR-BRD-01 · AC-71 · AC-72 |

### API-10-06 — GET `/board/posts/{postId}/comments`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | cursor |
| 응답 및 조건 | items:[BoardCommentView], nextCursor. 보이는 댓글만, 오래된 순. 댓글 비허용 글도 읽을 수 있다. 삭제되었거나 없는 글은 404. 작성자 이름은 고객은 가려서(홍길동 → 홍*동), 운영자는 null로 내려준다 |
| 성공 상태 | 200 |
| 기능 | [F-BRD-003](./functional-spec.md#f-brd-003-댓글-작성삭제-p0) |
| 업무 규칙·완료 기준 | BR-BRD-03 · AC-73 · AC-74 |

### API-10-07 — POST `/board/posts/{postId}/comments`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 |
| 요청 | content(500자 이하, 일반 텍스트) |
| 응답 및 조건 | BoardCommentView. 댓글 비허용 글은 409 `COMMENTS_DISABLED`, 연속 작성 초과는 429 `RATE_LIMITED`(회원당 분당 5건, 서버 메모리 기준), 입력 오류 400 |
| 성공 상태 | 201 |
| 기능 | [F-BRD-003](./functional-spec.md#f-brd-003-댓글-작성삭제-p0) |
| 업무 규칙·완료 기준 | BR-BRD-03 · AC-73 · AC-74 · AC-75 |

### API-10-08 — DELETE `/board/comments/{commentId}`

| 항목 | 계약 |
|---|---|
| 접근 대상·우선순위 | M P0 (본인 댓글, 운영자는 모든 댓글) |
| 요청 | 없음 |
| 응답 및 조건 | 204. 상태만 `DELETED`로 바꾸는 소프트 삭제. 타인 댓글을 삭제하려는 클라이언트는 403 `FORBIDDEN`, 이미 삭제되었거나 없는 댓글은 404 |
| 성공 상태 | 204 |
| 기능 | [F-BRD-003](./functional-spec.md#f-brd-003-댓글-작성삭제-p0) |
| 업무 규칙·완료 기준 | BR-BRD-03 · AC-74 |

### C.1 DTO

| DTO | 필드 |
|---|---|
| `BoardPostSummary` | id, category, title, commentCount(보이는 댓글 수), createdAt |
| `BoardPostDetail` | BoardPostSummary 필드 + content, commentsEnabled, updatedAt |
| `BoardCommentView` | id, postId, authorName(고객은 가린 이름 예 `홍*동`, 운영자·이름이 없는 회원은 null → 화면이 "운영자"·"고객"으로 표시), authorRole(`CLIENT`·`ADMIN`), mine(요청자 본인 댓글 여부), content, createdAt |

### C.2 오류

| HTTP | code | 상황 |
|---|---|---|
| 400 | VALIDATION_FAILED | 빈 값·길이 초과·허용되지 않은 분류 |
| 401 / 403 | UNAUTHENTICATED / FORBIDDEN | 비로그인 / 클라이언트의 작성·수정·삭제 시도, 타인 댓글 삭제 |
| 404 | RESOURCE_NOT_FOUND | 삭제되었거나 없는 글·댓글 |
| 409 | COMMENTS_DISABLED | 댓글 비허용 글에 댓글 작성 |
| 429 | RATE_LIMITED | 댓글 연속 작성 제한 |

### C.3 P2 이벤트 확장

이벤트 게시글은 같은 경로를 쓰고 `category=EVENT`로 구분한다. 이벤트 기간·토큰 보상·당첨 기록 관련 필드와 API는 P2 구현 때 추가한다. 응답 DTO에는 필드가 추가될 수 있으므로 클라이언트는 알 수 없는 필드를 무시한다.
