# 개발 컨벤션 — 고객사별 맞춤 RAG 챗봇 판매·운영 플랫폼

| 항목 | 내용 |
|---|---|
| 버전 | v3 (2026-12-27) / v2 (2026-12-14) |
| 상태 | 인터뷰 승인 반영 개정본 + dev 저장소 실제 세팅 대조 |
| 작성일 | 2026-12-02 |
| 기준 | prd_고정.md, 개정 업무 규칙·기능명세서·시스템 아키텍처 |

## 1. 적용 원칙

4인 팀의 공통 개발 규칙이다. 기존 프로젝트 진행 방식의 Git·티켓·승인 규칙을 유지한다. 저장소·모듈·포맷 도구·리뷰·병렬 작업 범위는 2026-12-02 인터뷰 승인 기준을 적용한다. 세부 설정은 기술 검증 후 확정한다. 업무 정책은 PRD 및 업무 규칙을 우선한다. 고정 PRD를 최우선으로 하며 업무 규칙, 기능명세서, 시스템 아키텍처 및 해당 전문 설계 문서를 참조한다. 충돌 시 임의 구현하지 않고 담당자와 확인한다. 변경은 문서 먼저, 코드 다음 순서로 진행한다. docs/를 원본으로 유지하고 위키에는 링크만 둔다. P0 완료·배포 후 P1, 여유 시 P2를 진행한다.

## 2. 저장소 및 폴더 구조

**관련 문서** · [PRD · 8. 주요 데이터 개념](./prd.md#8-주요-데이터-개념) · [상세설계서 · 2. 모듈 구조 및 서비스 의존성](./detailed-design.md#2-모듈-구조-및-서비스-의존성)

단일 저장소를 사용한다. 저장소는 `Sonice-lab/mybot-studio`, 기본 Java 패키지는 `com.ragdesk.platform`(Gradle group 동일, 애플리케이션 이름 `ragdesk`)으로 확정했다. 아래는 dev의 실제 구조다(2026-12-27 대조).

```text
mybot-studio/
  frontend/
    src/
      app/          # layouts, providers(AuthProvider), router(paths·routes·RouteGuard)
      pages/        # public/ client/ admin/ — 화면 ID로 파일 이름 (예: C09TokenPage.tsx)
      features/     # 업무별 api·hooks·types·컴포넌트 (account, board, chatbot, knowledge, notification, payment,
                    #   production, refund, statistics, support, token)
      shared/       # api(apiClient·tokenStore·devAuth), ui, types
      widget/       # 고객 사이트 iframe 안의 위젯 화면 (관리 화면과 따로 빌드, loader.js는 백엔드 resources)
    package.json, package-lock.json, vite.config.ts, vite.widget.config.ts, eslint.config.js, .prettierrc
  backend/
    src/main/java/com/ragdesk/platform/
      account/ application/ board/ chatbot/ knowledge/ notification/
      payment/ (payment/refund/) statistics/ support/ token/
      global/       # 공통 (제안의 common) — auth, config, error, external, health, response
    src/main/resources/   # application*.yml, db/migration, db/seed/local, widget/loader.js
    src/test/             # 같은 패키지 구조 + TestcontainersConfiguration
    build.gradle, settings.gradle, gradlew, gradlew.bat, gradle/wrapper/
  infra/            # docker-compose.yml(로컬 MySQL), docker-compose.prod.yml, deploy.sh,
                    # docker/(app·web Dockerfile), nginx/default.conf.template, web/shops/*, .env.example
  docs/
  .github/          # workflows/, ISSUE_TEMPLATE/, DISCUSSION_TEMPLATE/, pull_request_template.md
  .run/             # IntelliJ 공유 실행 설정 (backend-local)
  .editorconfig, .gitattributes, .gitignore, .nvmrc, README.md
```

- 제안의 `deploy/`는 `infra/`로, 루트 `.env.example`은 `infra/.env.example`로 정했다.

## 3. 공통 코드 작성 규칙

| 대상 | 규칙 | 예시 |
|---|---|---|
| Java 클래스/record | PascalCase | PaymentService, QuoteResponse |
| Java 메서드/변수 | camelCase | verifyPayment |
| Java 상수/enum 값 | UPPER_SNAKE_CASE | INSUFFICIENT_TOKEN |
| Java 패키지 | 소문자 | chatbot.service |
| React 컴포넌트 파일 | PascalCase.tsx | ChatWidget.tsx |
| hooks | use + camelCase | useChatRoom.ts |
| 일반 TS 파일 | camelCase.ts | paymentApi.ts |
| DB 테이블/컬럼 | snake_case | knowledge_version_id |
| REST JSON | camelCase | chatbotId |
| 환경변수 | UPPER_SNAKE_CASE | ANTHROPIC_API_KEY |

Java 4칸, TS/CSS/JSON/YAML/HTML 2칸, UTF-8, LF(`.bat`·`.cmd`·`.ps1`만 CRLF), 마지막 줄 개행 — `.editorconfig`로 적용한다(IDE 설정보다 우선). Java 포맷 도구(Spotless 등)는 **도입하지 않았다**(2026-12-14). TS는 ESLint 10 + Prettier 3(`.prettierrc`: 2칸, 작은따옴표, 세미콜론, `npm run format`). 포맷 변경만 대량 수행하는 커밋은 기능 변경과 분리한다. 주석은 코드의 반복 설명보다 업무 규칙·예외·의도를 기록한다. 의미 없는 약어, 사용하지 않는 코드, 디버그 출력은 제거한다.

## 4. 백엔드 개발 규칙

**관련 문서** · [시스템 아키텍처 · 9. 동시성 및 데이터 무결성](./architecture.md#9-동시성-및-데이터-무결성) · [ERD · 7. 트랜잭션과 동시성](./erd.md#7-트랜잭션과-동시성)

백엔드 업무 모듈 내부는 controller, service, repository, entity, dto를 기본으로 하고 복잡한 업무만 하위 패키지로 분리한다. 빈 패키지를 미리 만들지 않는다. 엔티티는 충돌 방지를 위해 모듈별 `entity` 패키지에 빈 클래스로 미리 두었고(#55) 지금은 모두 채워졌다(2026-12-27, 빈 클래스 없음). `ddl-auto: validate`라 `@Entity`를 붙일 때는 Flyway DDL과 컬럼이 맞아야 서버·테스트가 뜬다. 공통 패키지 `global`에는 업무 상태나 특정 모듈의 비즈니스 로직을 넣지 않는다. 실제로 쓰는 하위 패키지: 모듈별 `error`(ErrorCode enum), `auth`·`widget`·`websocket`·`config`(모듈 전용 설정), `pdf`·`chunk`·`embedding`. 다른 모듈 repository 직접 접근 금지, 서비스 계약 사용. 통계 조회 전용 조인/집계는 아키텍처의 예외를 따른다. 순환 의존성은 공통으로 이동시키기보다 책임과 호출 방향을 재검토한다.

Java 생성자 주입(Lombok `@RequiredArgsConstructor` 허용), DTO와 entity 분리(DTO는 `record`, 응답 ID는 문자열로 변환), 요청 검증은 Bean Validation 및 서비스 업무 규칙 검증으로 나눈다. entity 직접 직렬화 금지. 금액은 원 단위 정수 또는 정확한 십진수 사용, 부동소수점 금지. 시간은 Clock 주입(`global.config.ClockConfig`의 UTC `Clock` 빈 하나만, `Instant.now()` 직접 호출 금지), DB UTC, 사용자 표시 및 일별 집계 KST(JVM 기본 시간대 Asia/Seoul).

구현에서 굳어진 규칙:
- 다른 모듈에 제공하는 계약은 인터페이스(예: `AccountService`, `ChatbotService`, `TokenGrantService`) + 구현 클래스(`…Impl`/`Default…`)로 두고, 인터페이스 주석에 호출 조건·예외(HTTP 코드)를 적는다. 부르는 쪽의 가짜 구현은 `src/test`에만 둔다.
- 업무 트랜잭션 안에서만 불러야 하는 계약은 `@Transactional(propagation = MANDATORY)`로 강제한다(알림 기록, 토큰 지급·예약, 생성 등록, 업무 변경 신호).
- 외부 호출(PDF 추출·임베딩·LLM·S3 업로드)이 있는 흐름은 트랜잭션 없는 오케스트레이터(`…Facade`, `…Worker`, `…Service`)가 짧은 트랜잭션 클래스(`…Tx`)를 부르는 모양으로 나눈다.
- 커밋 뒤에만 해야 하는 일(백그라운드 실행, STOMP 발행)은 `@TransactionalEventListener(phase = AFTER_COMMIT)`로 받는다.
- 업무 오류는 `BusinessException(ErrorCode)`로 던지고, 모듈별 오류 코드는 모듈 안 `…ErrorCode` enum에 둔다.
- 커서는 마지막 항목 키를 Base64url로 감싼 불투명 문자열, 형식 오류는 400.
- 일부러 단순화한 곳은 주석에 `shortcut:`으로 표시하고 이유와 바꿀 조건을 적는다.

### 공통 업무 무결성 원칙

- 외부 AI·PG·S3 호출과 STOMP 송신은 DB 락 밖에서 처리한다. 핵심 상태와 원장 기록은 짧은 트랜잭션으로 처리하고 커밋 후 송신한다.
- 중복 요청·웹훅·재시도·역순 이벤트를 고려하여 조건부 상태 전이 및 유일성 제약을 사용한다. 잠금 순서는 상세설계서를 따른다.
- 프론트 버튼 비활성화에 의존하지 않고 서버에서 역할·소유권·상태를 검증한다.
- 고객별 데이터 및 검색 격리를 강제하고 사용자 입력과 PDF를 신뢰하지 않는다.
- 결제·환불·토큰·RAG·채팅의 개별 업무 계약은 고정 PRD와 해당 전문 문서를 따른다. 이전 컨벤션의 세부 계약은 이관 목록에 보존한다. 미확정 외부 연동 정책은 임의 확정하지 않는다.

## 5. 프론트엔드 개발 규칙

**관련 문서** · [화면 설계서 · 2. 공통 레이아웃 및 UI 규칙](./screens.md#2-공통-레이아웃-및-ui-규칙) · [기술 스택 · 6. 프론트엔드](./tech-stack.md#6-프론트엔드)

프론트는 pages가 features를 조합하고 features는 shared를 사용한다. shared가 features/pages를 역참조하지 않는다. 위젯은 관리 화면의 JWT 인증 상태나 라우터에 의존하지 않는다. 업무별 API 호출을 컴포넌트 곳곳에 중복하지 않는다. 공통 UI·디자인 토큰 변경은 담당자에게 사전 공유한다.

TS strict 사용, any는 원칙적으로 금지하고 외부 입력은 런타임 검증. 서버 응답의 상태와 화면 표시 문구를 분리한다.

## 6. API 및 예외 처리 규칙

**관련 문서** · [API 명세서 · 2. 공통 요청·응답 계약](api.md#2-공통-요청응답-계약)

기능 개발 전에 인증/인가 기반, 공통 예외, HTTP 클라이언트, 로깅, Flyway, 테스트 기반을 마련한다. API 경로와 응답 계약은 승인된 API 명세서를 따른다. BIGINT ID는 JSON 문자열이다.

```json
{"data": {"id": "1"}}
```

```json
{"code":"QUOTE_EXPIRED","message":"견적 유효기간이 만료되었습니다.","requestId":"example-id"}
```

HTTP 상태 코드를 의미에 맞게 사용(400 입력 오류, 401 인증, 403 권한, 404 리소스 없음, 409 상태 충돌, 429 제한, 500 내부 오류). 소유권 위반 시 노출 방지를 위한 404/403 기준은 보안·API 문서에서 통일한다. 204, 파일, 웹훅, OAuth 리다이렉트, STOMP는 JSON 공통 형식의 예외다. 오류 메시지에 스택트레이스·비밀값·타 고객 정보 금지. 요청 ID로 추적하며 원문 질문·답변, PDF 내용, JWT/위젯 토큰, PG/AI 키, 비밀번호는 로그에 기록하지 않는다.

## 7. DB 및 개발 환경

**관련 문서** · [ERD · 10. Flyway 및 마이그레이션](./erd.md#10-flyway-및-마이그레이션) · [기술 스택 · 4. 데이터베이스](./tech-stack.md#4-데이터베이스)

| 환경 | 사용 기준 |
|---|---|
| local (기본 프로파일) | Docker MySQL 8.4(`127.0.0.1:3307`, `teamdb`/`team`/`team1234` — 공개 개발값), 개발용 시드, `LocalFileStorage`, Fake AI·PG, 개발용 로그인 헤더, `backend/.env`·루트 `.env` 자동 읽기(없으면 개발 전용 기본값) |
| test / CI | Testcontainers MySQL 8.4, `LocalFileStorage`, Fake 외부 서비스, 스케줄러 끔 |
| dev | 팀 공유 환경이 필요한 경우 별도 설정, 운영 데이터 금지 (현재 없음) |
| prod | RDS MySQL 8.4, 비공개 S3, Real AI(Claude·Voyage). PG는 포트원(테스트 채널, `PORTONE_*` 4개 필요). 값은 모두 환경 변수(`infra/.env.example` [운영] 구역) |

Java 21, Gradle Wrapper(9.9.3), Node(`.nvmrc` 26) 및 npm, 의존성 lockfile(`package-lock.json`), Docker 이미지 버전(`mysql:8.4`)을 저장소에 고정했다. Spring Boot 4.1.3 등 정확한 버전은 [기술 스택](./tech-stack.md) 1장. 운영 DB는 `ddl-auto: validate`(검증 모드)로 확정. npm을 사용하며 npm ci로 설치한다. Flyway 적용된 마이그레이션 수정 금지, 새 버전으로 추가한다. 동시 마이그레이션 번호는 담당자끼리 조율한다. MySQL 8.4 기준으로 SQL과 마이그레이션을 작성하고 실제 검색·락 동작을 검증한다. 운영 DB는 자동 스키마 변경 대신 검증 모드 사용 제안. 로컬 초기 데이터는 가상 정보만 사용한다.

## 8. 이슈 및 Git 관리

티켓은 보드 초안으로 먼저 작성한다. 작업 직전 사람이 Convert to issue를 수행한다. AI는 임의로 이슈를 생성/변환하지 않는다. 이슈 1개 = 브랜치 1개 = PR 1개. 이슈에는 기능 ID, 문서 링크, 완료 기준, 체크리스트, 담당자, 라벨을 포함한다. P0/P1/P2와 MVP/기본 버전 마일스톤을 구분한다.

브랜치 규칙은 루트 `CLAUDE.md` Git 규칙을 따른다.

| 종류 | 이름 | 만드는 곳 → PR 대상 |
|---|---|---|
| 기능 | `f/이슈번호-기능명` (예: `f/12-payment-verification`) | dev → dev |
| dev에 머지된 기능의 버그 | `fix/이슈번호-내용` | dev → dev |
| 배포 서버 긴급 버그 | `hotfix/이슈번호-내용` | main → main |

main·dev 직접 push 및 force push 금지. 작업 전 최신 dev 반영(`git pull origin dev`), 공유 파일 변경은 사전 조율. 팀원 4명의 독립 작업은 허용한다. 개인이 AI 에이전트로 병렬 작업하는 경우 최대 3개로 제한하며 서로 다른 작업 파일, 별도 작업 폴더와 포트를 사용한다.

커밋 형식 (`CLAUDE.md`):

```text
#12 feat: 결제 검증 및 중복 처리 방지
```

타입: `feat` `fix` `refactor` `docs` `test` `chore`. `git add .` / `git add -A` / `git commit -a` 금지 — 작업한 파일만 경로로 add하고, 커밋 전 `git status -uall`로 비밀 값·빌드 결과·개인 설정 파일이 없는지 확인한다. AI 생성 표식(`Co-Authored-By`, `Generated with …`, 세션 주소)은 커밋·PR에 넣지 않는다. 팀의 AI 사용 공개 범위는 별도 합의한다.

## 9. PR 및 코드 리뷰

PR 제목은 브랜치 이름 형식(예: `f/12-결제 검증 및 중복 처리 방지`), 본문은 `.github/pull_request_template.md` 양식을 따르고 `Closes #이슈번호`를 적는다 (머지 시 이슈 자동 종료). 확인 방법에는 실행 명령과 실제 결과, 미실행 항목과 이유, 화면 변경 시 전후 캡처를 적는다.

리뷰 강도: [필수] 머지 전 수정, [제안] 참고, [질문] 의도 확인. 승인 규칙은 `approval-rule` 검사를 따른다: 팀원 PR은 팀장 승인 후 팀장이 머지, 팀장 PR은 팀원 1명 이상 승인. **마지막 커밋에 대한 승인만 인정**하므로 승인 뒤 커밋을 올리거나 "Update branch"를 누르면 다시 승인받는다. 결제·환불·권한·DB 변경은 관련 담당자 리뷰 권장. GitHub Ruleset으로 PR 필수, CI 통과, force push 금지. 사람이 한 번에 하나씩 Squash and merge하며, GitHub가 채운 커밋 메시지는 `#이슈번호 타입: 한 줄 설명`으로 고친 뒤 머지한다. AI 머지 금지. 남은 작업은 최신 dev 반영 후 재검증.

## 10. 테스트 및 CI

**관련 문서** · [기능명세서 · 2.14 운영·품질](./functional-spec.md#214-운영품질) · [시스템 아키텍처 · 11. 장애 대응 및 운영](./architecture.md#11-장애-대응-및-운영)

JUnit/MockMvc, Fake 외부 연동, 고정 Clock, Testcontainers MySQL 사용(공통 `TestcontainersConfiguration`, Docker 필수). 프론트 테스트 도구는 아직 정하지 않았다(`npm run test` 스크립트 없음). 핵심 로직 단위 테스트, API 성공/실패 통합 테스트, 권한·격리·중복 결제·토큰 경합·환불 상태 전이 검증. P1/P2는 구현 범위에 따라 별도 QA. 실제 외부 결제나 AI 호출을 기본 CI에서 수행하지 않는다. 검색 품질 수동 평가와 실제 연동 PoC는 CI와 구분한다.

실제 CI 명령(`.github/workflows/ci.yml`, dev·main PR과 push): 백엔드 `./gradlew build`(Testcontainers MySQL 통합 테스트 포함, 실패 시 테스트 리포트 업로드), 프론트 `npm ci` → `npm run lint` → `npm run build`(`tsc -b` + 관리 화면·위젯 화면 각각 `vite build`). 두 작업(`backend`, `frontend`)이 ruleset 필수 검사다. 로컬에서도 같은 명령을 쓴다(Windows `gradlew.bat build`).

Spotless·pre-commit 훅은 도입하지 않았다. 포맷은 `.editorconfig`와 Prettier(`npm run format`), 린트는 ESLint로 CI에서 검사한다. 검색 품질 평가(`knowledge/eval`)는 환경 변수 `RUN_SEARCH_EVAL=true`일 때만 돌아 CI에서는 건너뛴다.

## 11. 작업 완료 기준

**관련 문서** · [PRD · 5. 완료 기준](./prd.md#5-완료-기준) · [보안 정책 · 12. 보안 검증 및 추적](./security-policy.md#12-보안-검증-및-추적)

완료 기준:
- [ ] 기능 ID 및 관련 AC/QA 케이스 충족
- [ ] 성공·실패 및 필요한 권한/경합 테스트 통과
- [ ] 빌드·테스트 명령과 실제 결과 PR 기록
- [ ] 화면 변경 시 전후 캡처 첨부
- [ ] 문서/API/DB 변경 동기화
- [ ] 비밀값 및 민감정보 노출 점검
- [ ] 필수 리뷰 반영 및 CI 통과

실행하지 않은 확인은 확인했다고 쓰지 않는다. 실패하거나 생략한 테스트는 사유와 영향 범위를 기록한다.

## 12. 보안 및 배포 규칙

**관련 문서** · [보안 정책 · 4. JWT 인증 및 HTTP 보안](./security-policy.md#4-jwt-인증-및-http-보안) · [기술 스택 · 3.3 보안](./tech-stack.md#33-보안) · [시스템 아키텍처 · 10. 개발 및 배포 환경](./architecture.md#10-개발-및-배포-환경) · [기술 스택 · 9. 배포·운영](./tech-stack.md#9-배포운영)

.env, 키 파일, 로컬 AI 설정(.claude/, CLAUDE.local.md, .omc/)은 커밋 금지. .env.example에는 키 이름과 안전한 예시만. 비밀값 유출 시 즉시 폐기/재발급하고 팀에 알린다. 프론트 VITE_ 변수는 공개되므로 비밀값 금지. 운영자 issuer+sub 사전 등록, 공통 Google OAuth/OIDC 로그인, JWT Stateless 인증, 요청 위조 방지 및 STOMP 권한, 위젯 CSP 및 단기 파일 URL은 보안 문서에 따라 구현한다. JWT 저장·만료·갱신·폐기 및 요청 위조 방지 세부 정책은 권한 및 보안정책에서 확정한다. 서명 URL 자체도 로그에 남기지 않는다.

첫 주 HTTPS 및 배포 기반 구축. PR CI, v* 태그 또는 수동 실행 배포, GHCR, EC2 Compose, 헬스체크. 이전 이미지 롤백과 DB 마이그레이션 복구는 별개다. 운영 배포 전 보안 점검 및 AWS 예산 알림, 배포 후 공개 주소에서 MVP QA 재확인. 운영 데이터에 대한 임의 삭제/초기화 금지. 상세 배포 명령은 배포 가이드에서 확정한다.

## 13. 협업 및 AI 활용

매일 어제/오늘/막힌 것 3줄 공유 제안. 공지/잡담/알림 채널 구분, 기능 담당자 보드 기록. 공통 헤더·인증·HTTP·DB 마이그레이션 등 공유 파일 변경은 먼저 알리고 담당자와 조율한다. 문서 충돌은 담당자와 합의 후 원본 수정한다.

AI 작업 요청에는 이슈 번호, 기능 ID, 기준 문서, 변경 범위, 완료 기준을 제공한다. 범위 밖 변경 필요 시 중단하고 사람에게 확인한다. AI 결과는 사람이 검토·승인한다. AI는 비밀값 접근·운영 배포·머지·이슈 변환을 임의 수행하지 않는다. 실제 테스트 결과를 꾸미지 않는다. CLAUDE.md에는 본 문서와 기준 docs 링크를 기록하고 규칙을 중복 복사하지 않는다.

## 14. 초기 세팅 체크리스트

2026-12-14 dev 기준 점검 결과.

- [x] 저장소/보드/마일스톤/라벨/Ruleset 생성 및 권한 확인 (dev·main ruleset, `approval-rule`)
- [x] 폴더 구조 및 기본 패키지명 합의 (`com.ragdesk.platform`, 2장)
- [x] 버전·lockfile·Wrapper·Compose 고정
- [x] 린터/CI 실제 실행 확인 — 포맷터(Spotless)·pre-commit은 도입하지 않기로 함
- [x] 공통 예외/응답/로깅(요청 ID)/인증 기반 (#10)
- [x] Docker MySQL 8.4 및 Flyway/Testcontainers 검증 (#22)
- [x] Fake 외부 서비스(AI·PG·저장소) 및 로컬 시드 데이터
- [x] HTTPS·OAuth·AI PoC(#23·#10·#12), PG 웹훅(#13·#38, 배포 서버 통합 테스트에서 확인 — 2026-12-27 갱신)
- [x] .gitignore/.env.example/README/PR 템플릿

## 15. 미확정 사항 및 변경 이력

저장소 이름·기본 Java 패키지·기술 버전·운영 스키마 검증 설정(validate)은 확정했고, 포맷 엔진(Spotless)·pre-commit 훅은 도입하지 않기로 했다(2026-12-14 실제 세팅 기준). 프론트 테스트 도구, AI 사용 공개 범위는 미정이다. 일일 공유는 GitHub Discussions 업무일지(`daily-log` 템플릿, `daily-log-digest` 워크플로)로 운영한다. PG 등 PRD C 항목은 [PRD 9장](./prd.md#9-미확정-사항-및-기술-검증-항목) 기준을 따른다(C-01·C-04·C-10~C-12 확정, C-03 사실상 확정, C-05~C-07 테스트 채널 검증 완료).

2026-12-02 v0.8: 인터뷰 7개 A안 반영, 고정 PRD의 JWT 및 MySQL 기준 적용, 세부 업무 계약 분리. 기존 원문은 이관 목록에 보존. 실제 저장소 설정·CI 실행 및 전수 정합성 검증은 수행하지 않았다.

2026-12-27 v3: dev 최신 구조 대조. 2장 폴더(board·widget·features), 4장 빈 엔티티 해소, 7장 운영 PG, 10장 빌드 명령, 14장 PG 웹훅 확인, 15장 C 항목 상태 갱신.

2026-12-14 v2: dev 저장소 실제 세팅 대조. 2장 실제 폴더·패키지, 3장 `.editorconfig`·Prettier(Spotless 미도입), 4장 빈 엔티티 현황·구현에서 굳어진 규칙, 7장 환경표, 10장 실제 CI 명령, 14장 점검 결과, 15장 미확정 항목 갱신.

2026-12-08 v1: 12장 배포 문구의 "수동 승인"을 "수동 실행"으로 수정(#23 배포 트리거 확정), 15장 C 항목 상태를 PRD 9장 기준으로 갱신.
