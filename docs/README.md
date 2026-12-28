# 설계 문서 위치 목록

> 설계 문서를 어디서 찾는지 정리한 목록입니다. 링크는 `docs/` 안에서 쓰는 상대 경로입니다.
> 이슈 본문에 링크를 넣을 때는 앞에 `https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/` 를 붙입니다.
> 이슈·브랜치·커밋·PR 규칙은 [git-workflow.md](git-workflow.md)를 봅니다.
> 2026-12-14: dev 코드·설정 대조와 팀 제안으로 문서 내용을 갱신했습니다. 문서 파일 이름에서 `_V숫자`를 없애고 `api.md`처럼 원래 이름만 쓰며, 문서 버전은 각자 로컬 환경에서만 표시합니다. 개정 목록은 [5장](#5-문서-버전-현황-2026-12-14)을 봅니다.
> 2026-12-27: dev 최신 코드(2026-12-25 저녁)와 통합 테스트(1~3차)·위젯 테스트 결과, 이슈 #281 반영 요청으로 문서를 다시 갱신했습니다. 제목과 ID는 그대로이며, 제목에 남은 옛 날짜는 링크를 지키려고 바꾸지 않은 것입니다.

## 1. 문서 11종 (+ 운영 문서 2종)

| 문서 | 무엇을 보나 | 주요 ID |
|---|---|---|
| [prd.md](prd.md) | 무엇을 만드나 — 요구사항, 완료 기준, 우선순위, 미확정 항목 | `AC-n`, `C-n` |
| [functional-spec.md](functional-spec.md) | 기능별 입력·처리·출력·예외 | `F-XXX-nnn` |
| [business-rules.md](business-rules.md) | 업무 정책, 상태 전이, 시나리오 | `BR-XXX-nn`, `ST-nn`, `SC-nn` |
| [architecture.md](architecture.md) | 시스템 구성, 모듈 경계, RAG·질문 처리 구조 | — |
| [detailed-design.md](detailed-design.md) | 클래스·서비스 계약, 잠금 순서, 의사코드 | — |
| [erd.md](erd.md) | 테이블 35개(게시판 2개 포함) + JWT 부록 `member_auth_sessions` 컬럼·제약 (Flyway V2·V3로 33개 생성, 실제 DDL·엔티티 현황은 부록 B) | 테이블 이름 |
| [api.md](api.md) | REST·STOMP 경로, 요청·응답, 오류 코드 (3장 구현 열, 부록 B 구현 차이, 부록 C 게시판) | `API-nn-nn` |
| [screens.md](screens.md) | 화면 목록·이동·상태별 버튼 | `P/C/O/N/V` + 번호 |
| [design-guide.md](design-guide.md) | 디자인 철학, 색상·글꼴·형태 기준, 화면을 만들 때 지킬 것 | — |
| [security-policy.md](security-policy.md) | 역할·권한, 인증, 보안 검증, 미결정 회의 안건 | `SEC-nn` |
| [conventions.md](conventions.md) | 코드·Git·리뷰·테스트 규칙 | — |
| [tech-stack.md](tech-stack.md) | 기술 선택과 이유, 실제 버전 | — |
| [deploy.md](deploy.md) | 배포·롤백·운영 `.env`·체크리스트 (운영 문서) | — |
| [search-eval-results.md](search-eval-results.md) | 검색 품질 평가 결과·근거 임계값 0.25 ·위젯 본 테스트와 알려진 한계 (운영 문서, #47·#193·#230) | — |
| [multi-turn-eval-results.md](multi-turn-eval-results.md) | 연속 질문(멀티 턴) 평가 결과 (운영 문서, #81·#364) | — |
| [portone-v2-validation-results.md](portone-v2-validation-results.md) | 포트원 V2 수동 승인·부분 취소·멱등성 검증 기록 (운영 문서, #13) | — |
| [integration-test-1-results.md](integration-test-1-results.md) · [2차](integration-test-2-results.md) · [3차](integration-test-3-results.md) | 배포 서버 통합 테스트 결과 — v0.1.3, v0.1.8, v0.1.9 (운영 문서) | — |

## 2. ID를 보면 어디로 가나

| ID | 위치 |
|---|---|
| `AC-n` 완료 기준 | [prd.md 5장](prd.md#5-완료-기준) |
| `C-n` 미확정·검증 항목 | [prd.md 9장](prd.md#9-미확정-사항-및-기술-검증-항목) |
| `BR-XXX-nn` 업무 규칙 | [business-rules.md 2장 (영역별 표)](business-rules.md#2-업무-규칙) |
| `ST-nn` 상태 전이 | [business-rules.md 4장](business-rules.md#4-상태-전이-설계-논리-상태) |
| `SC-nn` 시나리오 | [business-rules.md 5장](business-rules.md#5-기존-sc-식별자-매핑) |
| `SEC-nn` 보안 검증 | [security-policy.md 12장](security-policy.md#12-보안-검증-및-추적) |
| `API-nn-nn` 전체 목록 | [api.md 3장](api.md#3-전체-api-목록) |
| 화면 ID 전체 목록 | [screens.md 3장](screens.md#3-전체-화면-목록) |
| 오류 코드 | [api.md 15장](api.md#15-오류-코드) |
| `F-XXX-nnn` 기능 | functional-spec.md 의 같은 이름 제목 (아래 3장에 링크) |

## 3. 모듈(패키지)별 문서 위치

모듈 이름은 `architecture.md` 4장 기준입니다. 새 패키지·기능을 시작할 때 해당 표의 문서를 먼저 봅니다.

### account — 회원·로그인·워크스페이스·탈퇴

| 구분 | 위치 |
|---|---|
| 기능 | [F-ACC-001](functional-spec.md#f-acc-001-서비스-소개-p0) · [F-ACC-002](functional-spec.md#f-acc-002-공통-google-로그인-p0) · [F-ACC-003](functional-spec.md#f-acc-003-필수정보-및-워크스페이스-p0) · [F-ACC-004](functional-spec.md#f-acc-004-운영자-로그인-p0) · [F-ACC-005](functional-spec.md#f-acc-005-회원정보-수정-p1) · [F-ACC-006](functional-spec.md#f-acc-006-회원-탈퇴-p1) · [F-ACC-007](functional-spec.md#f-acc-007-일반-가입로그인-p3-제외) |
| 업무 규칙 | [2.1 계정 및 탈퇴](business-rules.md#21-계정-및-탈퇴) |
| 테이블 | [`members`](erd.md#41-members--acc) · [`workspaces`](erd.md#42-workspaces--acc) · [`member_auth_sessions` (JWT 부록)](erd.md#member_auth_sessions) |
| API 장 | [4. 계정 및 인증 API](api.md#4-계정-및-인증-api) |
| API | [API-02-01](api.md#api-02-01--get-oauth2authorizationgoogle-루트) · [API-02-02](api.md#api-02-02--get-loginoauth2codegoogle-루트) · [API-02-03](api.md#api-02-03--get-authcsrf) · [API-02-04](api.md#api-02-04--get-me) · [API-02-05](api.md#api-02-05--put-meprofile) · [API-02-06](api.md#api-02-06--post-authlogout) · [API-02-07](api.md#api-02-07--patch-meprofile) · [API-02-08](api.md#api-02-08--get-mewithdrawal-eligibility) · [API-02-09](api.md#api-02-09--post-mewithdrawal) · [API-02-10 `POST /auth/refresh` (JWT 부록)](api.md#부록-jwt-인증-api-계약) |
| 상세설계 | [3. 인증·인가 및 회원 관리](detailed-design.md#3-인증인가-및-회원-관리) · [부록: JWT 발급·회전 및 연결 폐기](detailed-design.md#jwt-발급회전-및-연결-폐기) |
| 화면 | P01 · P02 · P04 · C16 |
| 보안 | [3. 계정 및 인증 (계정 식별 및 인증)](security-policy.md#3-계정-및-인증-계정-식별-및-인증) · [4. JWT 인증 및 HTTP 보안](security-policy.md#4-jwt-인증-및-http-보안) · [부록. JWT 인증 적용 기준](security-policy.md#부록-jwt-인증-적용-기준) |

### application — 제작 신청·자료 제출·견적·PDF 교체

| 구분 | 위치 |
|---|---|
| 기능 | [F-APP-001](functional-spec.md#f-app-001-제작-신청-p0) · [F-APP-002](functional-spec.md#f-app-002-자료-제출-요청-p0) · [F-APP-003](functional-spec.md#f-app-003-자료-제출-p0) · [F-APP-004](functional-spec.md#f-app-004-자료-조회검토-p0) · [F-APP-005](functional-spec.md#f-app-005-보완-요청재제출-p0) · [F-APP-006](functional-spec.md#f-app-006-신청-취소-p0) · [F-APP-007](functional-spec.md#f-app-007-운영자-제작-상세-p0) · [F-QUO-001](functional-spec.md#f-quo-001-견적-등록-p0) · [F-QUO-002](functional-spec.md#f-quo-002-견적-동의-p0) · [F-QUO-003](functional-spec.md#f-quo-003-견적-변경만료재안내-p0) · [F-REP-001](functional-spec.md#f-rep-001-pdf-교체-신청-p1) · [F-REP-002](functional-spec.md#f-rep-002-교체-견적결제생성-p1) · [F-REP-003](functional-spec.md#f-rep-003-교체-승인버전-전환-p1) |
| 업무 규칙 | [2.2 제작 신청](business-rules.md#22-제작-신청) · [2.3 상담 및 자료 제출](business-rules.md#23-상담-및-자료-제출) · [2.4 견적](business-rules.md#24-견적) · [2.8 유료 PDF 교체](business-rules.md#28-유료-pdf-교체) |
| 테이블 | [`production_jobs`](erd.md#48-production_jobs--apprep) · [`submissions`](erd.md#49-submissions--app) · [`test_questions`](erd.md#410-test_questions--appgen) · [`quotes`](erd.md#411-quotes--quo) · [`work_events`](erd.md#431-work_events--appchat) |
| API 장 | [5. 제작·자료·견적 API](api.md#5-제작자료견적-api) |
| API | [API-03-01](api.md#api-03-01--post-production-jobs) · [API-03-02](api.md#api-03-02--get-production-jobs) · [API-03-03](api.md#api-03-03--get-production-jobsjobid) · [API-03-04](api.md#api-03-04--post-production-jobsjobidsubmission-request) · [API-03-05](api.md#api-03-05--post-production-jobsjobidsubmissions) · [API-03-06](api.md#api-03-06--get-production-jobsjobidsubmissions) · [API-03-07](api.md#api-03-07--get-submissionssubmissionidfile) · [API-03-08](api.md#api-03-08--put-submissionssubmissionidtest-questions) · [API-03-09](api.md#api-03-09--post-production-jobsjobidrevision-request) · [API-03-10](api.md#api-03-10--post-production-jobsjobidpaid-revision-complete) · [API-03-11](api.md#api-03-11--post-production-jobsjobidcancel) · [API-03-12](api.md#api-03-12--post-production-jobsjobidquotes) · [API-03-13](api.md#api-03-13--get-production-jobsjobidquotes) · [API-03-14](api.md#api-03-14--post-quotesquoteidagree) · [API-03-15](api.md#api-03-15--post-botsbotidreplacement-jobs) |
| 상세설계 | [4. 제작·자료 제출·견적](detailed-design.md#4-제작자료-제출견적) |
| 화면 | C02 · C04 · C05 · C13 · O02 · O03 · O05 · O06 |
| 보안 | [5. 리소스 소유권 및 업무 상태](security-policy.md#5-리소스-소유권-및-업무-상태) |

### payment — 결제·PG·환불

| 구분 | 위치 |
|---|---|
| 기능 | [F-PAY-001](functional-spec.md#f-pay-001-제작-주문-및-결제-p0) · [F-PAY-002](functional-spec.md#f-pay-002-결제-검증웹훅-p0) · [F-PAY-003](functional-spec.md#f-pay-003-최소-결제-조회-p0) · [F-PAY-004](functional-spec.md#f-pay-004-전체-결제환불-내역-p1) · [F-PAY-005](functional-spec.md#f-pay-005-지연-결제-복구-p0) · [F-REF-001](functional-spec.md#f-ref-001-최초-제작-환불-신청-p0) · [F-REF-002](functional-spec.md#f-ref-002-환불-승인pg-처리-공통-p0) · [F-REF-003](functional-spec.md#f-ref-003-최초-환불-및-예외-토큰-정산-p0) · [F-REF-004](functional-spec.md#f-ref-004-일반-토큰-환불-p1) · [F-REF-005](functional-spec.md#f-ref-005-교체-환불-p1) |
| 업무 규칙 | [2.5 결제](business-rules.md#25-결제) · [2.10 환불 및 정산](business-rules.md#210-환불-및-정산) · [3.1 최초 환불 정산 (BR-REF-05/06)](business-rules.md#31-최초-환불-정산-br-ref-0506) · [3.2 지연 결제 (BR-PAY-02)](business-rules.md#32-지연-결제-br-pay-02) |
| 테이블 | [`payment_orders`](erd.md#412-payment_orders--pay) · [`payments`](erd.md#413-payments--pay) · [`pg_events`](erd.md#414-pg_events--pay) · [`refund_requests`](erd.md#427-refund_requests--ref) · [`refund_items`](erd.md#428-refund_items--ref) · [`refund_attempts`](erd.md#429-refund_attempts--ref) |
| API 장 | [6. 결제 및 PG API](api.md#6-결제-및-pg-api) · [10. 환불 API](api.md#10-환불-api) |
| API | [API-04-01](api.md#api-04-01--post-quotesquoteidpayment-orders) · [API-04-02](api.md#api-04-02--get-token-products) · [API-04-03](api.md#api-04-03--post-botsbotidtoken-orders) · [API-04-04](api.md#api-04-04--get-payment-ordersorderid) · [API-04-05](api.md#api-04-05--post-payment-ordersorderidconfirm) · [API-04-06](api.md#api-04-06--post-webhooksportone) · [API-04-07](api.md#api-04-07--get-payments) · [API-04-08](api.md#api-04-08--get-paymentspaymentid) · [API-04-09](api.md#api-04-09--post-adminpayment-ordersorderidreconcile) · [API-07-01](api.md#api-07-01--post-paymentspaymentidrefund-requests) · [API-07-02](api.md#api-07-02--get-refund-requests) · [API-07-03](api.md#api-07-03--get-refund-requestsrefundid) · [API-07-04](api.md#api-07-04--post-refund-requestsrefundidcancel) · [API-07-05](api.md#api-07-05--post-refund-requestsrefundidapprove) · [API-07-06](api.md#api-07-06--post-refund-requestsrefundidreject) · [API-07-07](api.md#api-07-07--post-refund-itemsitemidreconcile) · [API-07-08](api.md#api-07-08--post-refund-itemsitemidretry) |
| 상세설계 | [6. 결제 및 PG 연동](detailed-design.md#6-결제-및-pg-연동) · [11. 환불 및 정산](detailed-design.md#11-환불-및-정산) |
| 화면 | C06 · C10 · C11 · C12 · O08 · O09 · O10 |
| 보안 | [9. 결제·토큰·환불 보안](security-policy.md#9-결제토큰환불-보안) |

### knowledge — RAG 생성·청킹·임베딩·검색·자동 테스트·검수

| 구분 | 위치 |
|---|---|
| 기능 | [F-GEN-001](functional-spec.md#f-gen-001-생성-작업-등록실행-p0) · [F-GEN-002](functional-spec.md#f-gen-002-pdf-추출청킹-p0) · [F-GEN-003](functional-spec.md#f-gen-003-임베딩색인-p0) · [F-GEN-004](functional-spec.md#f-gen-004-하이브리드-검색-p0) · [F-GEN-005](functional-spec.md#f-gen-005-자동-테스트-p0) · [F-GEN-006](functional-spec.md#f-gen-006-설정-조정재테스트-p0) · [F-GEN-007](functional-spec.md#f-gen-007-실패-재시도-p0) · [F-GEN-008](functional-spec.md#f-gen-008-검수-채팅근거-조회-p0) · [F-GEN-009](functional-spec.md#f-gen-009-결제-후-보완-p0) · [F-GEN-010](functional-spec.md#f-gen-010-최초-최종-승인-p0) · [F-GEN-011](functional-spec.md#f-gen-011-제작-불가-판정-p0) · [F-OPS-008 (P2)](functional-spec.md#f-ops-008-검색-인덱스-개선-p2) |
| 업무 규칙 | [2.6 RAG 생성 및 검수](business-rules.md#26-rag-생성-및-검수) |
| 테이블 | [`knowledge_versions`](erd.md#415-knowledge_versions--gen) · [`generation_runs`](erd.md#416-generation_runs--gen) · [`chunks`](erd.md#417-chunks--gen) · [`test_runs`](erd.md#419-test_runs--gen) · [`test_results`](erd.md#420-test_results--gen) |
| API 장 | [7. RAG 생성·검수 API](api.md#7-rag-생성검수-api) |
| API | [API-05-01](api.md#api-05-01--get-production-jobsjobidgeneration-runs) · [API-05-02](api.md#api-05-02--post-production-jobsjobidgeneration-retry) · [API-05-03](api.md#api-05-03--get-production-jobsjobidtest-runs) · [API-05-04](api.md#api-05-04--get-test-runsrunid) · [API-05-05](api.md#api-05-05--put-production-jobsjobidcandidate-settings) · [API-05-06](api.md#api-05-06--post-production-jobsjobidtest-runs) · [API-05-07](api.md#api-05-07--post-production-jobsjobidinspection-questions) · [API-05-08](api.md#api-05-08--post-production-jobsjobidapprove) · [API-05-09](api.md#api-05-09--post-production-jobsjobidimpossible) · [API-05-10](api.md#api-05-10--post-production-jobsjobidimpossible-withdrawal) |
| 상세설계 | [7. RAG 생성 및 자동 테스트](detailed-design.md#7-rag-생성-및-자동-테스트) · [8. 검색 및 답변 생성 알고리즘](detailed-design.md#8-검색-및-답변-생성-알고리즘) · [검색 인덱스 개선 설계 (P2)](detailed-design.md#검색-인덱스-개선-설계-p2-2026-12-15) |
| 화면 | O07 |
| 보안 | [8. PDF 및 RAG 보안](security-policy.md#8-pdf-및-rag-보안) |

### chatbot — 챗봇 관리·설치·도메인·위젯 질문·캐시

| 구분 | 위치 |
|---|---|
| 기능 | [F-BOT-001](functional-spec.md#f-bot-001-챗봇-목록상태-p0) · [F-BOT-002](functional-spec.md#f-bot-002-설치-코드안내-p0) · [F-BOT-003](functional-spec.md#f-bot-003-허용-도메인-관리-p0) · [F-BOT-004](functional-spec.md#f-bot-004-위젯-인증요청-제한-p0) · [F-BOT-005](functional-spec.md#f-bot-005-자료-기반-답변-처리-p0) · [F-BOT-006](functional-spec.md#f-bot-006-활성화비활성화-p0) · [F-BOT-007](functional-spec.md#f-bot-007-기본정보디자인-수정-p1) · [F-BOT-008](functional-spec.md#f-bot-008-제한형-멀티-턴-p0) · [F-BOT-009](functional-spec.md#f-bot-009-임시-맥락-관리-p0) · [F-BOT-010](functional-spec.md#f-bot-010-방문자-위젯-ui-p0) · [F-BOT-011](functional-spec.md#f-bot-011-동시-ai-처리-제한-p0) · [F-CACHE-001](functional-spec.md#f-cache-001-일치-캐시-조회저장-p2) · [F-CACHE-002](functional-spec.md#f-cache-002-캐시-만료무효화-p2) |
| 업무 규칙 | [2.7 챗봇 설치 및 방문자 질문](business-rules.md#27-챗봇-설치-및-방문자-질문) · [2.14 답변 캐시](business-rules.md#214-답변-캐시) |
| 테이블 | [`bots`](erd.md#43-bots--bot) · [`bot_settings`](erd.md#418-bot_settings--botgen) · [`bot_origins`](erd.md#421-bot_origins--bot) · [`answer_cache`](erd.md#432-answer_cache-p2--cache) |
| API 장 | [8. 챗봇 관리 및 위젯 API](api.md#8-챗봇-관리-및-위젯-api) |
| API | [API-06-01](api.md#api-06-01--get-bots) · [API-06-02](api.md#api-06-02--get-botsbotid) · [API-06-03](api.md#api-06-03--get-botsbotidinstallation) · [API-06-04](api.md#api-06-04--get-botsbotidorigins) · [API-06-05](api.md#api-06-05--post-botsbotidorigins) · [API-06-06](api.md#api-06-06--delete-botsbotidoriginsoriginid) · [API-06-07](api.md#api-06-07--put-botsbotidactivation) · [API-06-08](api.md#api-06-08--patch-botsbotidsettings) · [API-06-11](api.md#api-06-11--get-widgetloaderjs-루트) · [API-06-12](api.md#api-06-12--get-widgetpublicid-루트) · [API-06-13](api.md#api-06-13--post-widgetpublicidsessions) · [API-06-14](api.md#api-06-14--post-widgetpublicidquestions) |
| 상세설계 | [9. 방문자 질문 및 멀티 턴](detailed-design.md#9-방문자-질문-및-멀티-턴) · [12. 위젯·PDF 교체·캐시](detailed-design.md#12-위젯pdf-교체캐시) |
| 화면 | C01 · C07 · C08 · C15 · V01 |
| 보안 | [6. 위젯 및 방문자 접근](security-policy.md#6-위젯-및-방문자-접근) |

### token — 토큰 지갑·충전·예약·차감·원장

| 구분 | 위치 |
|---|---|
| 기능 | [F-TOK-001](functional-spec.md#f-tok-001-지갑기본-토큰-지급-p0) · [F-TOK-002](functional-spec.md#f-tok-002-충전-p0) · [F-TOK-003](functional-spec.md#f-tok-003-예약확정반환-p0) · [F-TOK-004](functional-spec.md#f-tok-004-만료-예약-회수-p0) · [F-TOK-005](functional-spec.md#f-tok-005-잔액-및-거래-이력-p0) · [F-TOK-006](functional-spec.md#f-tok-006-부족-알림일별-사용량-p1) |
| 업무 규칙 | [2.9 서비스 토큰](business-rules.md#29-서비스-토큰) |
| 테이블 | [`token_wallets`](erd.md#422-token_wallets--tok) · [`token_lots`](erd.md#423-token_lots--tok) · [`token_reservations`](erd.md#424-token_reservations--tok) · [`token_ledger`](erd.md#425-token_ledger--tok) |
| API 장 | [9. 토큰 API](api.md#9-토큰-api) |
| API | [API-06-09](api.md#api-06-09--get-botsbotidwallet) · [API-06-10](api.md#api-06-10--get-botsbotidtoken-ledger) |
| 상세설계 | [10. 토큰 및 동시성 제어](detailed-design.md#10-토큰-및-동시성-제어) |
| 화면 | C09 · C10 |
| 보안 | [9. 결제·토큰·환불 보안](security-policy.md#9-결제토큰환불-보안) |

### support — 상담 채팅·담당자·업무 카드·STOMP

| 구분 | 위치 |
|---|---|
| 기능 | [F-CHAT-001](functional-spec.md#f-chat-001-상담방-목록입장-p0) · [F-CHAT-002](functional-spec.md#f-chat-002-텍스트-송수신-p0) · [F-CHAT-003](functional-spec.md#f-chat-003-재접속-복구-p0) · [F-CHAT-004](functional-spec.md#f-chat-004-업무-카드-p0) · [F-CHAT-005](functional-spec.md#f-chat-005-읽음미확인-수-p1) · [F-CHAT-006](functional-spec.md#f-chat-006-이전-메시지검색-p1) · [F-CHAT-007](functional-spec.md#f-chat-007-일반-문의-생성종료-p1) · [F-CHAT-008](functional-spec.md#f-chat-008-담당-운영자-이관-p0) |
| 업무 규칙 | [2.11 실시간 채팅](business-rules.md#211-실시간-채팅) |
| 테이블 | [`support_rooms`](erd.md#44-support_rooms--chat) · [`support_messages`](erd.md#45-support_messages--chat) · [`support_assignments`](erd.md#46-support_assignments--chat) · [`support_read_states`](erd.md#47-support_read_states-p1--chat) |
| API 장 | [11. 상담 REST API](api.md#11-상담-rest-api) · [12. WebSocket/STOMP 계약](api.md#12-websocketstomp-계약) |
| API | [API-08-01](api.md#api-08-01--get-support-rooms) · [API-08-02](api.md#api-08-02--get-support-roomsroomid) · [API-08-03](api.md#api-08-03--get-support-roomsroomidmessages) · [API-08-04](api.md#api-08-04--get-support-roomsroomidwork-events) · [API-08-05](api.md#api-08-05--get-adminassignment-targets) · [API-08-06](api.md#api-08-06--post-support-roomsroomidtransfer) · [API-08-07](api.md#api-08-07--post-support-roomsroomidforce-transfer) · [API-08-08](api.md#api-08-08--post-support-roomsgeneral) · [API-08-09](api.md#api-08-09--post-support-roomsroomidclose) · [API-08-10](api.md#api-08-10--put-support-roomsroomidread) |
| 상세설계 | [5. 상담 및 담당자 관리](detailed-design.md#5-상담-및-담당자-관리) |
| 화면 | C03 · C04 · C14 · O04 · O12 · O13 |
| 보안 | [7. 상담 WebSocket/STOMP](security-policy.md#7-상담-websocketstomp) |

### notification — 사이트 알림·폴링

| 구분 | 위치 |
|---|---|
| 기능 | [F-NOT-001](functional-spec.md#f-not-001-핵심-사이트-알림-p0) · [F-NOT-002](functional-spec.md#f-not-002-알림-목록폴링-p0) · [F-NOT-003](functional-spec.md#f-not-003-전체-알림읽음이동-p1) |
| 업무 규칙 | [2.12 사이트 알림](business-rules.md#212-사이트-알림) · [3.3 알림 및 운영 화면 업무 조건](business-rules.md#33-알림-및-운영-화면-업무-조건) |
| 테이블 | [`notifications`](erd.md#430-notifications--not) |
| API 장 | [13. 알림 및 통계 API](api.md#13-알림-및-통계-api) |
| API | [API-09-01](api.md#api-09-01--get-notifications) · [API-09-02](api.md#api-09-02--get-notificationsunread-count) · [API-09-03](api.md#api-09-03--post-notificationsacknowledge) · [API-09-04](api.md#api-09-04--put-notificationsidread) · [API-09-05](api.md#api-09-05--put-notificationsread-all) |
| 상세설계 | [13. 알림 및 통계](detailed-design.md#13-알림-및-통계) |
| 화면 | N01 |

### statistics — 질문 결과 기록·대시보드·통계

| 구분 | 위치 |
|---|---|
| 기능 | [F-STAT-001](functional-spec.md#f-stat-001-운영자-대기-업무-p0) · [F-STAT-002](functional-spec.md#f-stat-002-질문-결과-기록-p0) · [F-STAT-003](functional-spec.md#f-stat-003-클라이언트-대시보드-p1) · [F-STAT-004](functional-spec.md#f-stat-004-운영자-대시보드-p1) |
| 업무 규칙 | [2.13 대시보드 및 통계](business-rules.md#213-대시보드-및-통계) |
| 테이블 | [`question_outcomes`](erd.md#426-question_outcomes--stat) |
| API 장 | [13. 알림 및 통계 API](api.md#13-알림-및-통계-api) |
| API | [API-09-06](api.md#api-09-06--get-admindashboardpending) · [API-09-07](api.md#api-09-07--get-dashboard) · [API-09-08](api.md#api-09-08--get-admindashboard) · [API-09-09](api.md#api-09-09--get-adminmembers) · [API-09-10](api.md#api-09-10--get-adminbots) |
| 상세설계 | [13. 알림 및 통계](detailed-design.md#13-알림-및-통계) |
| 화면 | O01 · O11 · O14 · O15 · C17 |

### global (공통) — 보안·오류·배포·품질·데이터 보관

| 구분 | 위치 |
|---|---|
| 기능 | [F-OPS-001](functional-spec.md#f-ops-001-권한보안-공통-p0) · [F-OPS-002](functional-spec.md#f-ops-002-검색-품질-평가-p0) · [F-OPS-003](functional-spec.md#f-ops-003-배포ci백업-p0) · [F-OPS-004](functional-spec.md#f-ops-004-기본-접근성위젯-반응형-p0) · [F-OPS-005](functional-spec.md#f-ops-005-성능부하-검증-p1) · [F-OPS-006](functional-spec.md#f-ops-006-브라우저클라이언트-반응형-p1) · [F-OPS-007](functional-spec.md#f-ops-007-보관-기간-관리-p1) |
| 업무 규칙 | [2.15 데이터 보관](business-rules.md#215-데이터-보관) · [2.16 운영 및 품질](business-rules.md#216-운영-및-품질) |
| 테이블 | [`deletion_tombstones`](erd.md#433-deletion_tombstones-p3--ops) |
| API 장 | [1. API 설계 원칙](api.md#1-api-설계-원칙) · [2. 공통 요청·응답 계약](api.md#2-공통-요청응답-계약) · [15. 오류 코드](api.md#15-오류-코드) |
| API | — |
| 상세설계 | [1. 구현 원칙 및 공통 계약](detailed-design.md#1-구현-원칙-및-공통-계약) · [14. 비동기 실행 및 장애 복구](detailed-design.md#14-비동기-실행-및-장애-복구) · [16. 트랜잭션 및 잠금 순서](detailed-design.md#16-트랜잭션-및-잠금-순서) |
| 화면 | — |
| 보안 | [1. 적용 원칙](security-policy.md#1-적용-원칙) · [5. 리소스 소유권 및 업무 상태](security-policy.md#5-리소스-소유권-및-업무-상태) · [11. 인프라·비밀값·감사](security-policy.md#11-인프라비밀값감사) · [12. 보안 검증 및 추적](security-policy.md#12-보안-검증-및-추적) |

### board — 게시판·공지·이벤트 (설계, 2026-12-15)

| 구분 | 위치 |
|---|---|
| 기능 | [F-BRD-001](functional-spec.md#f-brd-001-공지-목록상세-조회-p0) · [F-BRD-002](functional-spec.md#f-brd-002-공지-작성수정삭제-p0) · [F-BRD-003](functional-spec.md#f-brd-003-댓글-작성삭제-p0) · [F-BRD-004](functional-spec.md#f-brd-004-글별-댓글-허용-설정-p0) · [F-BRD-005](functional-spec.md#f-brd-005-이벤트-게시글-p2) |
| 업무 규칙 | [2.17 게시판](business-rules.md#217-게시판) |
| 테이블 | [`board_posts`·`board_comments` ](erd.md#435-게시판-설계) |
| API 장 | [부록 C. 게시판 API 설계](api.md#부록-c-게시판-api-설계-2026-12-15) |
| API | [API-10-01](api.md#api-10-01--get-boardposts) · [API-10-02](api.md#api-10-02--get-boardpostspostid) · [API-10-03](api.md#api-10-03--post-adminboardposts) · [API-10-04](api.md#api-10-04--put-adminboardpostspostid) · [API-10-05](api.md#api-10-05--delete-adminboardpostspostid) · [API-10-06](api.md#api-10-06--get-boardpostspostidcomments) · [API-10-07](api.md#api-10-07--post-boardpostspostidcomments) · [API-10-08](api.md#api-10-08--delete-boardcommentscommentid) |
| 상세설계 | [부록 C. 게시판 설계](detailed-design.md#부록-c-게시판-설계-2026-12-15) |
| 화면 | C18 · O16 · O17 |
| 보안 | [2. 역할 및 접근 권한](security-policy.md#2-역할-및-접근-권한) · [12. 보안 검증 및 추적](security-policy.md#12-보안-검증-및-추적) (SEC-14) |

## 4. 모듈을 가로지르는 문서

| 주제 | 위치 |
|---|---|
| 모듈 책임·호출 관계 | [4. 업무 모듈 설계](architecture.md#4-업무-모듈-설계) |
| 모듈 간 서비스 계약·구현 순서 | [2. 모듈 구조 및 서비스 의존성](detailed-design.md#2-모듈-구조-및-서비스-의존성) |
| 동시성·데이터 무결성 | [9. 동시성 및 데이터 무결성](architecture.md#9-동시성-및-데이터-무결성) |
| 트랜잭션·잠금 순서 | [16. 트랜잭션 및 잠금 순서](detailed-design.md#16-트랜잭션-및-잠금-순서) |
| 비동기 작업·장애 복구 | [14. 비동기 실행 및 장애 복구](detailed-design.md#14-비동기-실행-및-장애-복구) |
| 공통 요청·응답 계약 | [2. 공통 요청·응답 계약](api.md#2-공통-요청응답-계약) |
| 테스트 추적 | [17. 테스트 및 기능 추적](detailed-design.md#17-테스트-및-기능-추적) |
| 검색 품질 평가 결과 (#47) | [search-eval-results.md](search-eval-results.md) |
| 연속 질문 평가 결과 (#81) | [multi-turn-eval-results.md](multi-turn-eval-results.md) |
| 포트원 검증 기록 (#13) | [portone-v2-validation-results.md](portone-v2-validation-results.md) |
| 통합 테스트 결과 | [1차](integration-test-1-results.md) · [2차](integration-test-2-results.md) · [3차](integration-test-3-results.md) |
| 통합 테스트 요약·P1 이슈 구현 상태 | [PRD 5장](prd.md#5-완료-기준) · [PRD 6장](prd.md#6-개발-범위-및-우선순위) |
| 규칙과 현재 구현이 다른 곳 | [업무 규칙 6장](business-rules.md#6-미확정-사항) |
| 배포 이력·서버 점검 결과 | [배포 가이드 5장](deploy.md#5-배포-흐름-태그) · [7장](deploy.md#7-확인-체크리스트-23-테스트-항목) |
| 기능·화면·규칙 추적 | [16. 기능·화면·업무 규칙 추적](api.md#16-기능화면업무-규칙-추적) |
| JWT 결정 사항 (C-12) | [보안 부록](security-policy.md#부록-jwt-인증-적용-기준) · [API 부록](api.md#부록-jwt-인증-api-계약) · [ERD 부록](erd.md#부록-jwt-인증-데이터-계약) · [상세설계 부록](detailed-design.md#부록-jwt방문자-질문충전-가격-처리) |
| JWT 회의 안건 결과 (결정은 위 부록) | [보안 14. 팀 회의 후 결정할 사항](security-policy.md#14-팀-회의-후-결정할-사항-jwt-안건-16-결정-완료) |
| 구현 현황 한눈에 보기 (2026-12-27 갱신) | [아키텍처 14장](architecture.md#14-구현-현황-2026-12-14-dev-기준) · [API 3장 구현 열](api.md#3-전체-api-목록) · [상세설계 부록 B](detailed-design.md#부록-b-구현-클래스-현황-2026-12-14-dev-기준) · [ERD 부록 B](erd.md#부록-b-실제-ddl-및-엔티티-구현-현황-2026-12-14-dev-기준) · [보안 부록 1차 구현 현황](security-policy.md#1차-구현-현황-2026-12-14-dev-10) |

## 5. 문서 버전 현황 (2026-12-14)

규칙: 파일 이름에는 버전을 붙이지 않습니다(`api.md`, `prd.md` 등). 문서를 고쳐도 이름은 그대로 두고 내용만 갱신하므로 이슈·PR·문서 안의 링크를 고칠 필요가 없습니다. 아래 "개정 번호"는 이번 갱신 후의 내용 기준이며 파일 이름과는 무관합니다(이전 내용은 Git 이력에서 확인).

**2026-12-27 개정** (dev 2026-12-25 저녁 코드 대조)

| 문서 | 파일 | 개정 번호 | 이번 개정 내용 |
|---|---|---|---|
| PRD | `prd.md` | V4 | 통합 테스트 요약, P1 이슈 구현 상태 표, 9장 C-02·C-05~C-10·C-12, 가격 산정 실험 계획 |
| 아키텍처 | `architecture.md` | V3 | PortOne 실제 연동, 회전·폐기, 검색 한계, 14장 구현 현황 전체 |
| 상세설계 | `detailed-design.md` | V3 | 장별 구현 메모(견적·결제·질문·환불·탈퇴), #281 결제 신호, 14장 스케줄러, 15장 화면 표, 부록 B·C |
| ERD | `erd.md` | V3 | Flyway V3, #281 업무 이력 키·대상 식별자, 엔티티 33개 매핑, 코드값 |
| API | `api.md` | V3 | 3장 구현 열, #281 `allowedActions`·업무 이력, 오류 코드, 알림 16종, 부록 B 전체 |
| 보안 정책 | `security-policy.md` | V3 | 회전·폐기·탈퇴 구현, 웹훅 서명, 12장 배포 서버 확인 항목, 부록 구현 현황 |
| 개발 컨벤션 | `conventions.md` | V3 | 폴더 구조, 빈 엔티티 해소, 빌드 명령 |
| 기술 스택 | `tech-stack.md` | V3 | 포트원 SDK·키, 위젯 빌드, 테스트 수, 결정 14·15 |
| 배포 가이드 | `deploy.md` | V2 | 결제 키 4개, 배포 이력(v0.1.9까지), 서버 점검 결과 |
| 기능명세 | `functional-spec.md` | V3 | 기능별 구현 상태 메모, F-OPS-008 새 개선 후보 |
| 업무 규칙 | `business-rules.md` | V2 | 게시판 확정값, "규칙과 현재 구현이 다른 곳" 표 |
| 화면 설계 | `screens.md` | V2 | 메뉴, 화면별 구현 메모, 통합 테스트에서 찾은 화면 문제 |
| 검색 평가 | `search-eval-results.md` | — | 7장 위젯 본 테스트와 알려진 한계 추가 |
| 멀티 턴 평가 | `multi-turn-eval-results.md` | — | 관련 링크 1곳 추가 |
| 포트원 검증 | `portone-v2-validation-results.md` | — | "예정" 항목의 현재 상태 추가 |
| 디자인 가이드 | `design-guide.md` | — | 새로 추가 (2026-12-22 팀 회의 공유본을 dev 구현과 대조) |
| 통합 테스트 결과 | `integration-test-1-results.md` · `integration-test-2-results.md` · `integration-test-3-results.md` | — | 새로 추가 |
| 문서 목록 | `README.md` | — | 문서 6개 추가, 이 표 추가 |

`git-workflow.md`는 배포 PR 제목 형식만 바꿨습니다(`[릴리스] v버전 dev → main`).

**2026-12-14 개정** (이전 기록)

| 문서 | 파일 | 개정 번호 | 이번 개정 내용 (dev 코드·설정 대조) |
|---|---|---|---|
| PRD | `prd.md` | V3 | 9장 C-03·C-10·C-12 상태, C-04 리전(시드니) / 게시판 3.12·AC-71~76·6장·8장·9장, 검색 인덱스 개선 3.13·AC-77 |
| 아키텍처 | `architecture.md` | V2 | 실제 버전·패키지(`global`)·JWT 구현·임계값·실행기·환경, 14장 구현 현황 / 게시판 모듈(설계), 7.1 검색 인덱스 개선 메모 |
| 상세설계 | `detailed-design.md` | V2 | 실제 패키지 트리·계약 표·장별 구현 메모·프론트 화면 주소, 부록 B 클래스 현황 / 팀 제안 #37·#38(6장 주문 검증) / 게시판 부록 C·15장 사이드 메뉴, 8장 검색 인덱스 개선 설계 |
| ERD | `erd.md` | V2 | Flyway V2 적용 상태, 부록 B 실제 DDL·엔티티·코드값 / 게시판 4.35(설계), 4.17·8장 검색 인덱스 개선 메모 |
| API | `api.md` | V2 | 3장 구현 열, 공통 인증·CSRF, 구현된 오류 코드, 부록 B 구현 차이 / 팀 제안 #36(03-02·03-03·14.2 DTO)·#37(03-12)·#37·#38(04-01) / 게시판 API-10·부록 C |
| 보안 정책 | `security-policy.md` | V2 | JWT 안건 결정 결과, 위젯·STOMP·파일 보안 구현, 부록 1차 구현 현황 / 게시판 권한·SEC-14 |
| 개발 컨벤션 | `conventions.md` | V2 | 실제 폴더·패키지, `.editorconfig`(Spotless 미도입), CI 명령, 구현에서 굳어진 규칙 |
| 기술 스택 | `tech-stack.md` | V2 | 실제 버전, 운영자 비밀번호 로그인 삭제, JWT·CSRF 결정, 미도입 도구, 리전/ 11장 결정 12(검색 인덱스 개선) |
| 배포 가이드 | `deploy.md` | V1 | 운영 `.env` 키(`SPRING_PROFILES_ACTIVE`·`WIDGET_BASE_URL`·AI 키), 체크리스트 |
| 기능명세 | `functional-spec.md` | V2 | 링크 대상 갱신 / 팀 제안 #37(F-QUO-001 선행 조건·처리 결과) / 게시판 2.15(F-BRD), F-OPS-008 검색 인덱스 개선(P2) |
| 업무 규칙 | `business-rules.md` | V1 | 링크 대상 갱신 / 팀 제안 #37(§2.4 견적 처리 순서 1단계) / 게시판 §2.17(BR-BRD) |
| 화면 설계 | `screens.md` | V1 | 링크 대상 갱신 / 게시판 화면 C18·O16·O17, 사이드 메뉴 |
| 문서 목록 | `README.md` | — | 링크 대상 정리, 이 장 추가, board 모듈 절 추가 |

내용 업데이트가 없는 문서(`git-workflow.md`, `search-eval-results.md`)는 링크 이름만 정리했고 본문은 그대로입니다.

문서 안의 연결 링크는 모두 위 파일 이름을 가리킵니다(2026-12-16 점검, 2026-12-27 다시 점검).
