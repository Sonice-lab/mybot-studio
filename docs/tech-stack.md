# 기술 스택: 고객사별 맞춤 RAG 챗봇 판매·운영 플랫폼

| 항목 | 내용 |
|---|---|
| 문서 역할 | **어떻게 만드는가** (기술, 구현 방식, 인프라) |
| 짝 문서 | `docs/prd.md` — **무엇을 만드는가** (기능, 인수 기준, 범위) |
| 작성일 | 2026-12-01 / 개정 v2 2026-12-14 (dev 코드·설정 대조) / 2026-12-15 검색 인덱스 개선 설계 메모 / 개정 v3 2026-12-27 (dev 최신 구현 대조) |
| 원칙 | 팀이 배운 스택으로 할 수 있는 부분은 **직접 구현**하고, 외부 라이브러리·서비스는 꼭 필요한 곳에만 씁니다 |

> 기능을 바꿀 때는 `prd.md`를, 기술을 바꿀 때는 이 문서를 먼저 고칩니다. 이 문서의 `AC-n`은 `prd.md`의 인수 기준 번호입니다.

---

## 1. 한눈에 보기

**관련 문서** · [PRD · 7. 기술 스택 및 개발 일정](./prd.md#7-기술-스택-및-개발-일정) · [시스템 아키텍처 · 3. 기술 스택](./architecture.md#3-기술-스택)

| 영역 | 기술 |
|---|---|
| 프론트엔드 | React 19.3 (Vite 8.4, TypeScript 6.0), React Router 8.5, Recharts 3.11, `@stomp/stompjs` 7.5, `@portone/browser-sdk` 0.2, Node 26 |
| 백엔드 | Java 21, Spring Boot 4.1.3, Spring Data JPA, Spring Security (JWT + 구글 OAuth), Gradle 9.9.3 |
| DB | 로컬 **MySQL 8.4 (Docker)** / 테스트 **MySQL 8.4 (Testcontainers)** / 배포 **RDS MySQL 8.4** |
| 파일 저장 | **AWS S3** (PDF 원본). DB에는 **S3 키(주소값)만** 저장 |
| 배포 | AWS EC2 1대 (Docker Compose: Nginx + app), HTTPS (Let's Encrypt), 리전 시드니(ap-southeast-2) |
| CI/CD | GitHub Actions (PR마다 빌드·테스트 / `v*` 태그 푸시 시 이미지 빌드·배포, 수동 실행은 GHCR의 기존 이미지 태그를 재배포) |
| 협업 | GitHub Projects(칸반), 이슈, PR, Discussions(업무일지), Wiki |

### 확정된 기술 결정

| # | 결정 | 내용 |
|---|---|---|
| 1 | 화면 | Mustache 대신 **React** |
| 2 | DB 버전 | MySQL 8.0(2026년 4월 지원 종료) 대신 **8.4 LTS** |
| 3 | 개발 DB | 로컬·테스트 모두 **MySQL 8.4** (Docker Compose, Testcontainers). H2는 쓰지 않음 (§11-7) |
| 4 | 인프라 | **EC2 + RDS + S3** |
| 5 | 파일 처리 | **base64를 쓰지 않음**. PDF 원본은 S3에, DB에는 S3 키만 저장 |
| 6 | 위젯 방문자 식별 | 쿠키 대신 **위젯 토큰**(요청 헤더) |
| 7 | CSRF | **결정·구현(#10):** Access Token은 메모리 + `Authorization` 헤더, Refresh Token만 HttpOnly 쿠키 → 쿠키를 쓰는 갱신·로그아웃과 그 밖의 상태 변경 요청에 `csrf.spa()` 적용(`XSRF-TOKEN` 쿠키 → `X-XSRF-TOKEN` 헤더). 웹훅·위젯 API는 제외 |
| 8 | 실시간 채팅 | 제작 문의 채팅은 **STOMP**로 구현 (기본 버전으로 미루지 않음) |
| 9 | 배포 시점 | **첫 주에 도메인·HTTPS 배포를 먼저 열어 둠** (PG 웹훅 수신용) |
| 10 | 인증 | Spring Security + **JWT + 구글 OAuth**. **결정·구현(#10):** Access 30분(메모리), Refresh 절대 7일(쿠키 `rd_refresh`, DB 해시), HS256 (§3.3, 보안정책 부록) |
| 11 | 알림 | 메일(SMTP)을 쓰지 않고 **사이트 알림**만 사용 (PRD §3.10, §11-8) |

> 2026-12-01 외부 피드백 검토 결과와 2026-12-02 결정 변경, 2026-12-14 구현 대조 결과는 §11에 기록했습니다.

---

## 2. 시스템 구성

```text
[클라이언트·운영자 브라우저]        [고객사 사이트 + 위젯 iframe]
              │                                │
              └────────── HTTPS ───────────────┘
                              │
        ┌──────────── EC2 (Docker Compose) ────────────┐
        │  Nginx ── React 정적 파일                      │
        │    ├──── /api 프록시 ──┐                      │
        │    └──── /ws 프록시 ───┴── Spring Boot app    │
        └──────────────────────────────────────────────┘
                 │                        │
        RDS MySQL 8.4 (비공개)      S3 버킷 (비공개, IAM 역할로 접근)
                 │
        외부 API: Claude(답변)·Voyage AI(임베딩), 포트원 V2(결제), 구글 OAuth(로그인)
```

| 구성 요소 | 설정 |
|---|---|
| Nginx | React 정적 파일과 `/api`·`/ws` 프록시를 **같은 도메인**에서 처리 → CORS 설정 없이 API 호출 |
| RDS | 퍼블릭 접근 끔. 보안 그룹은 **EC2에서 오는 3306 포트만** 허용 |
| S3 | 퍼블릭 액세스 차단. 앱은 **EC2 IAM 역할(인스턴스 프로파일)**로 접근 (액세스 키를 쓰지 않음) |
| EC2 | **t4g.small (2GiB)**, Java 앱 + Nginx + 메모리에 올린 임베딩. `JAVA_OPTS=-Xmx1g -XX:+ExitOnOutOfMemoryError` + 스왑 2GB |

---

## 3. 백엔드

### 3.1 기본 구성

| 항목 | 기술 | 비고 |
|---|---|---|
| 언어·프레임워크 | Java 21, Spring Boot 4.1.3 | Boot 4는 Jackson 3(`tools.jackson`)·Spring Framework 7 기반이라 Boot 3 예제가 그대로 동작하지 않을 수 있음. 의존성 관리 플러그인 1.1.7 |
| 빌드 | Gradle 9.9.3 (래퍼) | Java 21 toolchain 고정. 실행 jar 이름 `app.jar` 고정, plain jar 끔 |
| ORM | Spring Data JPA | 비관적 락 `@Lock(PESSIMISTIC_WRITE)` |
| 인증·권한 | Spring Security + OAuth2 Client(구글) + OAuth2 Resource Server(JWT 검증) | Access HS256 30분 / Refresh 7일. 운영자도 구글 로그인만(issuer+sub 사전 등록) — 비밀번호 로그인·BCrypt는 쓰지 않음 |
| 검증 | spring-boot-starter-validation | 공통 응답 형식, 전역 예외 처리 |
| 스키마 관리 | Flyway | FULLTEXT ngram 인덱스는 JPA 어노테이션으로 만들 수 없어 SQL로 관리 |
| HTTP 클라이언트 | `RestClient` (Spring 기본) + `JdkClientHttpRequestFactory` | AI API(구현: 연결·읽기 30초), 포트원 API(구현: 연결 5초·읽기 60초) |
| 실시간 채팅 | spring-boot-starter-websocket (STOMP) | 제작 문의 채팅 |
| 운영 | spring-boot-starter-actuator | 헬스체크 |
| PDF 파싱 | Apache PDFBox 3.0.8 | 텍스트 추출은 직접 구현할 수 없어 라이브러리 사용 |
| 파일 저장 | AWS SDK for Java v2 (S3) 2.59.16 (BOM) | `FileStorage` 인터페이스 뒤에 둠 |
| 시간 | `java.time.Clock` 빈 | 만료·주기 작업을 테스트에서 고정 시각으로 검증 |
| 선택 | Lombok (사용 중) | springdoc-openapi(Swagger UI)는 **도입하지 않음** — API 계약은 `docs/api.md` |

### 3.2 기능별 구현 방식

| 기능 | 구현 방식 | 직접 구현 범위 | 관련 AC |
|---|---|---|---|
| PDF 업로드·검사 | multipart + PDFBox | 크기, `%PDF` 시그니처, 쪽수, 텍스트 추출 가능 여부 | AC-1 |
| 조항 파싱·청크 나누기 | 직접 구현 | 정규식("제N장/제N조", 번호 제목, Q./A.), 제목 경로, 원본 페이지 | AC-6 |
| dense 검색 | 직접 구현 | 챗봇 버전 하나의 임베딩을 메모리에 올려 Java로 코사인 유사도 계산. 캐시 키는 `knowledgeVersionId` → 활성 버전이 바뀌면 자동으로 새 캐시를 씀 | AC-13, 15, 26 |
| sparse 검색 | MySQL FULLTEXT (ngram) | `MATCH ... AGAINST` 네이티브 쿼리. 구현: `SparseRetriever` 클래스(인터페이스 없음) | AC-15 |
| 하이브리드 검색 | 직접 구현 | RRF(k=60, 1:1), 근거 임계값 dense 최고 코사인 0.25(C-10, #193·#230), 인용 ID 검증. 구현: `HybridRetriever`·`CitationValidator`·`RagAnswerService` | AC-14, 17 |
| AI 모델 호출 | 직접 구현 | `LlmClient`·`EmbeddingClient` 인터페이스 + Real(`ClaudeLlmClient`·`VoyageEmbeddingClient`, `prod`)/Fake(`local`·`test`). 임베딩은 문서용 `embedDocuments`·질문용 `embedQuery`로 나눔 (Voyage `input_type`, 1024차원, 요청당 128개·10만 자로 나눠 호출) | AC-8, 16 |
| 생성 작업 | 전용 `ThreadPoolTaskExecutor` (`@Async` 아님) | 커밋 후 이벤트(`@TransactionalEventListener` AFTER_COMMIT)로 실행기에 맡김, 1분마다 QUEUED 재확인(`@Scheduled`), 서버 재시작 시 멈춘 실행을 "생성 실패"로 변경(`GenerationRecovery`). 생성 2스레드·대기 100, 재테스트 1스레드·대기 20 | AC-11 |
| 토큰 예약·차감·환불 | JPA 비관적 락 | 지갑 → 충전 건 순서로 락, 외부 호출은 트랜잭션 밖 | AC-21, 23 |
| 주기 작업 | `@Scheduled` | 예약 회수(1분, 구현), 생성 QUEUED 재확인(1분, 구현), 견적 만료(1분, 구현), 환불 실행(10초, 구현), 환불 대조(5분, 구현). 결제 미확정 주문 대조는 없음(#75) | AC-3, 36 |
| 결제 | 포트원 V2 REST API | 서버 결제 조회 검증, 웹훅 서명(HMAC) 검증, PG 결제 ID 유일 제약. `PaymentGateway` 인터페이스 뒤에 둠 (구현: `PortOnePaymentGateway`(`prod`)·`FakePaymentGateway`(`local`·`test`)). 결제창은 프론트 `@portone/browser-sdk` | AC-4, 5, 24 |
| 사이트 알림 | DB 저장 + 폴링 | 별도 기술 없이 구현. 같은 알림 중복 생성 방지. 메일은 보내지 않음 | AC-2, 27 |
| 채팅 권한 | `ChannelInterceptor` (`StompAccessInterceptor`) | HTTP·STOMP 모두에서 다른 회사 문의방 차단. 채팅 송신 회원당 분당 20회(`ChatSendRateLimiter`) | AC-28 |
| 요청 제한 | `ConcurrentHashMap` 1분 고정 창 (`InMemoryWidgetRateLimiter`, 서비스에서 직접 호출 — `HandlerInterceptor` 아님) | 위젯 토큰당 분당 10회, IP당 분당 30회, 질문 500자. **위젯 토큰 발급 요청에도 IP 제한(분당 10회, 구현)** | AC-33 |
| 위젯 도메인 제한 | 응답 헤더 직접 설정 | 챗봇별 `Content-Security-Policy: frame-ancestors` | AC-12 |
| 대시보드 | JPQL / 네이티브 SQL | `GROUP BY` 집계, 원장 합계와 일치 테스트 | AC-29, 30 |
| 요청 추적 | MDC 필터 (`RequestIdFilter`) | 요청마다 서버가 새 ID를 만들어 로그와 `X-Request-Id` 응답 헤더·오류 응답 `requestId`에 기록 | — |

### 3.3 보안

**관련 문서** · [보안 정책 · 4. JWT 인증 및 HTTP 보안](./security-policy.md#4-jwt-인증-및-http-보안) · [시스템 아키텍처 · 5. 인증 및 보안 구조](./architecture.md#5-인증-및-보안-구조) · [개발 컨벤션 · 12. 보안 및 배포 규칙](./conventions.md#12-보안-및-배포-규칙)

| 항목 | 방식 |
|---|---|
| 로그인 | 구글 OAuth 로그인 후 서버가 JWT 발급 (클라이언트·운영자 공통). 운영자는 팀장이 issuer+sub로 DB에 사전 등록(배포 가이드 7-1). 이메일·비밀번호 로그인 없음 |
| 권한 | 역할(클라이언트/운영자) 검사 + 워크스페이스 소유자 검사 |
| JWT 보관 | **결정·구현:** Access Token은 브라우저 메모리(`tokenStore`) + `Authorization: Bearer`. Refresh Token은 쿠키 `rd_refresh`(HttpOnly·Secure·SameSite=Strict·Path `/api/v1/auth`), DB에는 SHA-256 해시만. 로그인 성공 리다이렉트에 토큰을 싣지 않고 프론트가 `/auth/refresh`로 받음 |
| CSRF | `csrf.spa()`: 쿠키 `XSRF-TOKEN` → React(`apiClient`)가 `X-XSRF-TOKEN` 헤더로 전송. 실패는 403 `FORBIDDEN` |
| CSRF 예외 | 결제 웹훅(서명으로 검증), 위젯 API(위젯 토큰 사용) |
| 위젯 방문자 식별 | 위젯이 열릴 때 서버가 **짧은 수명의 위젯 토큰** 발급 → 요청 헤더로 전송. iframe은 서드파티 쿠키가 막히므로 쿠키를 쓰지 않음 |
| 위젯 토큰의 한계 | 토큰은 누구나 새로 받을 수 있어, 토큰당 제한은 새 토큰으로 우회됩니다. **실질적인 방어는 IP 제한**이며, 토큰 발급 요청에도 IP 제한을 겁니다. 외부인이 클라이언트 토큰을 소진시키는 위험은 IP 제한으로 줄이고, 완전히 막지는 못한다는 점을 한계로 기록합니다 |
| 공개 챗봇 ID | 위젯 조회·질문에만 사용. 관리 API는 로그인(JWT) 필수 (AC-18) |
| 비밀값 (CI/CD) | GitHub Secrets: `EC2_HOST`, `EC2_SSH_KEY`. GitHub Actions는 `GITHUB_TOKEN`으로 GHCR에 로그인해 이미지를 푸시함. EC2가 로그인 없이 이미지를 받으려면 GHCR 패키지가 공개 상태여야 함 (공개로 설정함, [배포 가이드](./deploy.md) 4장) |
| 비밀값 (운영) | EC2의 `.env` (권한 600, 커밋 금지): `ANTHROPIC_API_KEY`·`VOYAGE_API_KEY`, 구글 OAuth 시크릿, `JWT_SECRET`(32바이트 이상, 위젯 토큰 키도 여기서 파생), RDS 비밀번호. 포트원 `PORTONE_STORE_ID`·`PORTONE_API_SECRET`·`PORTONE_WEBHOOK_SECRET`·`PORTONE_CHANNEL_KEY` |
| 저장소 | `.env.example`(키 이름만) 커밋 |
| 로그 마스킹 | 비밀번호, 결제 키, 위젯 토큰, JWT·OAuth 토큰을 로그에 남기지 않음 |

### 3.4 쓰지 않는 기술

| 쓰지 않는 기술 | 대신 쓰는 것 | 이유 |
|---|---|---|
| Spring AI, LangChain4j | `RestClient` + 인터페이스 | 모델 호출·대체 처리를 직접 구현해 보여 줌 |
| 벡터 DB (pgvector, Pinecone 등) | Java 코사인 계산 | 챗봇 하나의 자료가 100쪽 이하로 작음 |
| Elasticsearch | MySQL FULLTEXT ngram | 인프라 추가 없이 한국어 검색 가능 |
| Redis | 메모리 카운터 | 서버 1대라 공유 저장소가 필요 없음 |
| 메시지 큐 | 스레드 풀 | 서버 1대, 작업량이 적음 |
| 분산 락 (ShedLock 등) | `@Scheduled` | 서버 1대 |

---

## 4. 데이터베이스

**관련 문서** · [ERD · 10. Flyway 및 마이그레이션](./erd.md#10-flyway-및-마이그레이션) · [개발 컨벤션 · 7. DB 및 개발 환경](./conventions.md#7-db-및-개발-환경)

### 4.1 환경별 DB

| 용도 | DB | 프로파일 |
|---|---|---|
| 로컬 개발 | Docker `mysql:8.4` (`infra/docker-compose.yml`, `127.0.0.1:3307`, DB `teamdb`/`team`) + 개발용 시드 `db/seed/local` | `local` (기본 프로파일) |
| 테스트 (로컬·CI) | Testcontainers `mysql:8.4` | `test` |
| 배포 | RDS MySQL 8.4 | `prod` |

### 4.2 MySQL 동작에 기대는 기능

FULLTEXT(`MATCH ... AGAINST`)와 비관적 락은 MySQL 동작에 기댑니다. 로컬·테스트 모두 MySQL 8.4라 그대로 확인할 수 있고, 아래 기능은 Testcontainers 테스트로 반드시 검증합니다.

| 기능 | 관련 AC |
|---|---|
| 하이브리드 검색 | AC-13, 14, 15 |
| 토큰 예약 동시성 | AC-21, 23 |
| 결제 콜백·웹훅 중복 처리 | AC-5, 24 |

- Flyway SQL은 `db/migration` 한 곳에 두고 MySQL 문법으로 씁니다. FULLTEXT 인덱스도 같은 곳에 둡니다.

### 4.2.1 "내 PC에선 됐는데"를 막는 규칙

로컬·테스트·배포가 모두 MySQL 8.4라 DB 종류 차이는 없습니다(§11-7). 남은 차이(설정·데이터·실행 환경)는 아래 규칙으로 막습니다.

| 규칙 | 내용 |
|---|---|
| CI가 기준 | PR마다 Testcontainers MySQL 8.4 테스트를 돌립니다. 로컬에서 통과해도 CI가 실패하면 머지하지 않습니다 |
| 검색·토큰·결제 | 이 코드를 고친 PR은 Testcontainers 테스트를 추가·실행하고, 실행 결과를 PR에 적습니다 |
| 같은 버전 | 로컬 Docker, Testcontainers, RDS 모두 `mysql:8.4` 같은 태그를 씁니다 |
| 마이그레이션 | Flyway SQL은 `db/migration` 한 곳에 두고, 로컬 MySQL에서 먼저 실행해 본 뒤 PR을 올립니다 |

### 4.3 공통 설정

| 항목 | 설정 | 이유 |
|---|---|---|
| 문자셋 | `utf8mb4` / `utf8mb4_0900_ai_ci` | 한국어·이모지, FULLTEXT 결과 일관성 |
| ngram | `ngram_token_size` 기본값 2 유지 | 한국어 2글자 단위 검색 |
| 시간 저장 | DB에는 UTC로 저장 | RDS 기본 시간대가 UTC |
| 시간 계산 | JVM 기본 시간대 `Asia/Seoul`(`RagdeskApplication`에서 지정), 현재 시각은 UTC `Clock` 빈(`ClockConfig`)에서, JPA는 `hibernate.jdbc.time_zone=UTC`. 일별 집계는 KST 기준 | 견적 7일 만료, 일별 사용량 30일이 한국 날짜와 맞도록 |

### 4.4 RDS

| 항목 | 내용 |
|---|---|
| 엔진 | MySQL 8.4, 단일 AZ, 가장 작은 인스턴스부터 시작 |
| 파라미터 그룹 | 문자셋·ngram 설정 확인 |
| 백업 | RDS 자동 백업 (특정 시점 복구 포함) |
| 접근 | 퍼블릭 접근 끔, EC2 보안 그룹에서 오는 연결만 허용 |
| 로컬 개발 | 로컬에서 RDS에 직접 붙지 않음 |

---

## 5. 파일 저장 (S3)과 base64 미사용 설계

**관련 문서** · [시스템 아키텍처 · 7.1 파일 및 검색 구성](./architecture.md#71-파일-및-검색-구성) · [상세설계서 · 8. 검색 및 답변 생성 알고리즘](./detailed-design.md#8-검색-및-답변-생성-알고리즘)

### 5.1 원칙

- **S3에는 PDF 파일 자체**를 바이너리로 저장합니다.
- **DB에는 그 파일의 주소(S3 키)와 정보만** 저장합니다.
- 업로드부터 AI 호출까지 **어느 단계에서도 base64를 쓰지 않습니다.**

### 5.2 업로드·추출 흐름

```text
① 브라우저 → 서버: multipart/form-data (바이너리 그대로)
② 서버: 크기(20MB) · 시그니처(%PDF) · 쪽수(100) · 텍스트 추출 가능 여부 검사
③ 통과하면 S3에 저장 → DB에는 S3 키와 파일 정보만 기록
④ 생성 작업: S3에서 스트림으로 읽기 → PDFBox로 페이지별 추출 → 청크를 DB에 저장
⑤ 답변 생성: 근거 청크 텍스트만 AI API로 전송
⑥ 원본 다운로드: 서버가 짧은 만료 시간의 Presigned GET URL 발급
```

### 5.3 단계별 base64 사용 여부

| 단계 | 데이터 | base64 | 실제 형식 | 이유 |
|---|---|:---:|---|---|
| ① 브라우저 → 서버 업로드 | PDF 원본 | ❌ | `multipart/form-data` 바이너리 | base64로 바꾸면 크기가 약 33% 늘어남 (20MB → 약 27MB) |
| ② 서버 검사 | PDF 원본 | ❌ | 바이트 스트림 | `%PDF` 시그니처는 앞 4바이트를 그대로 읽어 확인 |
| ③ 서버 → S3 저장 | PDF 원본 | ❌ | 바이너리 객체 (`application/pdf`) | S3는 파일을 그대로 저장 |
| ③ DB 기록 | 파일 정보 | ❌ | S3 키, 파일명, 크기, 쪽수, SHA-256 해시 | 파일 내용 없이 위치와 정보만 저장 |
| ④ S3 → 생성 작업 | PDF 원본 | ❌ | 스트림을 PDFBox에 전달 | 변환 없이 바로 파싱 |
| ④ 청크 저장 | 추출한 텍스트 | ❌ | DB `TEXT` (평문) | FULLTEXT 검색은 평문이어야 동작 |
| ④ 임베딩 저장 | 벡터 (float 배열) | ❌ | DB `BLOB` (바이트) | 문자열보다 작고 다시 읽을 때 빠름 |
| ⑤ 서버 → AI API | 청크 텍스트 | ❌ | JSON 안의 평문 | PDF를 첨부하지 않고 근거 텍스트만 보냄 |
| ⑥ 원본 다운로드 | PDF 원본 | ❌ | Presigned GET URL | 브라우저가 S3에서 직접 받음 |

### 5.4 저장 방식 비교

| 저장 위치 | base64로 전체 저장 (미채택) | 주소값만 저장 (채택) |
|---|---|---|
| DB | PDF 전체를 base64 문자열로 저장 (약 27MB) | S3 키 한 줄 (약 100바이트) |
| S3 | 사용 안 함 | PDF 원본 바이너리 (20MB) |

### 5.5 DB에 저장하는 주소값

| 저장값 예시 | 권장 | 이유 |
|---|:---:|---|
| `submissions/<UUID>.pdf` (S3 키, 실제 구현 형식) | ✅ | 버킷이나 리전이 바뀌어도 DB를 고칠 필요가 없음. 파일명·경로 조작 여지 없음(`FileStorageKeys` 검사) |
| `https://버킷.s3.ap-southeast-2.amazonaws.com/...` (전체 URL) | ❌ | 버킷·리전 정보가 DB에 묶임 |
| Presigned URL | ❌ | 만료되는 주소라 저장하면 나중에 열리지 않음 |

- 버킷 이름·리전은 환경 변수 `S3_BUCKET`·`AWS_REGION`으로 받습니다(`S3FileStorage`, 없으면 기동 실패).
- Presigned URL은 내려받을 때마다 서버가 키로 새로 만듭니다.

### 5.6 쓰지 않는 방식

| 방식 | 문제 |
|---|---|
| PDF를 base64 문자열로 DB에 저장 | DB 용량과 백업 크기가 커지고, 조회할 때마다 큰 문자열을 읽음 |
| JSON 본문에 base64 PDF를 담아 업로드 | 요청 크기가 늘고, 서버가 문자열 전체를 메모리에 올려야 함 |
| PDF를 base64로 AI API에 첨부 | 모델 비용이 늘고, 서버가 근거 범위를 통제할 수 없음 |
| 임베딩을 base64나 JSON 문자열로 저장 | 저장 공간이 늘고, 검색할 때마다 디코딩해야 함 |
| 브라우저 → S3 직접 업로드 (Presigned PUT) | 검사 전에 파일이 먼저 올라가 불합격 파일을 따로 정리해야 함 |

### 5.7 환경별 저장소와 정리

| 항목 | 내용 |
|---|---|
| 로컬·CI | `LocalFileStorage` (로컬 디스크 폴더 `local-storage/`, git 제외) + 서명 열람 링크(`LocalSubmissionDownloadLinks`) |
| 배포 | `S3FileStorage` (`@Profile("prod")`, Presigned GET 5분) |
| 파일 정리 | 제출 DB 저장이 실패하면 이번 업로드 파일을 즉시 삭제(구현). 교체되거나 반려된 버전의 PDF 정리 작업·S3 수명 주기 규칙은 미구현 |

### 5.8 업로드 크기 설정

| 위치 | 설정 |
|---|---|
| Nginx | `client_max_body_size 25m;` (기본 1MB) |
| Spring | `spring.servlet.multipart.max-file-size=20MB`, `max-request-size=25MB` |

---

## 6. 프론트엔드

**관련 문서** · [화면 설계서 · 2. 공통 레이아웃 및 UI 규칙](./screens.md#2-공통-레이아웃-및-ui-규칙) · [상세설계서 · 15. 프론트엔드 상세 구현](./detailed-design.md#15-프론트엔드-상세-구현) · [개발 컨벤션 · 5. 프론트엔드 개발 규칙](./conventions.md#5-프론트엔드-개발-규칙)

| 항목 | 기술 | 비고 |
|---|---|---|
| 빌드 | Vite 8.4 + React 19.3 + TypeScript 6.0 | 에이전트로 구현. 개발 서버 5173 → `/api`·`/ws`·`/oauth2`·`/login/oauth2`를 8080으로 프록시 |
| 라우팅 | React Router 8.5.3 | 클라이언트·운영자 화면 (`app/router/paths.ts`) |
| 서버 통신 | `fetch` 기반 `shared/api/apiClient.ts` (axios 미사용) | Bearer·`X-XSRF-TOKEN` 첨부, 401이면 갱신 1회 후 재시도 |
| 서버 상태 | 직접 구현 (TanStack Query **미도입**) | 알림 30초 폴링 등은 훅으로 구현 |
| 차트 | Recharts 3.11.3 | 토큰 화면 일별 사용량 30일(구현, `DailyUsageChart`). 기간별 통계 화면은 미구현(#72) |
| 채팅 | `@stomp/stompjs` 7.5.0 | 제작 문의 채팅 |
| 결제창 | `@portone/browser-sdk` 0.2.3 | 제작 결제(C06)·토큰 결제(C10). 결제 토큰만 받고 승인은 서버가 함 |
| 글꼴 | `pretendard`, `@fontsource-variable/plus-jakarta-sans` | 글꼴 파일을 빌드에 포함(외부 CDN 없음) |
| 위젯 설치 스크립트 | 순수 JavaScript 파일 1개 | iframe만 삽입. 고객 사이트와 충돌을 피하려고 React를 쓰지 않음. 구현: 백엔드 `resources/widget/loader.js`(API-06-11) |
| 위젯 화면 (iframe 안) | 고정 정적 파일 `/widget-assets/widget-frame.js`·`.css` (HTML은 서버가 만듦) | 위젯 토큰을 메모리에 보관. 소스는 `frontend/src/widget`, `vite.widget.config.ts`로 따로 빌드해 `frontend/dist/widget-assets/`에 만든다(#50) |
| 코드 형식 | ESLint 10 + Prettier 3 (`.prettierrc`: 2칸, 작은따옴표, 세미콜론) | 프론트 테스트 도구는 아직 없음 |
| 버전 고정 | `.nvmrc` (Node) | |

---

## 7. 외부 서비스

| 항목 | 후보 | 확인할 것 |
|---|---|---|
| AI 모델 — 답변 | **확정(#12):** Anthropic `claude-haiku-5-5` | 키 `ANTHROPIC_API_KEY`. API 데이터는 학습 미사용·30일 내 삭제. 구현: Messages API, `anthropic-version: 2026-10-21`, `effort: low`, `max_tokens 2048`, 30초 제한·재시도 없음 |
| AI 모델 — 임베딩 | **확정(#12):** Voyage AI `voyage-4` (Claude는 임베딩 API가 없어 Anthropic 권장 업체 사용) | 키 `VOYAGE_API_KEY`(`.env.example`에 추가됨). 기본값이 학습 사용이라 실제 고객 자료 전 opt-out (데이터 정책은 [PRD 9장](./prd.md#9-미확정-사항-및-기술-검증-항목)) |
| PG | 포트원 V2 테스트 모드 | 웹훅 수신에 HTTPS 공개 주소 필요 → **첫 주에 도메인·HTTPS 배포를 먼저 열어 둠**. 수동 승인·부분 취소·멱등성 검증 완료([결과](./portone-v2-validation-results.md)), 배포 서버에서 테스트 결제·웹훅·환불 확인. 로컬에서는 Fake 웹훅 호출(테스트 코드·HTTP 파일)로 대신함 |
| 로그인 | 구글 OAuth (Google Cloud 콘솔의 OAuth 클라이언트) | 현재 로컬(`localhost`)·운영(`mybot-studio.duckdns.org`) 리디렉션 주소를 같은 클라이언트에 등록한 상태. **운영용 클라이언트 분리 여부: 미확인** |
| 도메인·인증서 | **확정(#23):** `mybot-studio.duckdns.org`(DuckDNS 무료) + 테스트 고객사 하위 주소 `shop-a`·`shop-b`·`shop-c` + 가상 운영기관 `agency`, Let's Encrypt(certbot) 인증서 1장에 주소 5개 | PG 웹훅, STOMP(wss), 외부 사이트 위젯에 HTTPS 필요. 예시 페이지는 `infra/web/shops/*` |

---

## 8. 테스트

| 항목 | 기술 | 대상 |
|---|---|---|
| 단위 테스트 | JUnit 5 | 조항 파싱, RRF, 환불 금액 계산 등 |
| 통합 테스트 | Spring Boot Test, MockMvc, Testcontainers MySQL 8.4 | API 성공·실패, 권한, 상태 전이, CSRF(쿠키 방식일 때) |
| DB 테스트 | Testcontainers MySQL 8.4 | 동시성, FULLTEXT, 비관적 락, 결제 중복 처리 |
| 동시성 테스트 | `ExecutorService` + `CountDownLatch` | 잔액 1에 동시 질문, 사용과 환불 동시 요청 |
| 시간 의존 테스트 | 고정 `Clock` | 견적 7일 만료, 1분 예약 회수 |
| 외부 연동 대체 | Fake 구현 | `LlmClient`, `EmbeddingClient`, `PaymentGateway` |
| 파일 저장 | `LocalFileStorage` | CI에서 AWS를 쓰지 않음 |
| 검색 평가 | JUnit 평가 코드 `knowledge/eval/*` + 결과표 [search-eval-results.md](./search-eval-results.md) | `RUN_SEARCH_EVAL=true`일 때만 실행(실제 API는 `RUN_SEARCH_EVAL_REAL=true` 추가), CI에서는 건너뜀 |

DB가 필요한 테스트는 모두 Testcontainers MySQL 8.4(공통 설정 `TestcontainersConfiguration`)를 씁니다. 2026-12-27 기준 테스트 Java 파일 229개·`@Test` 1,189개·`@ParameterizedTest` 28개(파일 수를 센 값이며 이번에 직접 실행한 결과는 아님). Docker가 없으면 테스트가 실패합니다. GitHub Actions 러너에는 Docker가 있어 CI에서 그대로 동작합니다.

---

## 9. 배포·운영

**관련 문서** · [시스템 아키텍처 · 10. 개발 및 배포 환경](./architecture.md#10-개발-및-배포-환경) · [개발 컨벤션 · 12. 보안 및 배포 규칙](./conventions.md#12-보안-및-배포-규칙)

| 항목 | 기술 |
|---|---|
| 실행 환경 | EC2 1대 **t4g.small** (2 vCPU·2GiB, 시드니 ap-southeast-2, Ubuntu 24.04 LTS Arm64, CPU 크레딧 standard, `-Xmx1g` + 스왑 2GB), Docker Compose (Nginx + app). 측정 후 4GiB 상향 가능 (C-04) |
| DB | RDS MySQL 8.4 db.t4g.micro, 단일 AZ (Compose에서 MySQL 컨테이너 제외), 연결은 `sslMode=REQUIRED` |
| 파일 | S3 (EC2 IAM 역할로 접근) |
| 이미지 | GitHub Actions에서 JAR·React 정적 파일을 빌드한 뒤 이미지에 복사 (app 이미지 1개, Nginx 이미지 1개), `linux/arm64`·`linux/amd64` 두 가지 |
| 이미지 저장소 | GHCR (GitHub Container Registry), 태그별 보관. 푸시는 `GITHUB_TOKEN`, EC2 다운로드는 패키지 공개 설정으로 로그인 없이 받음 |
| CI | GitHub Actions `ci.yml`: dev·main PR과 push마다 백엔드 `./gradlew build`(테스트 포함, 실패 시 리포트 업로드), 프론트 `npm ci`·`npm run lint`·`npm run build`. 그 밖의 워크플로: `approval-rule`(승인 규칙), `deploy`, `pr-discord-notify`, `daily-log-digest` |
| CD | **`v*` 태그 푸시:** 이미지 빌드·GHCR 푸시 → SSH로 EC2에서 `docker compose pull && up -d` → `/api/health` 확인. **수동 실행(`workflow_dispatch`):** 빌드·푸시를 건너뛰고, GHCR에 **이미 올라가 있는** 이미지 태그를 배포(롤백·재배포용). 정식 태그는 main 커밋만 배포, 머지 전 시험은 `-rc` 태그 |
| main 보호 | GitHub Ruleset: PR로만 병합, force push 금지, CI 통과 필수 |
| 롤백 | 수동 실행으로 이전 이미지 태그를 배포. **전제: 그 태그가 GHCR에 있어야 함** (없으면 태그 푸시로 새로 빌드). 헬스체크 실패 시 이전 태그로 자동 복귀 |
| 백업 | RDS 자동 백업 7일 |
| HTTPS | Nginx + Let's Encrypt (certbot). 첫 발급은 Nginx 기동 전, 이후 갱신은 Nginx를 켠 채 진행. 응답 보호 헤더는 HSTS만 일괄 적용 (위젯 CSP는 챗봇별) |
| Nginx 경로 | `/api/`·`/ws`·`/oauth2/`·`/login/oauth2/`·`/widget/`·`/actuator/health`는 Spring으로, `/widget-assets/`·`/assets/`는 정적 파일, 그 외는 React(SPA). 요청 본문 25MB. 앱은 `127.0.0.1:8080`에만 연결. 템플릿 `infra/nginx/default.conf.template`(`${APP_DOMAIN}`) |
| 프록시 헤더 | `application-prod.yml`에 `server.forward-headers-strategy: framework` (OAuth 리디렉션 주소를 https로 생성). Nginx는 `X-Forwarded-For`를 실제 접속 IP로 덮어씀 |
| WebSocket | Nginx `/ws`에 `Upgrade`·`Connection` 헤더와 긴 `proxy_read_timeout` 설정 |
| 로그 | Docker 로그 크기 제한 (`max-size`, `max-file`, 10MB × 5개) |
| 코드 형식 | `.editorconfig`(Java 4칸·그 외 2칸·LF·UTF-8) + 프론트 ESLint·Prettier. Spotless·pre-commit 훅은 **도입하지 않음** |
| 설정 분리 | `local` / `test` / `prod` 프로파일 |

**배포 순서:** 기능 개발과 별개로, 첫 주에 빈 앱이라도 EC2·도메인·HTTPS·CD 파이프라인을 먼저 열어 둡니다. 결제 웹훅(AC-5, 24), 외부 사이트 위젯, 채팅(wss) 확인이 배포 뒤로 밀리지 않게 하기 위해서입니다.

**롤백 주의:** Flyway 마이그레이션은 앱 롤백으로 되돌려지지 않습니다. 스키마 변경은 이전 버전 앱과 호환되도록 **추가 위주로** 합니다.

**비용 관리:** AWS 리소스를 만들기 전에 예산 알림을 먼저 설정합니다. 신규 계정의 Free 플랜은 가입 후 6개월이 지나거나 크레딧을 다 쓰면 만료되므로, 배포 주소를 계속 유지하려면 미리 계획합니다.

---

## 10. 새로 익혀야 할 기술

배운 범위 밖이지만 필요한 기술입니다. 한 사람에게 몰지 말고 기능 담당자별로 나눕니다.

| 기술 | 쓰는 곳 |
|---|---|
| Spring Security, JWT, OAuth 2.0 | 구글 로그인, 토큰 발급·검증, 역할, 소유자 검사, CSRF(쿠키 방식일 때) |
| Flyway | 스키마 관리, FULLTEXT 인덱스 |
| WebSocket / STOMP | 제작 문의 채팅 |
| Testcontainers | 동시성·검색 테스트 |
| Apache PDFBox | PDF 텍스트 추출 |
| AWS (RDS, S3, IAM) | 배포 DB, 파일 저장, 권한 |
| Nginx, HTTPS | 프록시, WebSocket, 인증서 |

**학습 부담 줄이기:** 새 기술이 7개라, 기술별로 먼저 익힐 담당자를 정해 작은 예제(로그인 1개, STOMP 방 1개, Testcontainers 테스트 1개 등)를 만든 뒤 팀에 공유합니다. Boot 4(Jackson 3)는 참고 예제가 적으므로, Boot 3 예제를 가져올 때 패키지 이름(`tools.jackson`)과 설정 차이를 확인합니다.

---

## 11. 기술 결정 기록

1~6은 2026-12-01 피드백 검토, 7~9는 2026-12-02 결정 변경, 10은 2026-12-08 #23 배포 결정, 11은 2026-12-14 구현 대조, 14~15는 2026-12-27 구현 대조입니다. 번복된 결정은 지우지 않고 표시합니다.

| # | 피드백 | 결정 | 보완 |
|---|---|---|---|
| 1 | 로컬 H2 + 일부만 MySQL 구조는 환경 차이를 만든다. Docker MySQL 하나로 통일하자 | ~~채택하지 않음. H2 + `local-mysql` + Testcontainers 구조 유지~~ **2026-12-02 번복 → 7번** | §4.2.1 규칙 (CI 기준, MySQL 확인 대상, 같은 버전 태그) |
| 2 | 결제 2종류, 환불 2종류는 범위가 무겁다. 구매 환불은 "이후"로 미루자 | **채택하지 않음.** 결제 2종류(구매·토큰 충전), 환불 2종류(토큰 충전 건·구매 환불) 모두 구현 | `PaymentGateway` 인터페이스 하나로 결제 조회·취소를 공통 처리해 중복 구현을 줄임 |
| 3 | 새 기술 7개를 동시에 배워야 한다. STOMP 채팅은 기본 버전으로 미루자 | **채택하지 않음.** STOMP로 구현 | §10 담당자별 사전 학습 |
| 4 | 포트원 웹훅은 HTTPS 공개 주소가 있어야 받을 수 있다 | **채택.** 첫 주에 도메인·HTTPS 배포를 먼저 엶 | 로컬은 Fake 웹훅 호출 (§7, §9) |
| 5 | 활성 버전이 바뀔 때 임베딩 캐시를 언제 비울지 정해지지 않았다 | **채택.** 캐시 키를 `knowledgeVersionId`로 둠 | §3.2 |
| 6 | 위젯 토큰은 누구나 받을 수 있어 토큰당 제한이 우회된다 | **채택.** 실질적 방어는 IP 제한임을 명시하고, 토큰 발급에도 IP 제한 | §3.2, §3.3 |
| 7 | 뼈대 PR(#10) 리뷰: 로컬·테스트 DB를 MySQL 8.4 하나로 통일하자 (1번 재검토) | **채택 (2026-12-02).** H2 삭제. 로컬은 Docker Compose MySQL(`local`), 테스트는 Testcontainers MySQL | Flyway `db/migration` 한 곳, Docker Desktop 필수 (§4) |
| 8 | PRD v0.4가 이메일 발송을 제외하고 구글 로그인을 넣었다 | **채택 (2026-12-02).** 메일(SMTP) 삭제, 구글 OAuth 사용 | 알림은 사이트 알림만 (AC-2, 27, §3.2) |
| 9 | 구글 OAuth와 함께 쓸 인증 방식 | **채택 (2026-12-02).** 세션 대신 Spring Security + JWT | 토큰 저장 위치, CSRF, 로컬 `.env` 읽는 방법은 로그인 담당자가 결정 (§3.3) |
| 10 | #23 배포 설계 (12/7 회의 제안) | **채택 (2026-12-08).** EC2 t4g.small(측정 후 4GiB 상향), DuckDNS 도메인, arm64·amd64 이미지, `-rc` 태그 시험 배포, 헬스체크 실패 시 자동 복귀 | §7, §9. 상세 절차는 배포 가이드(`docs/deploy.md`) |
| 11 | 구현 중 확정된 세팅 (2026-12-14 dev 대조) | **반영.** Spring Boot 4.1.3·Gradle 9.9.3·Node 26 등 버전 고정, JWT 보관·CSRF(#10), 공통 패키지 `global`, Lombok 사용·springdoc 미도입, TanStack Query·axios 미도입, Spotless·pre-commit 미도입(`.editorconfig`+ESLint/Prettier), 리전 시드니, 근거 임계값 0.35(#193) | §1, §3, §6, §9. 바뀐 결정이 생기면 이 표에 행을 추가 |
| 12 | 검색 인덱스 개선 (2026-12-15, P2 설계) | **설계.** 새 기술을 들이지 않고 지금 구성(MySQL FULLTEXT ngram + 직접 구현 하이브리드)에서 개선한다. 개선 전후는 `SearchEvalTest`로 비교한다. Elasticsearch 등은 도입하지 않는다 | §4 검색, [F-OPS-008](./functional-spec.md#f-ops-008-검색-인덱스-개선-p2) |
| 13 | 근거 임계값 조정 (2026-12-17, #230) | **변경.** dense 최고 코사인 0.35 → 0.25. 오타·일상어 질문이 정답 근거를 찾고도 막혔다 | §3, [검색 평가 결과](./search-eval-results.md) 6장 |
| 14 | 포트원 연동 방식 (#13·#38, 2026-12-27 대조) | **반영.** 결제창은 브라우저 SDK, 승인은 서버가 하는 수동 승인. 실제 구현은 `prod`에서 포트원 키가 있을 때만 생성, 그 밖에는 Fake. 환불 실행·대조는 `@Scheduled`(10초·5분) | §3.1, §3.2, [검증 결과](./portone-v2-validation-results.md) |
| 15 | 검색 순위 결합의 한계 (2026-12-22 확인) | **보류.** 의미 검색 1등이 밀리는 문제를 찾았고 개선 후보 3개를 정리했다. 시연 뒤 평가를 다시 돌리고 정한다 | [검색 평가 결과](./search-eval-results.md) 7장 |
