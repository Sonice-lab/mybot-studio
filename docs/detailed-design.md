# 상세설계서 — 고객사별 맞춤 RAG 챗봇 판매·운영 플랫폼

- v2 / 2026-12-14 / dev 구현 대조 개정 (v0.8 2026-12-02 개정 초안 기반)
- 기준: 고정 PRD, 개정 ERD v2, API v2 및 이전 개정 문서. 충돌 시 고정 PRD 우선.
- 클래스·메서드·의사코드는 구현 제안이며, 이미 구현된 부분은 각 장의 **구현(12-14)** 메모와 [부록 B](#부록-b-구현-클래스-현황-2026-12-14-dev-기준)에 실제 클래스 이름으로 적는다. 제안 이름과 실제 이름이 다르면 실제 이름이 기준이다. 미결정 정책은 확정하지 않는다.

## 1. 구현 원칙 및 공통 계약

단일 Spring Boot 애플리케이션, React/Vite/TS, MySQL 8.4, S3, PortOne, AI REST 연동. Java 21, Spring Boot 4.1.3(버전은 [기술 스택](./tech-stack.md) 기준으로 고정). Redis/MQ/별도 벡터 DB/Spring AI 추가 없음.

구현된 패키지 구조 (`com.ragdesk.platform`, 2026-12-14 dev). 제안의 `common`은 `global`로, `payment/pg`는 `global/external/payment`로, `knowledge/{extract,search,ai}`는 `knowledge/{pdf,chunk,embedding}` + `knowledge/service` + `global/external/ai`로 정리됐다.

```text
backend/src/main/java/com/ragdesk/platform/
  RagdeskApplication.java            # JVM 기본 시간대 Asia/Seoul 지정
  account/{auth,controller,dto,entity,repository,service} + AccountErrorCode
  application/{controller,dto,entity,error,repository,service}
  chatbot/{controller,dto,entity,repository,service,widget} + ChatbotErrorCode
  knowledge/{chunk,config,controller,dto,embedding,entity,pdf,repository,service}
  notification/{controller,dto,entity,repository,service}
  payment/{entity,service}
  payment/refund/{controller,dto,entity,repository,service} + RefundErrorCode
  statistics/{controller,dto,entity,service}
  support/{config,controller,dto,entity,error,repository,service,websocket}
  token/{config,controller,dto,entity,repository,service}
  global/
    auth/      # LoginUser, Role, DevLoginFilter(local·test 전용)
    config/    # SecurityConfig(보안 체인 2개), LoginSecurityModule, ClockConfig(UTC Clock)
    error/     # ErrorCode, CommonErrorCode, BusinessException, ErrorResponse, GlobalExceptionHandler, RequestIdFilter
    external/
      ai/      # LlmClient, EmbeddingClient, ClaudeLlmClient·VoyageEmbeddingClient(prod), Fake*(local·test)
      payment/ # PaymentGateway, PgPayment, PgRefund, PgStatus, FakePaymentGateway(local·test)
      storage/ # FileStorage, FileStorageKeys, LocalFileStorage(local·test), S3FileStorage(prod)
    health/    # HealthController (/api/health)
    response/  # ApiResponse, CursorPage
backend/src/main/resources/
  application.yml, application-local.yml, application-prod.yml
  db/migration/V1__init.sql, V2__p0_schema.sql
  db/seed/local/R__local_seed_members.sql
  widget/loader.js                   # API-06-11 (static/에 두지 않고 컨트롤러가 캐시 헤더와 함께 응답)
```

Controller는 DTO 검증/Principal/응답 변환만 담당. Service는 업무 규칙과 트랜잭션, Repository는 조회·잠금·조건부 갱신. 타 모듈 repository 직접 참조 금지. 오케스트레이터는 타 모듈의 서비스 계약을 호출하며 내부 트랜잭션 서비스는 같은 트랜잭션에 참여(REQUIRED). 외부 호출 오케스트레이터는 비트랜잭션. 자기 호출에 의한 프록시 우회 금지. 조회 DTO에 entity 직접 노출 금지. 개정 API v0.9의 문자열 ID, UTC ISO 시간, KRW 정수, 오류 code 유지. Clock 주입, KST 집계. 공통 예외는 rollback 대상이며 외부 호출 결과 불명은 별도 상태 저장 후 반환한다.

## 2. 모듈 구조 및 서비스 의존성

**관련 문서** · [PRD · 8. 주요 데이터 개념](./prd.md#8-주요-데이터-개념) · [시스템 아키텍처 · 4. 업무 모듈 설계](./architecture.md#4-업무-모듈-설계) · [개발 컨벤션 · 2. 저장소 및 폴더 구조](./conventions.md#2-저장소-및-폴더-구조)

### 모듈 계약 및 구현 순서

| 제공 모듈 | 공개 서비스 계약(제안) | 호출 모듈 |
|---|---|---|
| account | requireActiveMember, requireWorkspace, requireActiveAdmin | 전 업무 |
| support | claimForAction, appendWorkEventSignal, transfer | application |
| application | validatePayableQuote, markPaid, registerReplacement | payment, chatbot |
| payment | createOrder, reconcile, prepareRefund | application, chatbot |
| knowledge | enqueueGeneration, loadReadyVersion, search, evaluate | application, chatbot |
| chatbot | lockBot, snapshotForQuestion, activateVersion | token/payment 조정 서비스 |
| token | grant, reserve, settle, lockLot, recover | chatbot, payment |
| notification | recordOnce | 업무 트랜잭션 |
| statistics | recordOutcomeOnce | 질문/토큰 트랜잭션 |
| board (설계) | 호출 모듈 없음(컨트롤러만). P2 이벤트 보상은 `token.grant` 호출 | — |

**구현(12-14) — 실제 계약 인터페이스·공개 서비스.** 부르는 쪽은 이 계약만 쓰고 다른 모듈 repository·엔티티를 직접 쓰지 않는다(엔티티 간 참조는 ID). 가짜 구현은 `src/test`에만 둔다.

| 제공 모듈 | 계약 (실제 이름) | 현재 호출처 |
|---|---|---|
| account | `AccountService.requireActiveMember·requireWorkspace·requireActiveAdmin·lockWorkspace·findActiveAdminIds·findAdminNames·requireWorkspaceOwnerId·findWorkspaceOwnerNames` | 전 업무, 알림(운영자 전원), 제작 목록(이름 표시) |
| support | `SupportRoomService.createProductionRoom(workspaceId, botId)·requireRoomAccess·requireWorkspaceId·findAssignedAdminId`, `RoomAssignmentService.claimForAction(actor, roomId)`, `WorkEventSignalService.appendWorkEventSignal(roomId, jobId)` | application(신청·자료·질문 수정), knowledge(재시도·재테스트) |
| application (예정 #37) | `validatePayableQuote(quoteId)` → 검증된 견적 ID·작업 ID·금액·통화 (주문 생성 TX 안, 6장) | payment(#38 주문 생성) |
| application | `ProductionJobGenerationService.markGenerating·markTesting·markGenerationFailed·markInspection·markTestFailed·markRetesting` (MANDATORY, 상태 규칙 `JobTransitionPolicy`), `SubmissionSourceService.findObjectKey`, `SubmissionQuestionEditService.findForQuestionEdit·lockJob·increaseQuestionRevision`, `ProductionJobTestQueryService.lockAndReadForTestStart`, `WorkEventQueryService.findByRoom` | knowledge, support |
| payment | `ProductionPaymentQueryService.hasUnresolvedOrder·findPendingOrder·findPaymentSummary` (읽기 전용 SQL) | application(취소·상세) |
| knowledge | `GenerationService.enqueueGeneration(jobId, botId, submissionId)·getRuns·retryGeneration`, `TestQuestionService.saveCustomerQuestions·findSubmissionQuestions·findForTest·updateQuestions·editByAdmin`, `RagAnswerService.answer(versionId, settingId, question)`, `HybridRetriever.search` | application(제출 시 질문 저장); `enqueueGeneration`은 재시도에서만, `answer`는 호출처 없음(#38·#46·#49 예정) |
| chatbot | `ChatbotService.createCandidateBot·activateVersion·setRefundBlock·revoke·lockBot·requireOwnedBot·findWidgetBot`, `WidgetTokenVerifier.verify`, `WidgetRateLimiter.checkQuestion` | application(신청), payment/refund(차단 해제), token(소유권); `activateVersion`·`revoke`·위젯 질문 계약은 호출처 없음 |
| token | `TokenGrantService.grantBasic·grantPurchased`, `TokenReservationService.reserve·settle` (모두 MANDATORY) | 만료 회수 스케줄러만. 승인(#46)·결제(#38)·질문(#49)에서 호출 예정 |
| notification | `NotificationService.recordOnce(memberId, eventKey, type, target, summary)·recordOnceForActiveAdmins(eventKey, type, target, summary)` (MANDATORY) | application, knowledge, payment/refund |
| statistics | (계약 없음) `AdminDashboardQueryService`는 다른 모듈 표를 읽기 전용 SQL로 집계 — 통계 예외 | — |

상호 호출이 필요한 업무는 상위 오케스트레이터가 양쪽을 호출한다. 예: PaymentConfirmationTx가 주문 확정·application.markPaid·token.grant·knowledge.enqueueGeneration 중 필요한 계약을 조합; application이 다시 결제 확정 서비스를 호출하지 않는다. 구현 순서: 공통/인증/DB → 제작·상담·결제 계약 → RAG/토큰 병렬 → 환불·통합 → P1/P2. 순환 빈 의존성 금지.

## 3. 인증·인가 및 회원 관리

**관련 문서** · [기능명세서 · 2.1 계정](./functional-spec.md#21-계정) · [API 명세서 · 4. 계정 및 인증 API](api.md#4-계정-및-인증-api) · [보안 정책 · 3. 계정 및 인증 (계정 식별 및 인증)](./security-policy.md#3-계정-및-인증-계정-식별-및-인증)

| 클래스 | 메서드/책임 |
|---|---|
| SecurityConfig | OAuth2 login, JWT Stateless, 경로별 필터 체인 |
| GoogleIdentityService | resolve(issuer,sub): 정확 일치, 신규 CLIENT만 생성 |
| ProfileService | completeProfile(memberId,dto): 필수정보+workspace 원자 생성 |
| AccessPolicy | requireOwner, requireAdmin, requireAssignedAdmin |
| AccessRevocationService | 로그아웃/비활성/탈퇴 접근 차단 계약 (세부 방식 미결정) |

**구현(12-14, #10·#26):**

| 클래스 (패키지) | 실제 책임 |
|---|---|
| `global.config.SecurityConfig` | 체인 2개: `@Order(1)` 위젯 체인(`/widget/**`·`/api/v1/widget/**`·`/widget-assets/**`, permitAll·STATELESS·CSRF 끔·frameOptions 끔) + 관리 체인(STATELESS, `csrf.spa()`, 공개 경로 외 인증). 401·403을 `GlobalExceptionHandler`로 넘김 |
| `global.config.LoginSecurityModule` ← `account.auth.AuthSecurityCustomizer` | 실제 로그인을 관리 체인에 끼움(`@WebMvcTest`에서는 빠짐). `oauth2Login` + `oauth2ResourceServer.jwt` |
| `account.auth.CookieOAuth2AuthorizationRequestRepository` | OAuth state·nonce를 서명 쿠키에 보관(역직렬화 허용 목록·압축 상한) |
| `account.auth.LoginSuccessHandler`·`LoginFailureHandler`·`LoginRedirects` | 성공: 회원 확인 → 인증 행 교체 → `rd_refresh` 쿠키 → `/login`. 실패: `/login?error` |
| `account.auth.GoogleIdentityService` | issuer+sub로 회원 조회, 없으면 CLIENT+PROFILE_REQUIRED 생성(트랜잭션 없이 UK 충돌 시 재조회) |
| `account.auth.LoginSessionService` | 회원 행 잠금 후 `member_auth_sessions` 행 생성·교체(새 `sid`, 해시, 7일 만료) |
| `account.auth.AccessTokenIssuer`·`AuthConfig`·`TokenLifetime` | HS256 Access Token(`iss`·`sub`·`sid`·`role`·`iat`·`exp`), 30분이되 절대 만료를 넘지 않음. JwtDecoder 검증기(만료 오차 0) |
| `account.auth.AccessTokenAuthenticator` | 요청마다 `sid`·인증 행 만료·계정 상태 확인, 역할은 DB 값 → `LoginUser` principal |
| `account.auth.TokenRefreshService`·`RefreshCookies`·`RefreshTokenCodec` | `/auth/refresh` 단순 갱신(회전 없음), 쿠키 `rd_refresh`(SameSite=Strict, Path `/api/v1/auth`) |
| `account.auth.SignedCookieCodec` | HMAC-SHA256 서명+만료 쿠키 형식, JWT_SECRET에서 용도별 키 파생 |
| `account.auth.AuthProperties` | `app.auth.*`, JWT_SECRET 32바이트 미만이면 기동 실패 |
| `account.service.AccountServiceImpl`·`ProfileService` | 2장 계약, 필수정보 입력(PUT)·수정(PATCH) |
| `global.auth.DevLoginFilter` | local·test 프로파일에서만 `X-Dev-User-Id`·`X-Dev-Role` 헤더 로그인 |

제안의 `AccessPolicy`·`AccessRevocationService`는 만들지 않았다. 권한 검사는 `AccountService` 계약과 각 모듈 서비스(소유권 404·역할 403·담당 409)에서 하고, 접근 폐기(로그아웃 DB 폐기·STOMP 종료)는 P1 #66.

OAuth callback은 Spring Security 검증 결과만 신뢰. issuer/sub UNIQUE 충돌 시 실패 트랜잭션 종료 후 기존 계정 재조회; 이메일로 권한 연결 금지. 사전 등록 ADMIN 비활성 시 로그인 거절. PROFILE_REQUIRED는 me/profile/logout 및 확정 후 필요한 인증 보조 경로만 허용. JWT 보관·만료·갱신·폐기·CSRF·STOMP 인증은 보안정책 회의 대기. API 소유권 불일치 404, 역할 403, 담당 충돌 409. 위젯은 별도 인증 체인으로 관리 API 권한 획득 불가. 탈퇴 P1: 확인창에서 철회 불가 안내 후 최종 확인으로 접수. 신청 후 철회 불가. 신규 제작·교체·충전 차단, 기존 서비스 및 질문은 다른 제한 조건에 따라 유지. 기존 업무·환불·로그인·마이페이지·문의·내역 허용. 진행 업무 및 환불 가능 충전 건 처리와 잔여 토큰 포기 동의 재검증 후 전체 챗봇·설치 코드·계정·기존 JWT 및 STOMP 접근 차단. 삭제 자동화·재가입 P3.

## 4. 제작·자료 제출·견적

**관련 문서** · [기능명세서 · 2.2 신청·자료](./functional-spec.md#22-신청자료) · [업무 규칙 · 2.3 상담 및 자료 제출](./business-rules.md#23-상담-및-자료-제출) · [API 명세서 · 5. 제작·자료·견적 API](api.md#5-제작자료견적-api)

| 클래스 | 주요 메서드 | 테이블 |
|---|---|---|
| ProductionJobService | apply, requestSubmission, requestRevision, cancel | production_jobs, bots, work_events |
| SubmissionFacade | submit(jobId,file,metadata) | S3 + submissions |
| SubmissionTx | attachValidatedFile(expectedJobState,metadata,objectKey) | submissions,test_questions |
| QuoteService | offer, agree, expire | quotes |
| JobTransitionPolicy | requireAllowed(action,currentState) | 상태 검증만 |

**구현(12-14, #33·#34·#14):** `ProductionJobService.apply`(workspace 잠금 → `createCandidateBot` → `createProductionRoom` → 작업 CONSULTING·`JOB_APPLIED` 이력 → 운영자 알림), `SubmissionFacade`(트랜잭션 NEVER 오케스트레이터: `requestSubmission`·`requestRevision`·`cancelJob`·`submit` — PDF 검증·저장소 업로드는 트랜잭션 밖, DB 저장은 `SubmissionTx.save`, 롤백 시 이번 파일만 삭제), `SubmissionPdfValidator`(20MB·100쪽·`%PDF`·텍스트 존재, 전용 실행기), `SubmissionQueryService`(이력·5분 열람 링크), `ProductionJobQueryService`(목록·상세·`allowedActions`), `WorkEventQueryService`. `JobTransitionPolicy`는 패키지 전용 클래스로 동작별 `can…/require…` 메서드를 둔다(생성 전이: GENERATING ← PAID·GENERATION_FAILED·TEST_FAILED, TESTING·GENERATION_FAILED ← GENERATING, INSPECTION·TEST_FAILED ← TESTING, 재테스트 ← TEST_FAILED·INSPECTION). `QuoteService`는 미구현(#37). 저장소 키는 `submissions/<UUID>.pdf`.

POST /production-jobs: workspace 잠금→후보 bot/room/job 생성(동일 트랜잭션), CONSULTING, open_slot=1. 최초 승인 전 bot 미노출. 교체는 기존 room/bot 재사용, UK(bot_id,open_slot)로 한 건. 자료 제출 요청은 담당자 선점과 함께 상태 변경. 제출은 권한/상태 선검사→PDF 시그니처/20MB/100쪽/텍스트 확인 및 metadata 검증(문의처 둘 중 하나, 질문 5개 이상)→private S3 업로드→짧은 TX에서 현재 상태/버전 재검증→제출 버전 추가→REVIEWING 또는 기존 결제 후 보완 흐름. 실패 시 고아 객체 정리, 이전 제출 보존. Presigned GET 5분, URL 로그 금지. 견적은 최신 제출에 연결, 7일, 이전 견적 무효화 및 재동의. 미확정 주문 있으면 견적 변경/취소 거절. 결제 후 보완은 계약 내 무료, 기존 결제 유지, 초과 별도 협의. 작업 이력/필수 알림은 상태 변경 TX에 저장.

### 후속 확정 계약 통합

- 최초 신청은 workspace 락 아래 INITIAL 비종료 작업 조회 후 bot/room/job 원자 생성. 진행 중이면 409 INITIAL_JOB_EXISTS 및 본인 기존 jobId 안내. COMPLETED/CANCELED/REFUNDED만 종료로 간주. 교체는 별도 bot 단위 제한.

문의처 URL은 HTTP/HTTPS 절대 URL만 허용하고 서버에서 접속하지 않는다.

## 5. 상담 및 담당자 관리

**관련 문서** · [기능명세서 · 2.10 상담](./functional-spec.md#210-상담) · [API 명세서 · 12. WebSocket/STOMP 계약](api.md#12-websocketstomp-계약) · [화면 설계서 · 8. 공통 상담 화면 및 업무 카드](./screens.md#8-공통-상담-화면-및-업무-카드)

```mermaid
classDiagram
class ChatMessageController
class ChatMessageService {
  +send(actor, roomId, command)
}
class RoomAssignmentService {
  +claimForAction(actor, roomId)
  +transfer(actor, roomId, target, reason)
  +forceTransfer(actor, roomId, target, reason)
}
class RoomRepository {
  +findForUpdate(roomId)
}
class ChatEventPublisher {
  +publishAfterCommit(event)
}
ChatMessageController --> ChatMessageService
ChatMessageService --> RoomAssignmentService
RoomAssignmentService --> RoomRepository
ChatMessageService --> ChatEventPublisher
```

| 서비스 | 책임 |
|---|---|
| StompAccessInterceptor | CONNECT `Authorization: Bearer` 검증(구현: `AccessTokenAuthenticator` 재사용 + `requireActiveMember`), Origin 검증(Spring 기본 동일 origin), SUBSCRIBE 소유권(`/topic/rooms/{roomId}`·`/user/queue/chat-acks`·`/user/queue/chat-errors`만), SEND 허용 경로(`/app/rooms/{roomId}/messages`만) 및 활성 회원 재검증 |
| ChatMessageService | room 잠금, 중복 clientMessageId 조회, 담당 지정, seq 할당, 저장 |
| RoomAssignmentService | 최초 성공 조작과 같은 TX에서 담당 지정, 정상/강제 인계 감사 |
| RoomReadService (P1) | 개인 last_read_seq 단조 증가, 담당자만 공개 커서 갱신 |
| WorkCardQueryService | 역할/상태별 allowedActions 계산, 과거 이력 읽기 전용 |

#### 업무 카드 이력 조회 및 변경 알림

- `support`는 상담방 접근 권한을 검증한 뒤 `application`의 업무 이력 조회 계약을 호출합니다.
- `application`은 기존 `work_events`에서 해당 상담방의 이력을 조회하고, 요청자 역할에 맞는 이벤트와 필드를 반환합니다.
- 조회에는 기존 테이블을 사용하며 신규 엔티티 및 스키마 변경은 없습니다.
- 운영자 조작 경로는 업무 쓰기 트랜잭션 안에서 `claimForAction(actor, roomId)`를 호출합니다.
- 업무 상태 변경과 이력 저장 직후 같은 트랜잭션에서 `appendWorkEventSignal(roomId, jobId)`를 호출합니다. 진행 중인 트랜잭션 없이 호출하면 실패합니다.
- 커밋 성공 후 `WORK_CHANGED`를 발행합니다. 업무 롤백 시 발행하지 않습니다. 기존 STOMP 계약에 따라 payload에는 `jobId`를 담습니다.
- 구독자는 `WORK_CHANGED` 수신 후 상담방 및 업무 데이터를 REST로 재조회합니다.
- 구현(12-14) 클래스: `ChatMessageStompController`(SEND 처리·ACK/ERROR 개인 큐), `ChatMessageService`(room 잠금·중복 clientMessageId·seq·저장), `DefaultRoomAssignmentService.claimForAction`, `ChatSendRateLimiter`(회원당 60초 20회), `SupportWebSocketConfig`(`/ws`, `/app`·`/topic`·`/queue`·`/user`, simple broker). 인계(`transfer`·`forceTransfer`)·읽음(`RoomReadService`)·`WorkCardQueryService`는 미구현(#74·P1). 
- 구현 위치(dev 기준): 조회는 `SupportRoomController` → `SupportRoomService.getRoomWorkEvents`(접근 확인) → `application.service.WorkEventQueryService.findByRoom(roomId, role, cursor)`. 변경 알림은 `support.service.WorkEventSignalService.appendWorkEventSignal` → 커밋 후 `support.websocket.WorkEventSignalPublisher`가 `/topic/rooms/{roomId}`로 발행.

```mermaid
sequenceDiagram
participant A as Admin A
participant S as ChatMessageService
participant D as DB
participant B as STOMP
A->>S: send(roomId, clientMessageId, text)
S->>D: room FOR UPDATE
S->>D: verify owner / assign / append message
D-->>S: commit
S-->>B: MESSAGE_CREATED / ASSIGNMENT_CHANGED / ACK
```

동일 room/sender/clientMessageId는 저장된 ACK 재사용(본문 상이하면 IDEMPOTENCY_CONFLICT 제안), 새 메시지는 현재 담당 검증. 미배정 최초 유효 메시지 또는 업무 조작 실패 시 담당 지정도 rollback. 비담당은 구독/조회만. 인계는 현재 담당 또는 승인된 예외 강제 인계, 활성 대상·사유·실행자·forced 기록. 담당자의 해당 상담방 마지막 성공 메시지 전송 또는 업무 카드 조작 이후 24시간 이상 경과하거나 담당 계정이 비활성인 경우에만 활성 운영자가 사유를 입력하여 강제 인계할 수 있다. 최초 배정·인계 시 기준 시각을 초기화하고 조회·읽음·로그인·실패·중복 재전송은 갱신하지 않는다. 상담방 잠금 후 서버 Clock으로 재검증하며 자동 인계는 없다. 일반 문의 종료는 담당자만(P1), 제작 종료 후 텍스트 허용/카드 조작 금지. P1 읽음 공개 커서 max(기존 공개, 현재 담당자의 읽음), 인계 시 감소 금지. 비담당 개인 읽음은 공개하지 않는다. STOMP 경로/이벤트는 개정 API 12장 그대로. 공유 토픽에는 공개 읽음 커서만 발행하고 개인 읽음 위치는 본인 REST 응답으로 확인한다. 재연결 구독→버퍼→REST afterSeq 페이지 복구→중복 제거→버퍼 반영. 이벤트 유실 시 room/job 재조회. 업무 카드 고정 위치는 화면설계 준수.

### 후속 확정 계약 통합

- 강제 인계 / 강제 인계: 담당자의 해당 상담방 마지막 성공 메시지 전송 또는 업무 카드 조작 이후 24시간 이상 경과하거나 담당 계정이 비활성인 경우에만 활성 운영자가 사유를 입력하여 강제 인계할 수 있다. 최초 배정·인계 시 기준 시각을 초기화하고 조회·읽음·로그인·실패·중복 재전송은 갱신하지 않는다. 상담방 잠금 후 서버 Clock으로 재검증하며 자동 인계는 없다.

P1 일반 문의 생성은 workspace 잠금 아래 기존 열린 방 조회 후 기존 방 반환 또는 생성. 종료는 담당자만; 제작방과 독립.

## 6. 결제 및 PG 연동

**관련 문서** · [기능명세서 · 2.4 결제](./functional-spec.md#24-결제) · [API 명세서 · 6. 결제 및 PG API](api.md#6-결제-및-pg-api) · [ERD · 7.2 견적 및 결제](./erd.md#72-견적-및-결제)

```mermaid
classDiagram
class PaymentOrderService {
  +createQuoteOrder(quoteId)
  +createTokenOrder(botId, productCode)
}
class PaymentReconcileFacade {
  +reconcile(orderId)
}
class PaymentConfirmationTx {
  +applyVerifiedPayment(orderId, snapshot)
}
class PgGateway {
  <<interface>>
  +getPayment(pgPaymentId)
  +cancelPayment(command)
}
class PortOneGateway
class WebhookService
PgGateway <|.. PortOneGateway
WebhookService --> PaymentReconcileFacade
PaymentReconcileFacade --> PgGateway
PaymentReconcileFacade --> PaymentConfirmationTx
```

주문 생성 TX: bot/job/quote 순서 잠금, 최신 동의 견적 7일 검증, 진행 주문 제한, 서버 금액/통화/상품 수량 고정, pg_payment_id 생성, 30분 expires_at. 충전은 최초 승인 및 refund_block=false 확인(수동 비활성/부족 허용). PG 조회는 TX 밖. 브라우저 confirm은 서버 승인 선점 TX 후 락 밖에서 PG 승인 API 호출; 서명 검증 웹훅 및 운영자 reconcile은 승인 API를 호출하지 않고 동일 결과 대조 facade 사용. PG 최신 상태/금액/KRW/ID 일치 후 확정 TX에서 주문/결제 UK 및 상태 재검증, 결제 생성 + 제작 PAID 및 생성 작업 등록 또는 충전 lot/원장 기록. 이미 확정이면 기존 결과 반환. 웹훅 provider_event_key 중복 방지, 민감 원문 미저장. 시간 만료만으로 UNKNOWN을 실패 확정 금지. 늦은 성공 처리 아래 계약 참조. 주문/PG 이벤트 복구는 14장.

```mermaid
sequenceDiagram
participant W as Browser or Webhook
participant F as PaymentReconcileFacade
participant P as PortOne
participant T as PaymentConfirmationTx
W->>F: confirm or verified event
opt browser approval request
 F->>T: validate and commit approval time
 T-->>F: committed claim
 F->>P: manual approval outside TX
end
F->>P: latest payment lookup
P-->>F: verified snapshot
F->>T: apply snapshot
T->>T: lock and validate / normal grant or late refund request
T-->>F: committed result
F-->>W: response
```

**#37·#38 신규 제작 주문 검증 (2026-12-14 합의 반영):** #38은 작업 소유권을 확인하고 `bot → production_job → quote` 순서로 잠근 뒤, 같은 주문 생성 트랜잭션에서 #37의 `validatePayableQuote(quoteId)`를 호출한다. #37은 잠금 획득 후 현재 견적 여부·동의 상태(`AGREED`)·서버 `Clock` 기준 유효기간을 확인하고, 검증된 견적 ID·작업 ID·금액·통화를 제공한다(실패 시 `QUOTE_INVALIDATED`·`QUOTE_EXPIRED`·`INVALID_STATE`, API-04-01 표). #38은 미확정 주문을 확인(`PAYMENT_PENDING`)한 뒤 검증 결과로 신규 주문을 저장한다. 이미 생성된 주문의 승인·대조에는 주문의 별도 유효시간과 기존 PG 처리 계약을 적용한다. ERD와 16장 잠금 순서는 기존 정의를 적용한다.

### 후속 확정 계약 통합

- 포트원 V2 수동 승인(선택 PG 채널 기술 검증 조건)을 사용한다. 서버가 유효 주문을 잠금 내 검증하고 expires_at 이하 시각에 승인 처리를 확정·기록한 뒤 락 밖에서 승인 API를 호출한다. 해당 승인에 대한 PG 성공 및 거래 정보 일치 확인 시 정상 반영한다(웹훅 지연 무관). 유효한 승인 확정 기록 없이 승인된 늦은 결제는 결제 기록만 남기고 제작·충전 미반영, LATE_PAID 및 LATE_PAYMENT 환불 요청을 중복 없이 등록하고 운영자에게 알린다. 활성 운영자 승인 후 전액 환불하며 반려·고객 취소 불가. 환불 완료 확인 전 동일 제작·교체 작업 및 동일 챗봇 충전의 해당 범위 신규 결제 차단. 다른 챗봇은 허용한다. UNKNOWN은 대조만, 확정 실패만 재시도. 미확정 주문은 시간만으로 종료하지 않는다. 환불 완료 후 유효 견적이면 재결제, 아니면 새 견적; 충전은 새 주문. PG 지원 미확인 또는 미지원 시 구현 보류 및 대체 정책 별도 승인.

## 7. RAG 생성 및 자동 테스트

**관련 문서** · [기능명세서 · 2.5 RAG 생성·검수](./functional-spec.md#25-rag-생성검수) · [API 명세서 · 7. RAG 생성·검수 API](api.md#7-rag-생성검수-api) · [시스템 아키텍처 · 7. RAG 시스템 구조](./architecture.md#7-rag-시스템-구조)

```mermaid
classDiagram
class GenerationWorker
class PdfTextExtractor {
  +extract(file) PageTextList
}
class Chunker {
  +split(pages, config) ChunkList
}
class EmbeddingGateway {
  <<interface>>
  +embedDocuments(texts) VectorList
  +embedQuery(text) Vector
}
class GenerationTx {
  +claim(runId)
  +saveBatch(runId, chunks)
  +finish(runId)
  +fail(runId, code)
}
class AutoTestService
GenerationWorker --> PdfTextExtractor
GenerationWorker --> Chunker
GenerationWorker --> EmbeddingGateway
GenerationWorker --> GenerationTx
GenerationWorker --> AutoTestService
```

**구현(12-14, #42·#43·#44·#35·#45) — 실제 클래스 관계:**

```mermaid
classDiagram
class GenerationDispatcher {
  +onQueued(GenerationQueued) AFTER_COMMIT
  +submit(runId)
  +resubmitQueued() 1분
}
class GenerationWorker {
  +run(runId)
}
class PdfTextExtractor {
  <<interface>>
  +extract(objectKey) List~PageText~
}
class PdfBoxTextExtractor
class Chunker {
  +split(pages, ChunkProperties) List~ChunkDraft~
}
class ChunkEmbeddingService {
  +embedAndSave(versionId, drafts) List~Chunk~
}
class EmbeddingClient {
  <<interface>>
  +embedDocuments(texts)
  +embedQuery(text)
  +modelId()
  +dimension()
}
class GenerationTx {
  +claim(runId) boolean
  +finish(runId, failedPages)
  +fail(runId, errorCode)
  +reject(runId, errorCode)
  +candidateVersion(runId)
}
class AutoTestService {
  +runAfterGeneration(runId)
  +retest(loginUser, jobId)
}
class AutoTestTx
class AutoTestJudge
class HybridRetriever
PdfTextExtractor <|.. PdfBoxTextExtractor
EmbeddingClient <|.. VoyageEmbeddingClient
EmbeddingClient <|.. FakeEmbeddingClient
GenerationDispatcher --> GenerationWorker
GenerationWorker --> GenerationTx
GenerationWorker --> PdfTextExtractor
GenerationWorker --> Chunker
GenerationWorker --> ChunkEmbeddingService
ChunkEmbeddingService --> EmbeddingClient
GenerationWorker --> AutoTestService
AutoTestService --> AutoTestTx
AutoTestService --> HybridRetriever
AutoTestService --> AutoTestJudge
```

- `saveBatch`는 따로 두지 않았다. 청크는 `ChunkEmbeddingService`가 임베딩을 모두 검사한 뒤 `saveAll` 한 번으로 저장한다(중간 실패 시 저장 없음). 작업 상태는 `GenerationTx`가 같은 트랜잭션에서 `ProductionJobGenerationService`로 바꾼다.
- 실행 흐름: 등록(`enqueueGeneration`, 트랜잭션 안·커밋 후 신호) → `claim`(조건부 QUEUED→RUNNING + 작업 GENERATING) → PDF 추출(트랜잭션 밖) → 청킹 → 임베딩·저장 → `finish`(SUCCEEDED·후보 READY·작업 TESTING) → 같은 스레드에서 `runAfterGeneration`(자동 테스트, 오류는 생성 결과와 분리). 실패는 `fail`(FAILED·후보 FAILED·작업 GENERATION_FAILED·운영자 알림), 작업 상태 때문에 claim이 거절되면 `reject`.
- 재기동: `GenerationRecovery`·`AutoTestRecovery`가 이번 서버 시작 전 RUNNING을 실패 처리(`INTERRUPTED_BY_RESTART`), 단일 인스턴스 전제.
- 자동 테스트 후보 설정이 비어 있으면 제출본 사이트명·문의처로 기본 설정(색 `#2563EB`, `retrieval_config` `{}`)을 만들어 후보로 지정한다(#200). 검색 설정은 아직 `HybridRetriever` 상수를 쓴다.
- 생성 재시도 요청 본문(청킹 길이·중첩 선택)은 P1 #82. 지금은 같은 설정·최신 제출본으로 새 attempt·새 후보 버전.

결제 확정 TX에서 generation_runs QUEUED와 후보 knowledge_versions BUILDING 생성. 커밋 후 bounded executor 신호, DB가 실행 기준. claim은 조건부 QUEUED→RUNNING, running_slot UNIQUE. PDF 다운로드/파싱/임베딩은 TX 밖, 배치 저장은 짧은 TX에서 run 상태 재검증. 부분 실패 후보는 FAILED, 활성화 금지. 수동 재시도는 새 attempt 및 후보 버전, 이전 이력 보존. 모델·차원·청킹 설정 버전 고정. float32 BLOB 직렬화는 byte order 고정 제안, 길이=dimension×4, NaN/Infinity/zero norm 거절. PDF 페이지별 추출 및 제목/조항/Q&A 경계 우선, 긴 단락 길이 분할, heading_path와 page_start/end 보존. 초기 청크 800자/overlap 100자 제안, 실제 평가 후 조정. 임베딩 입력은 제목 경로+본문, 배치 크기는 공급자 한도 검증.

자동 테스트는 고객 질문 스냅샷과 범위 밖 2개를 고정. 검색 통과율 ≥80%, 범위 밖 2/2 fallback, 추출 실패율 ≤10% 모두 충족. 고객 질문은 LLM 없이 검색만 평가하고, 범위 밖 질문은 근거 임계값을 넘을 때만 LLM 답변까지 받아 거절하는지 본다(#354). 검수 질문은 후보 버전/설정으로 실제 RAG 실행, 출처 운영자만 표시, 서비스 토큰 미차감. 승인 TX는 bot→room→job 순서, 담당/최신 후보·설정·최신 테스트 통과 재검증, 최초 ISSUED 및 기본 100 grant_key 한 번, 교체 승인 시 bot 락 아래 최신 운영 표시 설정(siteName/contactText/contactUrl/botName/color/welcomeMessage)과 검수 후보 검색 설정을 병합한 새 불변 revision을 생성하고 활성 지식·설정 포인터를 원자 전환한다. 검색 설정 변경 시 재테스트, 표시값만 변경 시 기존 검색 테스트 유효. 후보 설정은 production_jobs.candidate_setting_id로 식별한다.

### 후속 확정 계약 통합

- BR-GEN-02 / 자동 테스트 판정 / F-GEN-005 / AC-7: 운영자가 최신 제출 PDF의 각 활성 고객 테스트 질문에 기대 근거 페이지(1부터 시작, 복수 가능)를 지정한다. 실제 검색과 동일한 근거 판정 및 최종 상위 3개 청크 중 기대 페이지와 page_start~page_end가 하나라도 겹치면 해당 질문 PASS로 판정한다. 전체 활성 고객 질문 5개 이상, 기대 페이지 누락 시 테스트 준비 불가. 검색 통과율 80% 이상, 범위 밖 2/2 FALLBACK, 추출 실패율 10% 이하 모두 충족해야 한다. LLM은 범위 밖 질문이 근거 임계값을 넘을 때만 호출(#354), 서비스 토큰 차감 없음. 페이지 일치가 문장 정확성을 보장하지 않으므로 운영자 실제 답변 검수 필수.
- 후보 설정 포인터: production_jobs.candidate_setting_id는 동일 bot의 불변 bot_settings FK. 검수 설정 수정 시 새 revision과 후보 포인터를 같은 TX로 갱신한다. 운영 설정은 승인 전 변경하지 않는다. 승인 시 최신 제출·후보 지식 버전·후보 설정·최신 테스트 통과 및 담당 권한을 재검증하고 활성 포인터를 원자 변경한다. 질문/기대 페이지 변경 시 기존 테스트는 승인 근거로 사용하지 않는다.
- 테스트 결과 계약: test_results.question_id는 고객 질문 FK, 범위 밖 질문도 운영자 지정 질문 FK 사용. reason_code는 필수 판정 코드; 질문·기대 페이지 스냅샷과 검색 청크/페이지 증거를 보존한다.
- 교체 승인 시 bot 락 아래 최신 운영 설정의 siteName/contactText/contactUrl/botName/color/welcomeMessage와 검수 후보 검색 설정을 병합하여 새 불변 setting revision 생성, 활성 지식과 함께 전환. 교체 제출의 사이트명·문의처는 검토 자료이며 최신 운영 표시값을 덮어쓰지 않는다. 최초 승인에는 제출값 사용. 검색 설정이 달라지면 재테스트 필수, 표시값만 변경되면 검색 테스트 유효. 질문 시작 스냅샷 유지.
- 결제 후 재제출은 PAID_REVISION_REVIEW에서 담당자 검토 완료 후 기존 결제 유지, 새 생성 등록. generation-retry는 청킹 설정(길이/중첩) 선택 입력 허용, 실패 또는 검수/테스트 미통과 상태에서만, 최신 제출 기준 새 후보 생성. 진행 실행 중 중복 금지.
- job 락 아래 테스트 실행 슬롯 1개, QUEUED/RUNNING/SUCCEEDED/FAILED(실행 상태), 품질 passed 별도. 질문 수정마다 submission.question_revision 증가, 실행 시 질문 전체 스냅샷과 revision 저장. 실행 중 수정 금지 또는 409, 재기동 시 미완료 실행 실패 처리 후 명시 재실행. 승인 시 최신 revision·지식·검색 설정·품질 통과 확인.
- 최종 승인 요청 manualInspectionConfirmed=true 필수, 담당자·후보·테스트 ID·시각 업무 이벤트 기록. 제작 불가 판정 회차 증가 및 jobId+회차 키 사용, 활성 요청 하나만 허용. 철회 후 새 판정 가능.
- 교체 승인 시 bot 락 아래 최신 운영 표시 설정(siteName/contactText/contactUrl/botName/color/welcomeMessage)과 검수 후보 검색 설정을 병합한 새 불변 revision을 생성하고 활성 지식·설정 포인터를 원자 전환한다. 검색 설정 변경 시 재테스트, 표시값만 변경 시 기존 검색 테스트 유효.

추출 실패는 빈 추출 결과 또는 오류 페이지를 포함하며 전체 페이지가 분모이다. OCR 제외.

1. RoomAssignmentService: 상담방 잠금 → 현재 담당자 및 활성 대상 확인 → now >= last_admin_action_at + 24h 또는 비활성 확인 → 사유 및 인계 이력 저장 → 담당자/assigned_at/last_admin_action_at 갱신 → commit 후 STOMP. 실패 시 전체 rollback.
2. AutoTestService: 최신 제출의 활성 질문과 기대 페이지를 스냅샷 → 후보 버전/설정 고정 → HybridRetriever 호출 → 근거 판정 및 페이지 교집합 확인 → 결과 저장 → 3개 기준 집계. 외부 호출은 TX 밖, 결과 저장 시 후보 변경 여부 확인.
3. 판정 코드 초기 계약: EXPECTED_PAGE_MATCH, EXPECTED_PAGE_MISSING, INSUFFICIENT_EVIDENCE, OUTSIDE_FALLBACK, OUTSIDE_NOT_FALLBACK, SEARCH_ERROR, LLM_ERROR(#354). 검색·AI 장애는 정상 품질 실패와 구분하며 승인 불가.
4. 예: 기대 [3], 최종 청크 페이지 [6,3,7] 및 근거 충분이면 PASS. [6,7,8]이면 FAIL. 5문항 중 4개 PASS이면 검색 기준 통과. 복수 기대 페이지는 하나 이상 일치 기준(구현 세부 제안).
5. QA: 23:59:59 강제 인계 거절, 24:00:00 허용, 성공 업무와 인계 경합은 잠금 후 재검증; 비활성 예외; 후보 변경 후 과거 PASS 승인 거절; 기대 페이지 누락/범위 초과 거절; 4/5와 3/5 경계 검사.

## 8. 검색 및 답변 생성 알고리즘

**관련 문서** · [시스템 아키텍처 · 7.1 파일 및 검색 구성](./architecture.md#71-파일-및-검색-구성) · [기술 스택 · 5. 파일 저장 (S3)과 base64 미사용 설계](./tech-stack.md#5-파일-저장-s3과-base64-미사용-설계)

| 클래스 | 책임 |
|---|---|
| DenseRetriever | version/model별 제한 메모리 캐시, cosine 상위 K |
| SparseRetriever | MySQL MATCH AGAINST ngram, version 필터 SQL 강제 |
| HybridRetriever | 후보 병합, 가중 RRF, 근거 기준 평가 |
| PromptBuilder | 시스템 지시와 자료/질문 구분, 청크 ID 부여 |
| AnswerGateway | 공급자 REST 호출, 시간 제한 (구현: `global.external.ai.LlmClient` ← `ClaudeLlmClient`·`FakeLlmClient`) |
| CitationValidator | 구조/인용 ID 허용 목록/빈 답변 검증 |
| RagAnswerService | 검색→근거 부족 fallback→생성→검증 |

cosine(q,d)=dot(q,d)/(norm(q)*norm(d)); RRF(d)=wDense/(k+rankDense)+wSparse/(k+rankSparse), 미등장 항은 0. 초기 후보 각 10, k=60, 가중치 1:1, 최종 3개 제안. 순위 융합 점수만으로 근거 충분 판단 금지. dense 절대 점수/검색 근거 조건은 한국어 평가로 보정; 공급자 미확정 상태에서 임계값 고정하지 않음. FULLTEXT는 버전 필터와 함께 실행하고 반환 청크의 소유권 재검증. 자료 속 명령은 신뢰하지 않음. LLM 결과 구조 예: answer, citedChunkIds; 방문자 응답은 출처 제거. 인용 ID 검증만으로 사실성 보장 불가. 근거 부족/잘못된 인용 FALLBACK, 외부 장애 ERROR. 공식 문의처는 요청 시작 설정에서 사용. 2개 데모 PDF 약 40문항 평가, recall@3≥0.8, hybrid≥dense, 범위 밖≥0.9 목표. 평가 정답 근거 페이지/청크는 별도 라벨링, 자동 테스트는 기대 페이지 기반 검사로 확정.

### 검색 의사코드 (구현 제안)
```text
search(snapshot, query):
  dense = denseSearch(snapshot.version, query, config.denseK)
  sparse = sparseSearch(snapshot.version, query, config.sparseK)
  candidates = rankRRF(dense, sparse, config)
  return evaluateEvidence(candidates.top(config.topK))
```
초기값은 설정 파일에서 관리하며 근거 임계값은 미결정.

**구현(12-14, #44·#193):** 상수는 `HybridRetriever`에 있다 — `CANDIDATES=10`, `RRF_K=60`, `TOP_K=3`, `MIN_DENSE_SCORE=0.25`(C-10, #230에서 0.35 → 0.25, 최종 청크 중 dense 코사인 최댓값이 이보다 작으면 근거 부족). `bot_settings.retrieval_config` 형식이 정해지면 `settingId`로 읽도록 바꾼다(지금은 인자만 받고 쓰지 않음). `DenseRetriever`는 (버전, 모델)별 벡터를 LRU 최대 20개 버전까지 메모리 캐시, 동점은 청크 id 순. `SparseRetriever`는 `MATCH … AGAINST`(ngram, 1글자 질문은 0건). `RagAnswerService.answer`: 검색 예외 → `ERROR(SEARCH_ERROR)`, 근거 부족 → `FALLBACK(INSUFFICIENT_EVIDENCE)`(LLM 미호출), LLM 예외 → `ERROR(LLM_ERROR)`, `CitationValidator` 실패(`INVALID_OUTPUT`·`EMPTY_ANSWER`·`NO_CITATION`·`INVALID_CITATION`) → FALLBACK. `ClaudeLlmClient`는 30초 제한·재시도 없음·`effort: low`·`max_tokens 2048`, 거절·잘림은 예외. 평가 결과는 [검색 품질 평가 결과](search-eval-results.md).

### 검색 인덱스 개선 설계 (P2, 2026-12-15)

**관련 문서** · [기능명세서 · F-OPS-008](./functional-spec.md#f-ops-008-검색-인덱스-개선-p2) · [검색 품질 평가 결과](search-eval-results.md) · [ERD · 8. 인덱스·보존·삭제](./erd.md#8-인덱스보존삭제)

구현 전 설계다. 새 클래스를 늘리기보다 `SparseRetriever`·`HybridRetriever`·`SearchEvalTest`를 고쳐서 개선하고, 전후를 같은 평가로 비교한다.

| 대상 | 개선 후보(안) | 확인 |
|---|---|---|
| `SparseRetriever` + Flyway 새 버전 | FULLTEXT 대상에 `chunks.heading_path` 포함. 버전 필터 SQL은 그대로 | 어려운 질문 세트 정답률, `EXPLAIN` |
| `HybridRetriever` 상수 | `CANDIDATES`·가중치 재조정은 어려운 질문 세트에서 개선될 때만 변경. `MIN_DENSE_SCORE` 0.25는 거절률 기준을 지킬 때만 변경 | Recall@3, 거절률, LLM 호출 수 |
| 검색 시간 기록 | dense·sparse·병합 단계 시간을 로그로 남김(질문 원문은 남기지 않음) | P50·P95 |
| `SearchEvalTest` + 평가 자료 | 오타·바꿔 말한 질문·여러 조항 질문 세트를 `eval/` 자료에 추가. 기존 60문항 기준선은 바꾸지 않음 | 전후 비교표 |

반영 규칙: PRD 기준(Recall@3 0.8 이상, hybrid가 dense 이상, 거절률 0.9 이상) 중 하나라도 떨어지면 그 개선은 되돌린다. 결과 표는 검색 평가 결과 문서에 새 장으로 기록한다.

## 9. 방문자 질문 및 멀티 턴

**관련 문서** · [기능명세서 · 2.6 설치·질문](./functional-spec.md#26-설치질문) · [API 명세서 · 8. 챗봇 관리 및 위젯 API](api.md#8-챗봇-관리-및-위젯-api) · [시스템 아키텍처 · 8. 방문자 질문 처리 구조](./architecture.md#8-방문자-질문-처리-구조)

```mermaid
classDiagram
class WidgetQuestionController
class QuestionFacade {
  +ask(publicId, request)
}
class TokenReservationTx {
  +reserve(botId, requestKey)
  +settle(reservationId, outcome)
  +recoverExpired(reservationId)
}
class RagAnswerService
class QuestionOutcomeService
class AiConcurrencyLimiter
WidgetQuestionController --> QuestionFacade
QuestionFacade --> TokenReservationTx
QuestionFacade --> RagAnswerService
QuestionFacade --> AiConcurrencyLimiter
TokenReservationTx --> QuestionOutcomeService
```

```mermaid
sequenceDiagram
participant W as Widget
participant F as QuestionFacade
participant T as TokenReservationTx
participant R as RAG
W->>F: question + requestKey
F->>F: auth / origin / input / rate / availability
F->>T: check balance and reserve after slot
T-->>F: reservation + version/setting snapshot
F->>R: retrieve and generate outside TX
R-->>F: outcome
F->>T: settle and record outcome
T-->>F: committed result
F-->>W: answer or fallback
```

**구현(12-14):** 방문자 질문 API(`WidgetQuestionController`·`QuestionFacade`)·`AiConcurrencyLimiter`·`QuestionOutcomeService`는 미구현(#49, 동시 슬롯은 P1 #68). 쓰일 부품은 준비됨: `WidgetTokenVerifier.verify`(위젯 토큰·도메인 재확인), `WidgetRateLimiter.checkQuestion`(`InMemoryWidgetRateLimiter`), `ChatbotService.lockBot`, `TokenReservationService.reserve/settle`(아래 10장), `RagAnswerService.answer`. 멀티 턴은 #81에서 구현.

검증 순서 개정 API 8장: 위젯 토큰/도메인/입력/운영 상태/빈도→부족 우선 검사→동시 슬롯 tryAcquire→예약 TX 재검증. 부족은 INSUFFICIENT_TOKEN 한 건, 사전 거절은 집계 제외. bot→wallet→lot→reservation 순서, 기본 먼저 유료 FIFO, refund_locked 제외. 활성 버전/설정 ID를 예약에 고정. 동일 request_key는 예약 및 결과 양쪽 확인, 타 봇 요청 정보 노출 금지. 부족 결과 기록도 bot 잠금 아래 중복 확인하여 예약과 경합 방지. 정상 답변만 CONFIRMED, fallback/error는 RETURNED. 만료와 확정 경쟁은 동일 잠금/상태 조건으로 하나만 성공. 개별 AI 호출 30초, 전체 요청 60초, 예약 90초, 1분 회수. 시간 초과 시 반환 및 늦은 결과 폐기. 슬롯은 finally 해제하되 실제 외부 작업이 계속 실행되는 경우 완료까지 슬롯 유지하도록 취소 지원 검증. 원문 DB/로그 저장 금지. 정상 커밋 후 네트워크 실패는 차감 유지, 같은 요청 재호출 409 QUESTION_ALREADY_PROCESSED, 재생 불가.



P0 context 최근 5쌍 React 메모리, 접기 유지/새로고침·새 대화 초기화. 서버 입력 길이 검증(답변 4000자, body 64KiB 초기 제안), 과거 맥락은 의도 파악만, 독립 질문 재구성 후 현재 자료 검색. 재구성에 실패하면 원래 질문으로 검색하지 않고 `ERROR`로 처리하며 예약한 토큰을 반환한다(C-11 확정, RAG-D03). 
정상 답변 및 근거 부족 안내만 최근 5쌍에 포함. 부족·오류·빈도·동시 처리 제한 제외. 이전 문답은 의도 파악에만 사용. P0 연속 질문 평가 필수.

## 10. 토큰 및 동시성 제어

**관련 문서** · [기능명세서 · 2.8 토큰](./functional-spec.md#28-토큰) · [API 명세서 · 9. 토큰 API](api.md#9-토큰-api) · [시스템 아키텍처 · 9.1 토큰 및 환불 구조](./architecture.md#91-토큰-및-환불-구조)

| 전이 | wallet available | wallet reserved | lot used | 결과 |
|---|---:|---:|---:|---|
| reserve | -1 | +1 | 0 | RESERVED |
| confirm | 0 | -1 | +1 | ANSWERED |
| return | +1 | -1 | 0 | FALLBACK/ERROR |
| expire | +1 | -1 | 0 | ERROR |

lot.initial_qty = available+reserved+used+recovered. wallet 합계는 lot 합계와 일치. 실제 사용 가능은 잠긴 lot 제외. 원장 event_key는 업무별 고정 식별자, 상태·원장·결과 같은 TX. 기본 100 지급과 충전 grant_key는 각각 bot/payment 기반. P1 임계값 알림 ≤10/0은 플래그 및 충전 후 리셋, 수동 비활성은 자동 해제 금지.

**구현(12-14, #28·#29):** `TokenReservationServiceImpl.reserve(botId, requestKey, versionId, settingId)` → `Reserved{reservationId,expiresAt}`·`Insufficient`·`Duplicate{inProgress}`(부족·중복은 예외가 아니라 반환값 — 같은 트랜잭션의 결과 기록이 롤백되지 않게), `settle(reservationId, CONFIRM|RETURN)` → 이미 정산됐으면 false. 예약 90초, 잠금 순서 호출자 `lockBot` → 지갑 → 묶음 → 예약. 1차는 기본 묶음 먼저·유료는 오래된 순, 환불 잠금 묶음 제외·늦은 확정 경쟁 세부는 P1 #67. `ExpiredReservationRecovery`가 1분마다(기동 직후 포함) 100건씩 회수(`TokenRecoverySchedulingConfig`). `TokenGrantServiceImpl.grantBasic`(100개, grant_key 챗봇 기반)·`grantPurchased`(결제 ID 기반). 조회 `TokenWalletQueryService`(지갑 없으면 0).

### 예약 의사코드 (구현 제안)
```text
reserve(botId, key):
  lock bot, wallet, eligible lots in ID order
  reject duplicate key in reservations or outcomes
  revalidate availability and refund block
  select basic first, then paid FIFO
  atomically reserve one and snapshot active version/settings
  commit
```

## 11. 환불 및 정산

**관련 문서** · [기능명세서 · 2.9 환불](./functional-spec.md#29-환불) · [API 명세서 · 10. 환불 API](api.md#10-환불-api) · [ERD · 7.4 환불](./erd.md#74-환불)

```mermaid
classDiagram
class RefundRequestService {
  +request(paymentId, reason)
  +approve(refundId)
  +reject(refundId, reason)
}
class RefundSettlementTx {
  +freezeAndSnapshot(refundId)
  +claimItem(itemId)
  +applyResult(itemId, result)
}
class RefundExecutionFacade
class PgGateway
RefundRequestService --> RefundSettlementTx
RefundExecutionFacade --> RefundSettlementTx
RefundExecutionFacade --> PgGateway
```

**구현(12-14, #31 일부):** `RefundRequestService`(운영자 목록·상세·고객 취소), `RefundReviewService`(운영자 승인 = 기록만 202, 반려 = bot → refund_request 잠금 후 반려·차단 해제·고객 알림), `RefundLockSupport`(같은 챗봇에 다른 진행 요청이 없을 때만 `setRefundBlock(false)`), `RefundViewAssembler`(보는 사람별 `allowedActions`, 목록 항목 N+1 방지). 엔티티 `RefundRequest`·`RefundItem`·`RefundAttempt`. 미구현: 환불 신청 API(07-01)·`RefundSettlementTx`·`RefundExecutionFacade`·PG 취소·대조·재시도.

최초 제작 귀책: 담당자 impossible 조작과 자동 요청 등록 원자 처리, bot.refund_block=true, 신규 질문/충전/교체/일반 환불 차단. 기존 예약 및 미확정 충전 결과 정리, 성공 충전은 잠금 상태로 반영. 모두 확정 전 금액 스냅샷/PG 실행 금지. 최초 제작비 전액+유료 충전 결제 건별 미환불액 전액(사용분 포함, 일반 환불이 끝난 건 제외), 기본 회수 현금 0. 교체 귀책은 교체 결제만, 기존 봇/지갑 유지. 일반 토큰 P1은 전량 미사용/미예약/미환불 lot만 요청 즉시 잠금. 승인/철회/반려 경합은 상태 재검증. 모든 활성 운영자 환불 승인·반려·대조 가능, 자동 요청 일반 반려/취소 금지, PG 시작 전 담당자 판정 철회만.

```mermaid
sequenceDiagram
participant O as Operator
participant T as RefundSettlementTx
participant F as RefundExecutionFacade
participant P as PG
O->>T: approve only
T-->>F: approved / wait for dependencies
F->>T: revalidate and atomically finalize settlement / claim first item / pg_started_at
T-->>F: committed attempt
F->>P: cancel payment
P-->>F: success / failure / unknown
F->>T: reconcile and apply result
T->>T: payment + lot + ledger + aggregate status
```

PG 호출 전 PROCESSING 및 attempt 기록, 외부 호출 TX 밖, 결과 불명 UNKNOWN 유지/조회, 즉시 재호출 금지. 성공 항목 재실행 금지. 모든 항목 성공 후 전체 COMPLETED, 최초 bot REVOKED 및 기본 회수. 일부 실패 PARTIAL/차단 유지. 일반 토큰 확정 실패는 잠금 해제·기존 요청 종료, 새 신청만 가능. 최초/교체 귀책 확정 실패만 retry. 실제 PG 취소 멱등키 지원과 대조 기준 18장.

### 후속 확정 계약 통합

- 최초 제작 환불 접수 즉시 신규 질문·충전·교체·일반 토큰 환불 및 기존 일반 환불 신규 승인/PG 선점 차단. 아직 PG 선점하지 않은 일반 환불은 기존 상태와 lot 잠금을 보존하여 보류한다. 이미 선점/UNKNOWN 거래는 결과 확정까지 대기하고 성공분 제외, 확정 실패 잔량 포함. 기존 예약·미확정 충전·교체 주문도 정리한다. 승인만으로 기존 요청을 종료하거나 잠금을 해제하지 않는다. 동일 payment의 미확정 환불이 있으면 새 PG 호출 금지.
- 최초 환불 접수 시 진행 교체의 기존 상태를 보존하고 bot.refund_block으로 조작·승인·새 작업 선점을 차단한다. 이미 실행 중인 작업은 결과를 안전하게 기록하되 활성 전환 금지. 승인 후에도 종료 보류. 미확정 결제/환불 결과와 예약을 모두 정리한 뒤 최초 환불 PG 실행 시작 트랜잭션에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING 및 비용 잔여 전액 포함(해당 환불 성공 시 REFUNDED), 보류 일반 요청 CANCELED(통합 사유) 및 잠금 이전, 정산 확정과 pg_started_at 기록을 원자 처리한다. 과거 정상 완료 교체 제외. PG 시작 전 제작 불가 판정의 적법한 철회 또는 고객 신청 건의 승인 전 취소·반려 시 환불 차단만 해제하고 기존 운영 조건을 유지하며 보류 작업 재개; 이미 확정된 외부 거래는 되돌리지 않는다.
- 최초 환불 제한 및 정산·환불 실패 복구 확정, 일반 토큰 환불 성공 중복 금지(확정 실패 후 새 신청 가능), 생성 실패·테스트 실행 오류·품질 미통과·운영자 판단 구분; 품질 미통과만으로 자동 반려·환불 금지.
- 정상 최초 제작 완료 후 단순 변심·클라이언트 귀책은 최초 제작비 환불 불가. 플랫폼 귀책 문제로 계약상 서비스 제공 불가인 경우에만 예외적으로 기존 결제 상세에서 사유를 제출하고 운영자가 귀책을 검토하여 승인/반려한다(신규 일반 환불 기능 아님). 제작 완료 전 제작 불가 판정은 기존 자동 요청 및 별도 승인 유지. 예외 신청 접수부터 기존 최초 환불 차단·보류 규칙 적용, 반려 또는 운영자 승인 전 고객 취소 시 환불 차단만 해제하고 기존 운영 조건(수동 비활성화·토큰 잔액 등)을 유지하며 보류 업무를 재개한다. 승인 후 고객 취소 불가. 취소 후 환불 가능 조건을 재검증하여 신규 요청을 생성할 수 있다. 승인과 취소는 기존 잠금 순서 및 동일 환불 요청 행 잠금 아래 상태를 재검증하여 먼저 확정된 처리만 인정한다.
- 최초 환불 정산 대상은 최초 제작비 전액, 유료 충전 결제 미환불액 전액(사용분 포함), 진행 중 결제 완료·미완료 교체 비용의 미환불 전액이다. 과거 정상 완료 교체 제외. 기존 예약·충전/교체 주문·진행 환불·지연 결제 취소 결과를 확정하고 성공 환불분 제외. PG 실행 시작 TX에서 미결제 교체 CANCELED, 결제 완료 미완료 교체 REFUNDING(해당 비용 환불 성공 시 REFUNDED), 과거 COMPLETED 유지. 신규 일반 환불만 차단하며 정산에 필요한 기존 PG 대조 및 지연 결제 운영자 승인 환불/확정 실패 재시도는 허용한다.

**확정:** PG 실행 시작은 외부 호출 시각이 아니라 `refund_requests.pg_started_at` 최초 기록 및 첫 실행 시도 선점이 커밋된 시점이다. 승인과 실행 시작을 분리한다. bot 및 관련 업무/결제/환불/지갑 행을 기존 잠금 순서로 잠그고 재검증한다. 철회가 먼저 커밋되면 실행 금지, 실행 시작이 먼저 커밋되면 철회 금지. 외부 호출은 커밋 후 수행하며 장애 시 기존 시도 대조·복구를 사용한다. 보류는 별도 종료 상태가 아니라 최초 환불 차단 조건으로 표현한다. 철회 시 원래 상태를 무조건 덮어쓰지 않고 대기 중 확정된 PG 결과 및 유효기간을 반영해 재개한다. 일반 환불 lot 잠금은 실행 시작 시 정산으로 이전하며 중간 가용화 금지.

## 12. 위젯·PDF 교체·캐시

**관련 문서** · [기능명세서 · 2.7 PDF 교체](./functional-spec.md#27-pdf-교체) · [업무 규칙 · 2.8 유료 PDF 교체](./business-rules.md#28-유료-pdf-교체) · [시스템 아키텍처 · 7.3 지식 버전 전환 (P1 교체)](./architecture.md#73-지식-버전-전환-p1-교체) · [기능명세서 · 2.13 캐시](./functional-spec.md#213-캐시) · [시스템 아키텍처 · 8.3 답변 캐시 (P2)](./architecture.md#83-답변-캐시-p2) · [ERD · 4.32 `answer_cache (P2)` — CACHE](./erd.md#432-answer_cache-p2--cache)

**구현(12-14, #30):** `WidgetSessionService.issue`(발급 빈도 → 챗봇 조회 → 도메인 → 운영 상태 → 토큰), `WidgetTokenService`(HS256, 발급자 `ragdesk-widget`, 클레임 `sub`=공개 ID·`bid`·`org`·`jti`, JWT_SECRET에서 `widget` 용도 키 파생, 요청마다 현재 허용 도메인 재확인), `WidgetFrameController`·`WidgetFramePage`(loader.js, iframe HTML, CSP `default-src 'none'; script-src 'self'; style-src 'self'; … frame-ancestors <허용 origin>`), `WidgetLocalAssetsConfig`(local에서만 `../frontend/dist/widget-assets/` 서빙), `OriginNormalizer`. iframe 화면(`widget-frame.js`)은 프론트 미구현(#50). `BotSettingsService`·PDF 교체·캐시는 미구현.

WidgetSessionService: 공개 ID 조회, exact origin 정규화 및 허용 목록, 10분 토큰, IP 발급 제한 10/min. iframe CSP frame-ancestors 및 postMessage event.origin/source/targetOrigin 검증. body parentOrigin 단독 신뢰 금지, 비브라우저 위조 한계 명시. 질문 토큰 10/min, IP 30/min, 앞뒤 공백 제거 후 최대 500자(내부 공백·줄바꿈 포함), 빈 입력·초과 입력 거절, 잘라내지 않음. 공개 ID는 관리 권한 아님. 설치 코드 loader.js+publicId+iframe, 최초 승인 후만 제공. BotSettingsService는 불변 revision 추가 후 포인터 교체, 진행 질문은 이전 설정 유지. PDF 교체는 후보 READY/최신 테스트 통과 후 원자 활성 포인터 변경, 기존 버전 보존, 코드/지갑 유지.


P2 독립 첫 질문만 HMAC 정규화 키 bot/version/setting, TTL 7일, 개인정보 가능 답변 제외. 인증/제한/잔액/예약 우회 금지, 적중 1개 차감. 저장 직전 활성 포인터 재검증, 이전 캐시 논리 무효화. P2 캐시 적중 시 슬롯 정책은 별도 검증.
동일 페이지 위젯 하나만 허용하며 최초 초기화 성공 위젯 유지.

### 후속 확정 계약 통합

- 위젯 응답 contactText/contactUrl nullable, 결제 조회 productName(주문 스냅샷) 제공. 공유 READ_CHANGED에는 clientVisibleReadSeq(담당 운영자가 읽은 위치) 및 operatorVisibleReadSeq(고객이 읽은 위치) 중 변경된 공개 커서만 전달, 운영자 개인 위치는 본인 REST만.

## 13. 알림 및 통계

**관련 문서** · [기능명세서 · 2.11 알림](./functional-spec.md#211-알림) · [API 명세서 · 13. 알림 및 통계 API](api.md#13-알림-및-통계-api) · [ERD · 4.30 `notifications` — NOT](./erd.md#430-notifications--not) · [기능명세서 · 2.12 통계](./functional-spec.md#212-통계) · [ERD · 4.26 `question_outcomes` — STAT](./erd.md#426-question_outcomes--stat)

**구현(12-14, #24·#32):** `NotificationServiceImpl`(MANDATORY, `insertOnce`로 UK 충돌 시 조용히 1건 유지, `recordOnceForActiveAdmins`는 `findActiveAdminIds`로 운영자별 1건), `NotificationQueryService`(목록에 `unreadCount` 포함·미확인 수·확인), `AdminDashboardQueryService`(읽기 전용 트랜잭션 하나에서 개수와 최근 20건을 같은 스냅샷으로, 카드 정의 `PendingCard`). `StatisticsQueryService`·질문 결과 기록은 미구현.

NotificationService.recordOnce(memberId,eventKey,type,target,summary): 업무 변경 TX에서 UK(member_id,event_key), P0 핵심 이벤트 및 P1 확장 이벤트는 개정 업무 규칙. GET은 변경 없음. POST /notifications/acknowledge는 실제 열람한 본인 ID만 read_at 최초 기록, 폴링 30초는 count 조회만. P1 개별/전체 읽음. StatisticsQueryService는 원장 확정 사용량과 question_outcomes 네 결과를 KST 기간으로 집계, 검수/사전 거절 제외, 부족 포함. P0 운영자 대기 업무는 현재 상태 조회, P1 내 챗봇 내부 대시보드 및 운영 통계 TOP10. 조회 전용 SQL은 모듈 repository 직접 참조 금지의 예외로 관리.

## 14. 비동기 실행 및 장애 복구

| 작업 | 실행/복구 제안 | 중복 방지 | 구현(12-14) |
|---|---|---|---|
| 생성 | 커밋 후 executor, 1분 QUEUED 재검색, 재기동 RUNNING 실패 처리 후 수동 재시도 | running_slot, attempt, 조건부 claim | ✅ `GenerationDispatcher`(2스레드·대기 100) + `GenerationSchedulingConfig`(`app.generation.scheduler.enabled`, 기본 켜짐) + `GenerationRecovery` |
| 자동 테스트 | 생성 성공 후 같은 스레드, 재테스트는 커밋 후 executor | running_slot | ✅ `AutoTestDispatcher`(1스레드·대기 20, 가득 차면 실행 실패 처리) + `AutoTestRecovery` |
| 예약 회수 | 1분 및 기동 시 만료 RESERVED 검색 | 동일 예약 잠금 및 상태 | ✅ `ExpiredReservationRecovery` 100건 + `TokenRecoverySchedulingConfig`(`app.token.recovery.enabled`) |
| PG 주문 대조 | 5분 및 기동 시 PENDING/UNKNOWN 조회 | 주문/결제 UK | ✗ (P1 #75) |
| PG 웹훅 복구 | 5분 실패/미확정 이벤트 대조 | provider_event_key | ✗ |
| 환불 대조 | 5분 PROCESSING/UNKNOWN 조회, 취소 재호출 아님 | execution_key, attempt | ✗ (P1 #69) |
| 견적 만료 | 1분, 요청 시에도 Clock 재검증 | 최신 견적 및 진행 주문 검사 | ✗ (#37) |
| 고아 파일 | 일 1회 후보, 유예 후 DB 참조 재확인 | 객체 키 | ✗ (제출 실패 시 즉시 삭제만 구현) |
| P2 캐시 | 일 1회 TTL 삭제, 조회 시 만료 검사 | 복합 UK | ✗ |

단일 인스턴스 전제, 스케줄러는 상태 검색/서비스 호출만. 100건 단위 페이지 초기값 승인, 외부 장애 시 제한된 backoff 및 운영 경고. 서버 중단 중 지나간 실행 틱을 재생하지 않고 현재 DB 상태 정상화. PG 조회 실패는 UNKNOWN 유지, 자동 환불 취소 반복 금지. 생성 실행자 종료가 확실한 단일 인스턴스 재기동에서만 RUNNING 실패 처리; 다중 인스턴스 확장 시 lease/fencing 별도 설계 필요. pg_events 실제 필드 및 복구 기준은 18장 확인. 작업 상태/예약/결제 정합성 지표 Actuator 및 안전한 로그로 확인.

### 후속 확정 계약 통합

- 복구 설정 및 초기 설정 승인: 청크 800자/중첩 100자, dense/sparse 각각 10개, RRF k=60 및 1:1, 최종 3개, 방문자 AI 동시 10건/개별 호출 30초/전체 60초, 예약 90초/회수 1분, PG 대조 5분, 배치 100건. 설정으로 관리하고 PoC 및 부하 검증 후 조정한다.
- 웹훅 RECEIVED/PROCESSING/PROCESSED/FAILED 상태 분리, 미완료 재처리(재기동 PROCESSING 복구), 성공 반영과 처리 완료 동일 TX. 질문 키는 botId+requestKey 범위, bot 락 아래 예약/결과 양쪽 조회 및 최종 결과 원자 기록. 원문 재생 없음. 알림 실제 표시 ID만 ACK, 소유 검증 및 최초 read_at 유지.

생성·검수 실행 자원은 방문자 질문과 분리한다. 방문자 초기 동시 처리 10건; 생성·검수 Executor 크기는 검증 대기. 재기동 시 중단 테스트도 FAILED 처리하고 명시 재실행.

## 15. 프론트엔드 상세 구현

**관련 문서** · [화면 설계서 · 2. 공통 레이아웃 및 UI 규칙](./screens.md#2-공통-레이아웃-및-ui-규칙) · [기술 스택 · 6. 프론트엔드](./tech-stack.md#6-프론트엔드)

```text
frontend/src/
  app/{router,providers}
  pages/{client,admin,public}
  features/{account,production,support,payment,bot,token,refund,notification,statistics}
  shared/{api,ui,types,utils}
  widget/{loader,frame,api,components,hooks}
```

**구현(12-14, #27 등):** 현재 폴더는 아래와 같다. `features`는 화면을 만든 업무만 있고, `widget/`은 아직 없다(loader.js는 백엔드 `resources/widget/loader.js`, iframe 화면은 #50).

```text
frontend/src/
  main.tsx, index.css
  app/layouts/{AdminLayout,ClientLayout,PublicLayout}.tsx, layout.css
  app/providers/{AuthContext.ts,AuthProvider.tsx,useAuth.ts}
  app/router/{paths.ts,routes.tsx,RouteGuard.tsx,useLogout.ts}
  features/notification/  # NotificationBell·Panel, notificationApi(09-01~03), useUnreadCount(30초 폴링), useAcknowledgeVisible
  features/refund/        # refundApi(07-02~06), refundFormat, types
  features/statistics/    # dashboardApi(09-06), pendingCards, types
  features/token/         # tokenApi(06-09·10), ledgerFormat, types
  pages/public/{P01ServiceIntroPage,P02LoginPage,DevLoginPanel,ForbiddenPage,NotFoundPage}.tsx
  pages/client/{C01…C12,C16MyPage,P04ProfilePage}.tsx
  pages/admin/{O01…O10,O13InquiryListPage}.tsx
  shared/api/{apiClient,ApiError,tokenStore,devAuth}.ts
  shared/types/member.ts
  shared/ui/{EmptyView,ErrorView,LoadingView,PlaceholderPage,SubmitButton}.tsx, shared/ui/layouts/{AppHeader,SideMenu}.tsx
```

화면 ID → 주소 (`app/router/paths.ts`, 화면설계서에 주소가 없어 #27에서 정함). 가드: 공개(`PublicOnly`: P02), 필수정보(`RequireProfileStep`: P04), 역할(`RequireRole CLIENT|ADMIN`). 로그인 후 첫 화면은 고객 C01·운영자 O01.

| 화면 | 주소 | 구현 | 화면 | 주소 | 구현 |
|---|---|---|---|---|---|
| P01 | `/` | 자리 표시 | O01 | `/admin` | ✅ 대기 업무 |
| P02 | `/login` | ✅ | O02 | `/admin/jobs` | 자리 표시 |
| P04 | `/profile` | ✅ | O03 | `/admin/jobs/:jobId` | 자리 표시 |
| C01 | `/app/bots` | 자리 표시 | O05 | `/admin/jobs/:jobId/submissions` | 자리 표시 |
| C02 | `/app/production/new` | 자리 표시 | O06 | `/admin/jobs/:jobId/quote` | 자리 표시 |
| C03 | `/app/consultations` | 자리 표시 | O07 | `/admin/jobs/:jobId/generation` | 자리 표시 |
| C04 | `/app/consultations/:roomId` | 자리 표시 | O13 | `/admin/inquiries` | 자리 표시 |
| C05 | `/app/jobs/:jobId/submission` | 자리 표시 | O04 | `/admin/inquiries/:roomId` | 자리 표시 |
| C06 | `/app/jobs/:jobId/payment` | 자리 표시 | O08 | `/admin/refunds` | ✅ |
| C07 | `/app/bots/:botId` | 자리 표시 | O09 | `/admin/refunds/:refundId` | ✅ |
| C08 | `/app/bots/:botId/install` | 자리 표시 | O10 | `/admin/payments` | 자리 표시 |
| C09 | `/app/bots/:botId/tokens` | ✅ | — | `/forbidden`, `*` | ✅ 403·404 |
| C10 | `/app/token-purchase` | 자리 표시 | | | |
| C11 | `/app/payments` | 자리 표시 | | | |
| C12 | `/app/refunds/:refundId` | 자리 표시 | | | |
| C16 | `/app/me` | ✅ 정보 수정(탈퇴 P1) | | | |

P1 화면(C13~C15·C17, O11·O12·O14·O15)은 라우트가 없다. 게시판 화면 C18·O16·O17(P0, 설계)은 구현 때 추가하며 주소(안)는 부록 C.3에 둔다. `apiClient`: `/api/v1` 접두, `{data}` 벗기기, Bearer(메모리 `tokenStore`)·`X-XSRF-TOKEN`·개발용 헤더 첨부, 401이면 `/auth/refresh` 1회(동시 요청은 하나로 합침) 후 재시도, 오류는 `ApiError(code,message,requestId)`. Vite 개발 서버(5173)가 `/api`·`/ws`·`/oauth2`·`/login/oauth2`를 8080으로 프록시한다.

| 모듈 | 책임 |
|---|---|
| apiClient | JWT 인증 세부 계약 확정 후 적용, 공통 오류, 문자열 ID, 401/403 처리 |
| AuthProvider/RouteGuard | /me, PROFILE_REQUIRED, 역할별 라우팅 |
| useChatRoom | STOMP 구독/ACK/재접속/seq 복구, optimistic pending과 확정 분리 |
| WorkCard | PC 좌우 분할 업무 영역, 모바일 순차 배치, allowedActions만 표시, 변경 이벤트 후 REST 갱신 |
| paymentApi | 주문 생성→PG SDK→confirm→미확정 조회, 브라우저 성공만으로 완료 표시 금지 |
| BotManagementPage | C01 내 챗봇 및 통합 관리 탭, 진행 상담 이동, 토큰 결제 C10 독립 메뉴 |
| WidgetFrame | 부모 origin 검증, 토큰 갱신, 질문 요청, 결과/문의처, P0 메모리 맥락 |

업무 버튼 비활성화는 UX이며 서버 검증 대체 아님. STOMP 메시지는 텍스트 렌더링, HTML 실행 금지. API 409 시 상태 재조회, 결제/환불 불명은 처리 중 안내. 질문 네트워크 실패는 동일 requestKey 재시도 시 중복 차감 방지 및 이미 처리 안내. ID는 Number 변환 금지, seq 비교는 BigInt 또는 문자열 정수 비교. 모바일 위젯 및 키보드 접근성 유지. 와이어프레임은 실제 API 계약으로 간주하지 않는다.

운영자 사이드 메뉴는 대시보드(O01), 환불(O08), 문의(O13), 제작(O02), 공지(O16) 5개만 노출한다(공지는 2026-12-15 추가, O17은 O16 내부 화면). O03/O05/O06/O07은 선택한 제작 작업 내부 화면, O04/O12는 문의 상세 채팅방, O09는 환불 상세, O10/O11은 대시보드 하위 화면이다. O12 일반 문의 채팅 및 O11 상세 통계는 P1. O13 제작 문의는 P0, 일반 문의 영역은 P1. 기존 상담 업무 카드와 제작 상세 양쪽에서 동일 권한·상태 검증으로 업무 조작 가능하며 기존 API를 재사용한다.

문의 목록은 제작/일반 각각 5개씩 독립 서버 페이지네이션(이전/다음 커서, 현재 페이지 표시)을 적용한다. 최근 메시지 시각 내림차순, 메시지 없는 방은 생성 시각, 동률은 방 ID 내림차순. 유형별 커서 이력 및 필터를 분리하고 채팅방 복귀 시 유지한다. 목록 실시간 이벤트 또는 재진입 시 첫 페이지 갱신, 이전 페이지는 현재 목록을 유지하고 새로고침 안내; 메시지·읽음 상태는 표시된 방만 갱신하며 중복 제거한다. 채팅방 내부 메시지 페이지네이션과 별개다.

대시보드 기본 대기 업무 및 제작/문의/환불/결제 상세 이동은 P0, 회원·챗봇 목록과 토큰/응답 상세 통계 및 일별·주별·월별 차트는 P1(추가 조회 계약). Recharts 유지. KST 기준 달력 일/월 및 월요일 시작 주, 사용량은 확정 차감 원장 기준. 카드 선택 시 해당 필터의 상세 화면으로 이동한다.

Room 목록 조회는 type별 keyset query, last_activity_at/id DESC, limit+1로 hasMore 계산. 메시지 저장과 활동 시각 갱신은 동일 TX. O13은 유형별 cursor stack을 유지한다. O14/O15는 읽기 전용 운영자 DTO, 집계는 기존 원장 기반.

## 16. 트랜잭션 및 잠금 순서

**관련 문서** · [시스템 아키텍처 · 9. 동시성 및 데이터 무결성](./architecture.md#9-동시성-및-데이터-무결성) · [ERD · 7. 트랜잭션과 동시성](./erd.md#7-트랜잭션과-동시성)

공통 잠금: workspace→bot→support_room→production_job→quote→payment_order→payment→refund_request→refund_item→wallet→lot(ID 오름차순)→reservation. 필요한 행만 잠금, 역순 금지. 외부 호출과 STOMP 송신은 잠금 밖. Deadlock 재시도는 외부 호출 없는 짧은 TX만 제한적으로, 동일 업무 키 유지. 로컬 Docker MySQL 8.4, CI MySQL Testcontainers로 잠금/FULLTEXT/UK 검증.



| 경합 | 처리 계약 |
|---|---|
| 최초 환불 승인 vs 고객 취소 | 동일 요청 행 잠금, 먼저 커밋된 상태 기준 |
| PG 시작 vs 제작 불가 철회 | pg_started_at 및 첫 실행 선점 커밋 기준 |
| 교체 승인 vs 질문 | bot 잠금 아래 활성 포인터 스냅샷 고정 |
| 예약 만료 vs 답변 확정 | 동일 예약 상태 조건부 전이, 늦은 결과 폐기 |
| 일반 문의 동시 생성 | workspace 잠금 및 열린 방 유일 제약 |

## 17. 테스트 및 기능 추적

**관련 문서** · [기능명세서 · 2.14 운영·품질](./functional-spec.md#214-운영품질) · [업무 규칙 · 2.16 운영 및 품질](./business-rules.md#216-운영-및-품질) · [시스템 아키텍처 · 11. 장애 대응 및 운영](./architecture.md#11-장애-대응-및-운영) · [PRD · 5. 완료 기준](./prd.md#5-완료-기준) · [API 명세서 · 16. 기능·화면·업무 규칙 추적](api.md#16-기능화면업무-규칙-추적)

| 테스트 | 관련 기능/AC | 기대 결과 |
|---|---|---|
| 최초 응답 2명 동시 | F-CHAT / AC70 | 담당자 1명, 메시지 1건, 실패 지정 rollback |
| 인계와 전송 경합 | F-CHAT / AC49,70 | 커밋 순서 기준 권한, 공개 읽음 감소 없음 |
| 결제 confirm/webhook 동시 | F-PAY / AC4,5,24 | 결제/생성/충전 한 번 |
| 마지막 토큰 동시 요청 | F-TOK / AC21,23 | 예약 한 건, 음수 없음 |
| 만료와 답변 확정 | F-TOK / AC36 | 한 전이만, 결과 한 건 |
| 환불과 충전/예약 경합 | F-REF / AC23,45~47 | 차단 및 정산 일치 |
| 복수 환불 일부 실패 | F-REF / AC47 | 성공 재실행 없음 |
| 교체 중 질문 | F-REP / AC26,43,44 | 버전 고정, 코드/지갑 유지 |
| 검색 격리 및 인용 오류 | F-GEN/BOT / AC14~17,31 | 타 고객 자료 없음, fallback |
| 알림 열람과 폴링 | F-NOT / AC27,57 | 실제 조회 ID만 확인 |
| 네트워크 전달 실패 | 응답 전달 실패 | 차감 유지, 동일 키 재차감 없음 |
| 게시판 권한·댓글 허용 | F-BRD / AC71~75 | 클라이언트 작성·수정·삭제 403, 비허용 글 댓글 409, 삭제 글 404, 본문 텍스트 처리 |

## 18. 미결정 사항 및 구현 차단 조건

| ID | 결정/검증 필요 | 제안 또는 안전한 임시 처리 |
|---|---|---|
| 강제 인계 | 강제 인계 장기 부재 판단 | 확정: 상담방 마지막 성공 업무 동작 이후 24시간 또는 계정 비활성, 사유 필수 |
| PG 승인 및 취소 검증 | PG 늦은 성공·취소 멱등키·부분 취소 | sandbox에서 승인 시각/최신 조회/취소 식별 검증. 미확정 차단 유지, 임의 실패 확정 금지 |
| AI 공급자 검증 | AI 공급자·모델·차원·비용 | 첫 주 비교 PoC 완료 → 답변 `claude-haiku-5-5`, 임베딩 `voyage-4`(1024차원 명시) 확정(#12). 운영 클라이언트 구현 완료(`ClaudeLlmClient`·`VoyageEmbeddingClient`) |
| 자동 테스트 판정 | 검색/자동 테스트 판정 | 확정·구현(#45): 기대 페이지 기반 검사(`AutoTestJudge`). 근거 임계값 0.25 적용(#193·#230) |
| 후보 설정 포인터 | 후보 설정 포인터 | 확정: production_jobs.candidate_setting_id 추가, 최신 후보/설정/테스트 일치 보장 |
| 질문 요청 중복 방지 | 질문 bot 범위 request_key UK 및 두 테이블 간 경합 | bot 잠금 아래 양쪽 조회, 동일 bot 키 충돌 시 중복 거절. 통계 1년 삭제 후 재호출 보장 기간 검토 |
| 복구 설정 | 복구 설정 | 1분/5분 주기, 100건 배치 초기값 승인. 제한 재시도 세부값은 검증 대상. 실제 PG/AI 한도 검증 |
| 법정 보존 및 삭제 | 법정 보존/삭제 | 법적 범위, 독립 tombstone 저장, 백업 복원 후 재삭제 절차 확정 전 P3 삭제 자동화 구현 보류; P1 서비스 이용 종료와 구분 |
| 문서 정합성 | 문서 상충 | STEP 10-1에서 API 및 개발 컨벤션의 해당 상충 문구 수정. 전체 실행 검증은 별도. |
| 테스트 결과 계약 | 테스트 결과 API/ERD | 확정: 필수 question_id 및 reason_code 추가, 기대 페이지 스냅샷 보존 |
| 업무 이력 키 | work_events.event_key 이벤트별 생성·중복 처리 | 동일 조작 재시도는 중복 이력 없음, 별개 재제출은 각각 기록. 쓰기 구현(#34·#37) 전 확정 |
| 업무 이력 조회 성능 | 기존 IX(job_id,id)로 createdAt DESC,id DESC 페이지 분할 | 스키마 변경 없이 실제 조회 쿼리 실행 계획 확인 |

### 후속 확정 계약 통합

- 탈퇴·재가입·법정 보존·백업 복원 삭제는 법적/기술 검증 전 구현 차단. 질문 키 보존 기간 및 PG 검증도 미완료.

C-01(AI 제공자, #12), C-04(EC2 사양, #23), C-10(근거 임계값 0.25, #193·#230), C-11(질문 재구성 실패 `ERROR`, RAG-D03), C-12(JWT, 보안정책 부록·#10 1차 구현)는 확정·적용. C-03(기술 버전)은 `build.gradle`·`package.json` 고정으로 사실상 확정. 나머지 C-02, C-05~C-09, C-13~C-16은 기존 미결정 유지. 실제 운영 전 법적 검토 필요.

## 19. 변경 이력

v0.8 (2026-12-02): 인터뷰 10개 A안 반영. 기존 v0.7 및 STEP 10~10-4 원문은 누적 이관 목록에 보존. 실제 코드 및 외부 연동 검증 미수행.

v2.2 (2026-12-15): 게시판 설계 추가 — 2장 계약 표에 board, 17장 테스트 행, 부록 C(모듈·처리 규칙·프론트·구현 순서), 15장 운영자 사이드 메뉴 5개. 공지 P0(12/18 이전 구현·시연 범위), 이벤트 P2. 같은 날 8장에 검색 인덱스 개선 설계(P2) 추가.

v2.1 (2026-12-14): 팀 제안 반영 — 6장에 #37·#38 신규 제작 주문 검증·호출 위치, 2장 계약 표에 `validatePayableQuote`(예정) 추가.

v2 (2026-12-14): dev 최신 코드 대조. 1장 실제 패키지 구조, 2장 실제 계약 표, 3·4·5·7·8·9·10·11·12·13장 구현 메모, 14장 구현 열, 15장 실제 프론트 폴더·화면 주소 표, 18장 C 항목 상태, 부록 JWT 1차 구현 차이, 부록 B(구현 클래스 현황) 추가. 제안 클래스는 지우지 않고 실제 이름을 덧붙임.

v1 (2026-12-08): 5장에 업무 카드 이력 조회 및 변경 알림(support↔application 경계, 커밋 후 WORK_CHANGED) 추가, 18장에 업무 이력 키·조회 성능 확인 항목 추가. 설계 문서 수정 제안 반영, dev 코드 대조. 18장 후속 확정 계약에 C-04 확정(#23) 반영.

## 부록. JWT·방문자 질문·충전 가격 처리

### JWT 발급·회전 및 연결 폐기

- OAuth 검증 후 내부 회원을 확인하고 인증 행 교체를 먼저 커밋한다. Access Token의 `sub`는 내부 회원 ID, `sid`는 인증 행의 세션 식별자를 나타낸다. HTTP 인증 및 STOMP CONNECT에서 JWT 검증 후 현재 계정과 인증 행의 `sid`·만료·폐기 상태를 확인한다.
- 갱신은 인증 행의 토큰 해시를 원자적으로 교체하고 커밋한 뒤 Access Token과 Refresh 쿠키를 발급한다. 같은 해시의 동시 사용은 한 건만 성공하며 실패 요청은 승자의 인증을 폐기하지 않는다. 프론트에서 동시에 발생한 갱신 요청은 하나로 합친다.
- 새 로그인·로그아웃·계정 접근 차단은 DB 커밋 후 해당 `sid`의 STOMP 연결을 닫는다. 연결은 `sid`로 추적하고 등록 직후 인증 상태를 다시 확인해 연결 등록과 폐기 사이의 경합을 방지한다. 연결 중 토큰 만료 시에도 닫고, 재연결 후 기존 누락 조회를 적용한다.
- **1차 구현(#10)과의 차이:** 갱신은 해시를 교체하지 않는 단순 갱신(같은 `sid`로 Access Token만 새로 발급), 로그아웃은 Refresh 쿠키만 만료, STOMP 연결 추적·강제 종료 없음. 새 로그인 시 `sid` 교체로 이전 Access Token은 다음 요청부터 401이 된다(이전 기기 즉시 무효화는 동작). 회전·재사용 감지·로그아웃 DB 폐기·STOMP 종료는 P1 #66.

### 방문자 질문 재구성 및 근거 검증

- 유효한 이전 문답이 있는 경우 독립 검색 질문으로 재구성한다(RAG-D04). 재구성 실패 시 원래 질문으로 검색을 진행하지 않고 기존 `ERROR` 결과를 사용한다(RAG-D03). 기존 정산 TX에서 결과 기록과 예약 반환을 함께 처리하고 서비스 토큰은 차감하지 않는다. 재구성 품질·비용·지연은 구현 단계에서 검증한다.
- 기존 검색 점수 사전 판정 및 평가 기반 임계값을 적용한 뒤, 생성 답변 내용이 현재 검색 청크로 뒷받침되는지 검증한다(RAG-D01). 지지 근거가 부족하면 기존 `FALLBACK` 흐름을 사용한다. 검증 구현과 임계값 수치는 평가를 거쳐 정한다.

### 충전 상품 가격 적용

토큰 충전 상품 가격은 서버 설정에서 읽고 신규 주문을 생성할 때 기존 주문 금액·통화·수량 스냅샷에 고정한다(PAY-D08). 가격 변경 이후에도 기존 주문의 승인·대조·환불에는 해당 주문 및 결제에 저장된 금액을 사용한다. 판매가는 AI 비용 검증 후 결정한다.

[JWT API 계약](api.md#부록-jwt-인증-api-계약) · [JWT 데이터 계약](./erd.md#부록-jwt-인증-데이터-계약)

---

## 부록 B. 구현 클래스 현황 (2026-12-14 dev 기준)

> 패키지 기준 `com.ragdesk.platform`. 엔티티·DTO·repository는 모듈별로 이름만 적는다. 테스트: `src/test` Java 148개 파일·`@Test` 703개 + `@ParameterizedTest` 12개(Testcontainers MySQL 8.4), 검색 평가 `knowledge/eval`(환경 변수 `RUN_SEARCH_EVAL=true`일 때만, 실제 API는 `RUN_SEARCH_EVAL_REAL=true` 추가).

| 모듈 | 컨트롤러 | 서비스·구성 요소 | 엔티티 |
|---|---|---|---|
| account | `AuthController`(refresh·logout), `MeController` | `AccountService`/`AccountServiceImpl`, `ProfileService`, `auth/*`(3장 표) | `Member`, `MemberStatus`, `Workspace`, `MemberAuthSession` |
| application | `ProductionJobController`, `SubmissionFileController` | `ProductionJobService`, `ProductionJobQueryService`, `SubmissionFacade`, `SubmissionTx`, `SubmissionPdfValidator`, `SubmissionQueryService`, `LocalSubmissionDownloadLinks`(local·test), `ProductionJobGenerationService`, `ProductionJobTestQueryService`, `JobTransitionPolicy`, `WorkEventQueryService`, `DefaultSubmissionSourceService`, `DefaultSubmissionQuestionEditService` | `ProductionJob`, `ProductionJobStatus`(18개), `Submission`, `WorkEvent`, `Quote`(빈 클래스) |
| chatbot | `BotController`, `widget/WidgetFrameController`, `widget/WidgetSessionController` | `ChatbotService`/`ChatbotServiceImpl`, `BotManagementService`, `OriginNormalizer`, `widget/{WidgetSessionService, WidgetTokenService(⊃WidgetTokenVerifier), InMemoryWidgetRateLimiter(⊃WidgetRateLimiter), WidgetFramePage, WidgetProperties, WidgetLocalAssetsConfig}` | `Bot`, `BotLifecycle`, `BotSetting`, `BotOrigin` |
| knowledge | `GenerationRunController`, `TestRunController`, `TestQuestionController` | 생성: `GenerationService`/`Impl`, `GenerationTx`, `GenerationWorker`, `GenerationDispatcher`, `GenerationRecovery`, `GenerationSchedulingConfig` / 추출·청킹·임베딩: `pdf/{PdfTextExtractor, PdfBoxTextExtractor, PageText, PdfExtractionException}`, `chunk/{Chunker, ChunkDraft, ChunkProperties}`, `ChunkEmbeddingService`, `embedding/EmbeddingCodec` / 검색·답변: `DenseRetriever`, `SparseRetriever`, `HybridRetriever`, `SearchHit`, `PromptBuilder`, `CitationValidator`, `RagAnswerService` / 테스트: `AutoTestService`, `AutoTestTx`, `AutoTestJudge`, `AutoTestDispatcher`, `AutoTestRecovery`, `TestRunQueryService`, `TestQuestionService`/`Impl` | `KnowledgeVersion`, `GenerationRun`, `Chunk`, `TestQuestion`, `TestRun`, `TestResult` + 상태 enum |
| token | `TokenProductController`, `TokenWalletController` | `TokenGrantService`/`Impl`, `TokenReservationService`/`Impl`, `ExpiredReservationRecovery`, `TokenRecoverySchedulingConfig`, `TokenWalletQueryService`, `TokenProductCatalog`, `TokenProductProperties` | `TokenWallet`, `TokenLot`, `TokenReservation`, `TokenLedger` + 종류 enum |
| support | `SupportRoomController`, `websocket/ChatMessageStompController` | `SupportRoomService`, `ChatMessageService`, `RoomAssignmentService`/`DefaultRoomAssignmentService`, `WorkEventSignalService`, `websocket/{StompAccessInterceptor, ChatSendRateLimiter, WorkEventSignalPublisher}`, `config/SupportWebSocketConfig` | `SupportRoom`, `SupportMessage`, `SupportAssignment`, `SupportRoomType`, `SupportRoomStatus` |
| notification | `NotificationController` | `NotificationService`/`Impl`, `NotificationQueryService`, `NotificationType`, `NotificationTarget(Type)` | `Notification` |
| payment | — | `service/ProductionPaymentQueryService` | `PaymentOrder`, `Payment`, `PgEvent`(빈 클래스) |
| payment/refund | `RefundRequestController` | `RefundRequestService`, `RefundReviewService`, `RefundLockSupport`, `RefundViewAssembler` | `RefundRequest`, `RefundItem`, `RefundAttempt` + 상태 enum |
| statistics | `AdminDashboardController` | `AdminDashboardQueryService`, `dto/PendingCard` | `QuestionOutcome`(빈 클래스) |
| global | `HealthController` | 1장 트리 참조 | — |

### B.1 설정 키 (application*.yml)

| 키 | 값 | 쓰는 곳 |
|---|---|---|
| `spring.profiles.default` | `local` | 운영은 반드시 `SPRING_PROFILES_ACTIVE=prod` |
| `spring.servlet.multipart` | 20MB / 요청 25MB | PDF 제출 |
| `app.auth.*` | `jwt-secret`(=`JWT_SECRET`), `jwt-issuer: ragdesk`, `access-token-ttl: 30m`, `refresh-absolute-ttl: 7d`, `cookie-secure: true` | `AuthProperties` |
| `app.widget.*` | `token-secret`(JWT_SECRET 공유 후 용도별 파생), `token-ttl: 10m`, `base-url`(local `http://localhost:8080`, prod `${WIDGET_BASE_URL:https://mybot-studio.duckdns.org}`), `local-assets-dir`(선택) | `WidgetProperties`, `BotManagementService` |
| `app.token.products` | `TOKEN_500`: 500개·10,000원, `TOKEN_100`: 100개·3,000원, `TOKEN_1000`: 1,000개·18,000원 | `TokenProductCatalog` |
| `app.generation.scheduler.enabled` · `app.token.recovery.enabled` | 기본 true (테스트에서 끔) | 스케줄러 |
| `rag.chunk` | `size: 800`, `overlap: 100` | `ChunkProperties`, 지식 버전 `chunk_config` |
| 환경 변수 (코드에서 직접) | `ANTHROPIC_API_KEY`, `VOYAGE_API_KEY`, `AWS_REGION`, `S3_BUCKET` | `prod` 빈 (AI 키는 없어도 기동하고 호출 때 실패 / S3는 리전·버킷이 없으면 기동 실패) |

## 부록 C. 게시판 설계 (2026-12-15)

**관련 문서** · [PRD · 3.12 게시판](./prd.md#312-게시판-공지-p0-이벤트-p2) · [기능명세서 · 2.15 게시판](./functional-spec.md#215-게시판) · [업무 규칙 · 2.17 게시판](./business-rules.md#217-게시판) · [API 명세서 · 부록 C. 게시판 API](./api.md#부록-c-게시판-api-설계-2026-12-15) · [ERD · 4.35 게시판 설계](./erd.md#435-게시판-설계) · [화면설계서](./screens.md) C18·O16·O17

> 구현 전 설계다. 공지는 P0로 12/18 이전 구현·시연 범위, 이벤트는 P2이다. 구현이 끝나면 부록 B 클래스 현황과 15장 화면 주소 표에 옮긴다.

### C.1 백엔드 모듈

새 모듈 `com.ragdesk.platform.board`를 만든다. 다른 모듈은 이 모듈을 부르지 않고(컨트롤러만 외부에 노출), 이 모듈은 `account` 계약만 쓴다.

| 구분 | 이름(안) | 책임 |
|---|---|---|
| controller | `BoardPostController` (API-10-01·02), `AdminBoardPostController` (10-03~05), `BoardCommentController` (10-06~08) | 요청 검증·DTO 변환만, 로그인 정보는 `LoginUser`로 받는다 |
| service | `BoardPostService`, `BoardCommentService` | 권한 확인·상태 규칙·소프트 삭제·댓글 허용 확인 (`@Transactional`) |
| entity | `BoardPost`, `BoardComment`, `BoardPostCategory`(`NOTICE`·`EVENT`), `BoardPostStatus`, `BoardCommentStatus` | ERD 4.35와 같은 컬럼 |
| repository | `BoardPostRepository`, `BoardCommentRepository` | 목록은 커서(id 내림차순) 쿼리, 댓글 수는 한 번의 그룹 쿼리 |
| error | `BoardErrorCode` | `COMMENTS_DISABLED`(409) |

- 운영자 확인은 `AccountService.requireActiveAdmin`, 로그인 사용자 확인은 `requireActiveMember`를 쓴다. 작성자 ID는 로그인 정보에서만 정한다.
- 필수 정보 미완료 회원은 기존 인증 규칙이 `PROFILE_REQUIRED`로 막는다.
- 게시판 경로는 관리 체인(JWT, `csrf.spa()`)에 속한다. 위젯 체인(`/widget/**`)에는 열지 않는다.

### C.2 처리 규칙

| 항목 | 설계 |
|---|---|
| 글 삭제·댓글 삭제 | 상태를 `DELETED`로 바꾸고 `deleted_at`을 기록한다. 삭제된 글은 목록·상세·댓글 목록에서 모두 404로 취급한다 |
| 댓글 작성 | 글이 게시 상태이고 `comments_enabled`일 때만 저장한다. 작성 중 운영자가 비허용으로 바꾸는 경합은 락 없이 허용하며 그때 저장된 댓글 한 건은 남을 수 있다 |
| 댓글 연속 작성 제한 | 회원별 분당 5건(안). 기존 `ChatSendRateLimiter`·`InMemoryWidgetRateLimiter`와 같은 서버 메모리 방식이며 서버 1대 전제 |
| 본문 처리 | 일반 텍스트로 저장하고 화면은 React가 이스케이프해 표시한다(HTML 렌더링 금지). 길이는 서버에서 검증한다 |
| 목록 | `category`·`status='PUBLISHED'`·`id` 커서 조건과 ERD 4.35의 인덱스를 쓴다 |
| 알림 | 공지 등록 시 사이트 알림은 만들지 않는다(1차 범위 밖). 만들게 되면 `NotificationService.recordOnce` 계약을 쓴다 |
| P2 이벤트 보상 | 토큰 지급은 `TokenGrantService` 계약을 통해서만 한다. 게시판 테이블이 원장을 직접 바꾸지 않는다 |

### C.3 프론트엔드

| 화면 | 주소(안) | 비고 |
|---|---|---|
| C18 공지 | `/app/notices`, `/app/notices/:postId` | 클라이언트 레이아웃, 사이드 메뉴 "공지". 목록과 상세·댓글 |
| O16 공지 | `/admin/notices`, `/admin/notices/:postId` | 운영자 사이드 메뉴 "공지"(5번째). 수정·삭제·댓글 삭제 버튼 |
| O17 공지 작성·수정 | `/admin/notices/new`, `/admin/notices/:postId/edit` | O16 내부 화면, 메뉴에는 없음 |

- 폴더(안): `features/board/{boardApi.ts,types.ts,commentFormat.ts}`, `pages/client/C18NoticePage.tsx`, `pages/admin/{O16NoticePage,O17NoticeEditPage}.tsx`. `features` 목록에 `board`를 추가한다.
- `boardApi`는 API-10-01~08을 감싸고 `apiClient`의 공통 오류 처리(401 refresh, 409 재조회)를 쓴다.
- 버튼 숨김은 UX일 뿐이며 권한은 서버가 검증한다.

### C.4 구현 순서(권장)

1. 마이그레이션(새 Flyway 버전)으로 `board_posts`·`board_comments` 생성, 엔티티·리포지토리
2. 공지 조회(API-10-01·02)와 운영자 작성·수정·삭제(10-03~05)
3. 댓글(10-06~08)과 댓글 허용 설정, 연속 작성 제한
4. C18·O16·O17 화면, 사이드 메뉴 연결
5. 테스트: 권한(403), 댓글 비허용(409), 삭제 글(404), 목록 커서
