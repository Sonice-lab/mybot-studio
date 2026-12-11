# team-project
팀 프로젝트 261129~ 

## 폴더 구조

| 폴더 | 내용 |
| --- | --- |
| `backend/` | Java 21 · Spring Boot 4.1.x · Gradle |
| `frontend/` | Vite · React · TypeScript |
| `infra/` | 로컬 MySQL 8.4 (`docker-compose.yml`), 환경 변수 목록 (`.env.example`) |
| `docs/` | 무엇을 만드는가 [prd_V1.md](docs/prd_V1.md) · 어떻게 만드는가 [tech-stack_V1.md](docs/tech-stack_V1.md) |
| `.run/` | IntelliJ 공유 실행 설정 |

## 버전 요약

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
| AWS | 리전 | `ap-northeast-2` (서울) |
| | EC2 | 1대, 메모리 2GB 이상 |
| | RDS | MySQL 8.4 |
| | S3 | PDF 원본 저장 |
| 이미지 저장소 | GHCR | GitHub Container Registry |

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
   npm install
   npm run dev
   ```

로컬 MySQL 끄기: `docker compose -f infra/docker-compose.yml down` (데이터 유지, `-v`를 붙이면 데이터까지 삭제)

자세한 내용은 Wiki [개발-환경-세팅](https://github.com/Sonice-lab/team-project/wiki/개발-환경-세팅)을 봅니다.

## PR 규칙

- PR 제목은 브랜치 이름 형식으로 씁니다. 예) `f/9-프로젝트 뼈대 구성`
- 본문은 PR 템플릿을 따르고 `Closes #이슈번호`를 적습니다.
- Squash 머지할 때는 GitHub가 채운 커밋 메시지를 커밋 규칙 `#이슈번호 타입: 한 줄 설명`으로 고친 뒤 머지합니다. 예) `#9 chore: 프로젝트 뼈대 구성 (backend·frontend·infra·docs)`
