# mybot-studio

고객사가 올린 PDF를 근거로 답하는 **맞춤 RAG 챗봇을 제작·판매·운영하는 플랫폼**입니다. 4인 팀 프로젝트입니다 (2026-11-30 ~ 12-30).

## 주요 기능

| 구분 | 내용 |
| --- | --- |
| 제작 신청·상담 | 제작 신청, 실시간 상담방(STOMP), 업무 카드, PDF 제출·검토, 견적 |
| 결제·환불 | 포트원 V2 결제(테스트 채널), 웹훅, 토큰 충전, 환불 신청·승인·실행 |
| 챗봇 생성 | PDF 추출·청킹·임베딩, 하이브리드 검색(의미 + 키워드), 자동 테스트, 운영자 검수·승인 |
| 챗봇 운영 | 외부 사이트 위젯, 허용 도메인, 질문당 토큰 차감, 자료에 없는 질문은 답하지 않고 문의처 안내 |
| 공통 | Google 로그인, 알림, 공지·댓글, 운영자 대시보드 |

아직 구현하지 않은 기능은 [PRD 6장](docs/prd.md#6-개발-범위-및-우선순위)에 있습니다.

## 활용 공공데이터

| 항목 | 내용 |
| --- | --- |
| 자료명 | 2026년 청년일자리도약장려금 사업운영 지침 일부 개정안(2026.10월) |
| 제공기관 | 고용노동부 |
| 출처 | [고용노동부 공지사항](https://www.moel.go.kr/news/notice/noticeView.do?bbs_seq=20261000802) (2026-10-22 게시) |
| 원본 형식 | PDF, 198쪽 |
| 활용 위치 | 청년일자리 지원사업 운영기관 예시 사이트(agency)의 챗봇 |

수집·가공 과정

1. 고용노동부 공지사항에서 지침 PDF를 내려받습니다.
2. 참여 요건, 지원 내용, 신청 절차, 지급 제한을 추려 10쪽, 20개 조항의 안내 문서로 재구성합니다.
3. 재구성한 PDF를 챗봇에 등록하면 텍스트 추출 → 청킹 → 임베딩을 거쳐 MySQL에 저장됩니다.

> 재구성한 문서의 기관명과 상담 정보는 시연용 가상 정보입니다. 실제 지침과 다를 수 있으므로 신청 전에는 고용노동부 공식 안내를 확인하세요.

## 생성형 AI 활용

| 단계 | 내용 |
| --- | --- |
| 임베딩 | Voyage로 PDF 조각과 질문을 벡터로 변환 |
| 검색 | 의미 검색과 키워드 검색(MySQL FULLTEXT) 결과를 RRF로 결합해 근거 3개 선택 |
| 답변 | Claude가 선택된 근거만으로 답변 생성. 근거가 없으면 답하지 않고 문의처 안내 |
| 연속 질문 | 최근 대화를 반영해 질문을 재구성한 뒤 검색 |

```mermaid
flowchart LR
    A[PDF 등록] --> B[텍스트 추출·청킹]
    B --> C[임베딩]
    C --> D[(MySQL)]
    Q[방문자 질문] --> R[하이브리드 검색]
    D --> R
    R -->|근거 있음| L[Claude 답변 생성]
    R -->|근거 없음| N[문의처 안내]
```

## 폴더 구조

| 폴더 | 내용 |
| --- | --- |
| `backend/` | Java 21 · Spring Boot 4.1.x · Gradle |
| `frontend/` | Vite · React · TypeScript |
| `infra/` | 로컬 MySQL 8.4 (`docker-compose.yml`), 환경 변수 목록 (`.env.example`), 배포 설정(Docker·Nginx·`deploy.sh`), 위젯 확인용 예시 사이트 4개 (`web/shops/`) |
| `docs/` | 설계·운영 문서와 테스트 결과. 아래 [문서](#문서) 참고 |
| `.run/` | IntelliJ 공유 실행 설정 |

## 기술 스택

| 영역 | 항목 | 버전 |
| --- | --- | --- |
| 백엔드 | Java | 21 |
| | Spring Boot | 4.1.3 |
| | Gradle | 9.9.3 (래퍼 `gradlew` 사용, 따로 설치하지 않음) |
| 프론트 | Node | 26 (`.nvmrc`) |
| | React | 19.3 |
| | Vite | 8.4 |
| | TypeScript | 6.0 |
| Docker | Docker Desktop | 필수 (확인한 버전 4.100.1) |
| | Docker Compose | v5 (`docker compose` 명령, Desktop에 포함) |
| | MySQL 이미지 | `mysql:8.4` (로컬·테스트·배포 모두 같은 태그) |
| AWS | 리전 | `ap-southeast-2` (시드니) |
| | EC2 | 1대, `t4g.small` (메모리 2GB) |
| | RDS | MySQL 8.4 |
| | S3 | PDF 원본 저장 |
| 외부 연동 | 생성형 AI | Claude (답변), Voyage (임베딩) |
| | 결제·로그인 | 포트원 V2, Google OAuth |
| 이미지 저장소 | GHCR | GitHub Container Registry |

## 문서

| 찾는 것 | 문서 |
| --- | --- |
| 전체 문서 목록 | [docs/README.md](docs/README.md) |
| 무엇을 만드는가 | [prd.md](docs/prd.md) · [functional-spec.md](docs/functional-spec.md) |
| 어떻게 만드는가 | [architecture.md](docs/architecture.md) · [tech-stack.md](docs/tech-stack.md) · [api.md](docs/api.md) · [erd.md](docs/erd.md) |
| 화면과 디자인 | [screens.md](docs/screens.md) · [design-guide.md](docs/design-guide.md) |
| 통합 테스트 결과 | [1차](docs/integration-test-1-results.md) · [2차](docs/integration-test-2-results.md) · [3차](docs/integration-test-3-results.md) |
| 검색·답변 품질 평가 | [search-eval-results.md](docs/search-eval-results.md) · [multi-turn-eval-results.md](docs/multi-turn-eval-results.md) |
| 배포·롤백 | [deploy.md](docs/deploy.md) |

## 빠른 시작

준비물: JDK 21, Node 26, **Docker Desktop 필수(빌드·테스트·실행 모두)**

로컬 DB가 MySQL이라 백엔드를 실행하기 전에 **로컬 MySQL을 compose로 먼저 띄웁니다.** 테스트는 Testcontainers가 MySQL을 자동으로 띄우므로 Docker Desktop만 켜져 있으면 됩니다.

1. Docker Desktop을 켜고 저장소 루트에서 로컬 MySQL을 띄웁니다.

   ```powershell
   docker compose -f infra/docker-compose.yml up -d
   ```

2. IntelliJ에서 저장소 **루트 폴더**를 엽니다.
3. `backend/build.gradle`을 Gradle 프로젝트로 연결합니다 (파일 우클릭 → Link Gradle Project).
4. 실행 설정 `backend (local)`를 실행하고 <http://localhost:8080/api/health>에서 `{"status":"ok"}`를 확인합니다.
5. 프론트를 실행하고 <http://localhost:5173>을 엽니다.

   ```powershell
   cd frontend
   npm ci
   npm run dev
   ```

로컬 MySQL 끄기: `docker compose -f infra/docker-compose.yml down` (데이터 유지, `-v`를 붙이면 데이터까지 삭제)

### 환경 변수

- API 키, DB 접속 정보, JWT 비밀키는 소스코드에 넣지 않고 환경 변수로 분리합니다.
- 필요한 항목은 [`infra/.env.example`](infra/.env.example)에 있습니다. 실제 값을 넣은 `.env`는 커밋하지 않습니다.

### 테스트

Docker Desktop을 켠 상태에서 실행합니다.

```powershell
cd backend
.\gradlew.bat test
```

통합 테스트 3차(v0.1.9) 결과: 81개 중 통과 72, 일부 통과 3, 실패 0, 미실시 6. 자세한 내용은 [3차 결과](docs/integration-test-3-results.md)에 있습니다.

개발 환경 설정은 Wiki [개발-환경-세팅](https://github.com/Sonice-lab/mybot-studio/wiki/개발-환경-세팅)을 봅니다.

## PR 규칙

- PR 제목은 브랜치 이름 형식으로 씁니다. 예) `f/9-프로젝트 뼈대 구성`
- 전체 규칙은 [git-workflow.md](docs/git-workflow.md)를 봅니다.
- 본문은 PR 템플릿을 따르고 `Closes #이슈번호`를 적습니다.
- Squash 머지할 때는 GitHub가 채운 커밋 메시지를 커밋 규칙 `#이슈번호 타입: 한 줄 설명`으로 고친 뒤 머지합니다. 예) `#9 chore: 프로젝트 뼈대 구성 (backend·frontend·infra·docs)`
