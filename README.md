# team-project
팀 프로젝트 261129~ 

## 폴더 구조

| 폴더 | 내용 |
| --- | --- |
| `backend/` | Java 21 · Spring Boot 4.1.x · Gradle |
| `frontend/` | Vite · React · TypeScript |
| `infra/` | 로컬 MySQL 8.4 (`docker-compose.yml`), 환경 변수 목록 (`.env.example`) |
| `docs/` | 무엇을 만드는가 [prd.md](docs/prd.md) · 어떻게 만드는가 [tech-stack.md](docs/tech-stack.md) |
| `.run/` | IntelliJ 공유 실행 설정 |

## 빠른 시작

준비물: JDK 21, Node 26, (선택) Docker Desktop

1. IntelliJ에서 저장소 **루트 폴더**를 엽니다.
2. `backend/build.gradle`을 Gradle 프로젝트로 연결합니다 (파일 우클릭 → Link Gradle Project).
3. 실행 설정 `backend (local · H2)`를 실행하고 <http://localhost:8080/api/health>에서 `{"status":"ok"}`를 확인합니다.
4. 프론트를 실행하고 <http://localhost:5173>을 엽니다.

   ```powershell
   cd frontend
   npm install
   npm run dev
   ```

MySQL로 실행할 때 (검색·토큰·결제 작업): Docker Desktop을 켜고 아래 명령을 실행한 뒤 실행 설정 `backend (local-mysql)`을 씁니다.

```powershell
docker compose -f infra/docker-compose.yml up -d
```

자세한 내용은 Wiki [개발-환경-세팅](https://github.com/Sonice-lab/team-project/wiki/개발-환경-세팅)을 봅니다.
