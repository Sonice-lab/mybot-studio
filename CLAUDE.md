# CLAUDE.md — 팀 프로젝트 공통 규칙

> Claude Code 등 AI 에이전트가 이 저장소에서 작업할 때 따르는 규칙입니다. 팀원 4명이 같은 파일을 씁니다.
> 이 파일을 고칠 때는 다른 파일과 똑같이 PR + 승인을 거칩니다. 개인 메모는 `CLAUDE.local.md`(커밋되지 않음)에 씁니다.

## 응답 언어

- 모든 설명과 질문은 **한국어**로 합니다.

## 프로젝트

- 고객사별 맞춤 RAG 챗봇 판매·운영 플랫폼 (4인 팀, 2026-11-30 ~ 12-30)
- 무엇을 만드는가: `docs/prd.md` / 어떻게 만드는가: `docs/tech-stack.md`
- 기능을 바꾸면 `prd.md`를, 기술을 바꾸면 `tech-stack.md`를 먼저 고칩니다

| 폴더 | 내용 |
| --- | --- |
| `backend/` | Java 21, Spring Boot 4.1.x, Gradle, Spring Data JPA, Spring Security, Flyway |
| `frontend/` | Vite + React + TypeScript (Node 버전은 루트 `.nvmrc`) |
| `infra/` | Docker Compose, Nginx 설정, `.env.example` |
| `docs/` | PRD, 기술 스택, 설계 문서 |
| `.run/` | IntelliJ 공유 실행 설정 (`backend (local)`) |

## AI 사용 원칙 (팀 합의)

- **백엔드는 팀원이 직접 작성합니다.** 백엔드 코드는 설명·리뷰·오류 원인 분석을 우선하고, 사용자가 명시적으로 요청하지 않으면 완성 코드를 대신 작성하지 않습니다.
- **프론트엔드 화면은 에이전트로 구현해도 됩니다.** 단, 어떤 API에서 어떤 데이터를 받는지 작성자가 설명할 수 있어야 합니다.
- 새 라이브러리(의존성)는 추가하지 말고 먼저 제안합니다. 의존성 추가는 팀장과 합의한 뒤 별도 PR로 합니다.

## Git 규칙

- 브랜치: `f/이슈번호-기능명`(기능), `fix/이슈번호-내용`(dev에 머지된 기능의 버그) → **dev에서 만들고 dev로 PR**
- `hotfix/이슈번호-내용`: 배포된 서버의 긴급 버그만. **main에서 만들고 main으로 PR**
- `main`·`dev`에 직접 push 금지 (ruleset으로 막혀 있음). 모든 변경은 PR + 승인
- `git push --force` 금지
- 커밋 메시지: `#이슈번호 타입: 한 줄 설명` (타입: `feat` `fix` `refactor` `docs` `test` `chore`)
- **`git add .` / `git add -A` / `git commit -a` 금지.** 작업한 파일만 경로를 지정해 add
- 커밋 전 `git status -uall`로 올라갈 파일을 확인하고, 비밀 값·빌드 결과·개인 설정 파일이 없는지 봅니다
- 커밋 메시지와 PR 본문에 AI 표시(`Co-Authored-By`, `Generated with ...`, 세션 주소)를 넣지 않습니다
- PR 본문은 `.github/pull_request_template.md` 양식을 따르고 `Closes #이슈번호`를 적습니다
- PR 제목은 브랜치 이름 형식으로 씁니다 (예: `f/9-프로젝트 뼈대 구성`)
- Squash 머지할 때는 GitHub가 채운 커밋 메시지를 커밋 규칙(`#이슈번호 타입: 한 줄 설명`)으로 고친 뒤 머지합니다
- 다른 팀원이 담당하는 파일, 공통 파일(`application*.yml`, `build.gradle`, `package.json`, 공통 엔티티·레이아웃)은 고치기 전에 사용자에게 먼저 확인합니다

## 비밀 값 (공개 저장소)

- 이 저장소는 **공개**입니다. 커밋은 지워도 기록에 남습니다
- `.env`, `*.pem`, `*.key`, `application-secret*.yml`, `http-client.private.env.json`은 읽거나 출력하거나 커밋하지 않습니다
- 설정 파일에는 값 대신 환경 변수 이름만 씁니다 (예: `${DB_PASSWORD}`). 새 키가 생기면 `infra/.env.example`에 이름만 추가합니다
- 테스트·샘플 데이터에는 실제 개인정보를 쓰지 않습니다

## 실행·테스트

| 작업 | 명령 (Windows) |
| --- | --- |
| 로컬 MySQL 8.4 시작 | `docker compose -f infra/docker-compose.yml up -d` (Docker Desktop 필수) |
| 백엔드 실행 | 로컬 MySQL을 먼저 띄운 뒤 IntelliJ 실행 설정 `backend (local)` |
| 백엔드 테스트 | `cd backend` → `.\gradlew.bat test` (Testcontainers MySQL 8.4, Docker 필요) |
| 프론트 실행 | `cd frontend` → `npm install` → `npm run dev` |
| 프론트 빌드 | `cd frontend` → `npm run build` |

## 코드 작성 시 주의

- Spring Boot 4(Spring Framework 7, Jackson 3) 기준입니다. Boot 3 예제를 그대로 쓰지 말고 패키지 이름(`tools.jackson`)과 설정 차이를 확인합니다
- 로컬·테스트·배포 모두 MySQL 8.4입니다 (H2 없음). DB가 필요한 테스트는 공통 설정 `TestcontainersConfiguration`을 `@Import`해서 씁니다
- Flyway SQL은 `backend/src/main/resources/db/migration` 한 곳에 MySQL 문법으로 둡니다
- 외부 연동(`LlmClient`, `EmbeddingClient`, `PaymentGateway`, `FileStorage`)은 인터페이스 뒤에 두고 테스트에서는 Fake 구현을 씁니다
