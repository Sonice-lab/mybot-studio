# 이슈·브랜치·커밋·PR 규칙 (한 장 요약)

> 근거: 루트 `CLAUDE.md` Git 규칙, [conventions.md 8·9장](conventions.md#8-이슈-및-git-관리), `.github/pull_request_template.md`, `.github/workflows/approval-rule.yml`, `.github/workflows/ci.yml`
> 설계 문서 위치는 [README.md](README.md)를 봅니다.

## 1. 전체 흐름

```text
이슈 작성 → dev에서 브랜치 → 커밋 → PR(→ dev) → 리뷰 승인 → Squash 머지
```

| 단계 | 누가 | 할 일 |
|---|---|---|
| 이슈 | 담당자 | 2장 항목으로 작성, 라벨·날짜 입력, 브랜치 이름 추가 |
| 작업 | 담당자 | 브랜치 → 커밋 → PR |
| 리뷰 | 팀장 / 팀원 | 승인 (3-4장) |
| 머지 | 팀장 | Squash 머지, 메시지 고치기 |

## 2. 이슈

**제목:** `[파트] 동사 + 대상` — 예) `[핵심 도메인] 토큰 예약·확정·반환 구현`

**본문에 넣을 것**

| 항목 | 내용 |
|---|---|
| 라벨 | 오른쪽 Labels — `백엔드 구현` `프론트엔드 구현` `설계` `테스트` `기술 검증` `보안` `QA 피드백` |
| 시작일·완료예정일 | 오른쪽 Projects 칸 펼치기 → `시작일`, `완료예정일` (이슈를 시작하는 사람이 입력) |
| 관련 설계 문서 | 예) `docs/prd.md` AC-21, `docs/functional-spec.md` F-TOK-003 — 위치는 [README.md](README.md) 참고 |
| 구현 항목 | 무엇을 만드나 (API, 테이블, 화면) |
| 구현 단계 | 순서대로 1, 2, 3 … |
| 테스트 항목 | 무엇을 어떻게 확인하나 (성공·실패·권한·경합) |
| 완료 조건 | 체크박스 |
| 브랜치 | 이슈를 만든 뒤 `f/이슈번호-기능명` 을 본문에 추가 |

PR은 본문에 `Closes #이슈번호`를 쓰면 이슈에 자동 연결되므로 이슈에 따로 적지 않습니다.

## 3. 브랜치

| 종류 | 이름 | 어디서 만들고 어디로 PR |
|---|---|---|
| 기능 | `f/이슈번호-기능명` | dev → dev |
| 머지된 기능의 버그 | `fix/이슈번호-내용` | dev → dev |
| 배포 서버 긴급 버그 | `hotfix/이슈번호-내용` | main → main |
| 배포 (팀장만) | PR 제목 `[릴리스] v버전 dev → main` (예: `[릴리스] v0.1.9 dev → main`) | dev → main |

- 기능명은 짧게, 영문 소문자·하이픈 권장 (예: `f/21-token-reservation`). 한글도 되지만 Windows 터미널에서 깨질 수 있음
- 시작 전 `git switch dev` → `git pull origin dev` → `git switch -c f/21-token-reservation`
- `main`·`dev` 직접 push 금지, `git push --force` 금지

## 4. 커밋

**형식:** `#이슈번호 타입: 한 줄 설명` — 예) `#21 feat: 토큰 예약 시 기본 토큰 먼저 사용`

| 타입 | 언제 |
|---|---|
| `feat` | 기능 추가 |
| `fix` | 버그 수정 |
| `refactor` | 동작은 같고 구조만 변경 |
| `docs` | 문서 |
| `test` | 테스트만 |
| `chore` | 설정·빌드·저장소 관리 |

- **`git add .` / `git add -A` / `git commit -a` 금지** — 작업한 파일만 경로로 add
- 커밋 전 `git status -uall` 로 올라갈 파일 확인 (비밀 값·빌드 결과·개인 설정 없는지)
- 커밋 메시지·PR에 AI 표시(`Co-Authored-By`, `Generated with …`, 세션 주소) 넣지 않음

## 5. PR

- **제목:** 브랜치 이름 형식 — 예) `f/21-토큰 예약·확정·반환 구현` (배포 PR만 `[릴리스] v버전 dev → main`)
- **본문:** `.github/pull_request_template.md` 양식, `Closes #이슈번호` 필수
- **다른 담당자 파일·공통 파일**(`application*.yml`, `build.gradle`, `package.json`, `SecurityConfig`, 공통 엔티티·레이아웃)을 고쳤으면 "다른 담당자 파일 수정" 칸에 파일·이유·합의 링크
- **승인 규칙** (`approval-rule` 검사)
  - 팀원 PR → **팀장 승인** 필요, 팀장이 머지
  - 팀장 PR → **팀원 1명 이상 승인** 필요
  - **마지막 커밋에 대한 승인만 인정** — 승인 뒤 커밋을 올리거나 "Update branch"를 누르면 다시 승인받아야 함
- **리뷰 수정:** 새 PR 없이 같은 브랜치에 push하면 이 PR에 자동 반영 (승인은 다시 받아야 함)
- **머지 전:** "Update branch"로 최신 dev 반영 → 충돌 해결 → 재승인
- **Squash 머지 시:** GitHub가 채운 메시지를 `#이슈번호 타입: 한 줄 설명` 하나로 고친 뒤 머지
- **CI:** PR마다 `backend`(빌드·테스트)와 `frontend`(lint·빌드) 검사가 자동으로 돌고, 실패하면 머지할 수 없음. 올리기 전에 로컬에서 `.\gradlew.bat test`, `npm run lint`, `npm run build`로 먼저 확인

## 6. 충돌 안 나게

| 규칙 | 이유 |
|---|---|
| 자기 모듈 패키지 안에서만 새 파일 | 같은 파일 동시 수정이 충돌의 원인 |
| 다른 모듈은 서비스 계약으로만 호출, repository 직접 사용 금지 (`architecture.md` 4장) | 경계 유지 |
| 오류 코드는 모듈별 enum (`PaymentErrorCode implements ErrorCode`) | `CommonErrorCode`에 몰리면 충돌 |
| Flyway 마이그레이션 번호는 담당자끼리 조율, 적용된 파일 수정 금지 | 번호 중복·검증 실패 |
| 공통 파일 수정은 먼저 알리고 합의 | 다른 사람 작업과 겹침 |
| 매일 작업 시작 전 `git pull origin dev` | 늦게 합칠수록 충돌 커짐 |

## 7. 비밀 값 (공개 저장소)

- `.env`, `*.pem`, `*.key`, `application-secret*.yml`, `http-client.private.env.json` 커밋 금지
- 설정 파일에는 환경 변수 이름만 (`${DB_PASSWORD}`), 새 키는 `infra/.env.example`에 이름만 추가
- 테스트·샘플 데이터에 실제 개인정보 금지
