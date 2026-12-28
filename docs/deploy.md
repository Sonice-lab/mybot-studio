# 배포·운영 가이드

> 대상: 배포 담당(팀장). 팀원은 [5. 배포 흐름](#5-배포-흐름-태그)과 [9. 운영 규칙](#9-운영-규칙-팀원-포함)만 읽으면 됩니다.
> 버전: V2 (2026-12-27, 결제 키·배포 이력·서버 점검 결과 추가) / V1 (2026-12-14, dev 코드·`infra/.env.example` 대조 — 운영 `.env` 키, AI 키, 체크리스트 갱신)
> 관련: [tech-stack 9장](./tech-stack.md#9-배포운영) · [architecture 10장](./architecture.md#10-개발-및-배포-환경) · [security-policy 11장](./security-policy.md#11-인프라비밀값감사) · 이슈 #23

## 1. 한눈에 보기

```text
v* 태그 push
  → GitHub Actions (Arm 실행기): app.jar·React 빌드 → 이미지 2개(app, web) → GHCR
  → SSH로 EC2 접속 → infra/deploy.sh <태그>
       ① 이미지 받기 → ② 컨테이너 교체 → ③ /api/health 확인 (최대 3분)
       ④ 실패하면 이전 태그로 자동 복귀
수동 실행 (Actions → deploy → Run workflow → 태그 입력) = 빌드 없이 그 태그로 다시 배포 (롤백)
```

| 구성 | 내용 |
|---|---|
| 도메인 | 플랫폼 `mybot-studio.duckdns.org` · 고객사 예시 `shop-a/b/c.mybot-studio.duckdns.org` · 가상 운영기관 예시 `agency.mybot-studio.duckdns.org` |
| EC2 | t4g.small (2 vCPU·2GiB), Ubuntu 24.04 Arm64, 시드니(ap-southeast-2), gp3 30GB, 탄력적 IP |
| 컨테이너 | `mybot-app` (Spring Boot, 127.0.0.1:8080) · `mybot-nginx` (80·443, HTTPS·React·프록시) |
| DB | RDS MySQL 8.4 db.t4g.micro (EC2에서만 접속, 자동 백업 7일) |
| 파일 | S3 비공개 버킷 (EC2 IAM 역할로 접근, 액세스 키 없음) |
| 이미지 | `ghcr.io/sonice-lab/mybot-studio-app` · `ghcr.io/sonice-lab/mybot-studio-web` (arm64·amd64) |
| 인증서 | Let's Encrypt 1장 (주소 5개), 서버의 certbot이 자동 갱신 |

| 파일 | 역할 |
|---|---|
| `infra/docker-compose.prod.yml` | 운영 Compose (app + web). MySQL 없음 |
| `infra/docker/app.Dockerfile` | app.jar만 복사 (Java 21 JRE) |
| `infra/docker/web.Dockerfile` | Nginx + React 빌드 결과 + 고객사 예시 페이지 |
| `infra/nginx/default.conf.template` | HTTPS, SPA, `/api`·`/ws`·OAuth 경로, 업로드 25MB |
| `infra/web/shops/` | 위젯 테스트용 고객사 예시 페이지 (위젯 코드는 위젯 이슈에서 추가) |
| `infra/deploy.sh` | EC2에서 실행: 교체 → 헬스체크 → 실패 시 이전 태그로 복귀 |
| `.github/workflows/deploy.yml` | 태그 확인 → 빌드·GHCR → SSH 배포 |

---

## 2. 처음 한 번: AWS 콘솔

> 리전은 **아시아 태평양(시드니) ap-southeast-2**입니다. 무료 플랜의 리전 제약 때문에 서울이 아닌 시드니를 씁니다. 계정은 Free 플랜이라 비용은 크레딧에서 차감됩니다.
> **"플랜 업그레이드"는 누르지 않습니다** (상향이 필요할 때만, [10. 사양 상향](#10-사양-상향)).

**준비**
- [ ] 루트 계정 MFA 켜기
- [ ] Budgets: 월 예산 알림 $10 / $30 / $50

**리소스 (이 순서대로 — 뒤 단계가 앞 단계에서 만든 것을 고름)**

| 순서 | 콘솔 위치 | 할 일 | 핵심 설정 |
|---|---|---|---|
| 1 | S3 → 버킷 만들기 | 파일 저장소 | 시드니 리전, **퍼블릭 액세스 모두 차단** 유지 |
| 2 | IAM → 역할 → 역할 만들기 | EC2용 역할 (예: `mybot-ec2-role`) | 신뢰 대상 **EC2**, 아래 "S3 권한 정책"만 연결 |
| 3 | EC2 → 보안 그룹 | 웹 서버용 (예: `mybot-web-sg`) | 인바운드 **22, 80, 443** (소스 0.0.0.0/0) · 아웃바운드 **기본값(전체 허용) 유지** — AI·결제·Google API 호출에 필요 |
| 4 | EC2 → 보안 그룹 | DB용 (예: `mybot-db-sg`) | 인바운드 **3306, 소스 = `mybot-web-sg`** (IP가 아니라 보안 그룹을 고름) |
| 5 | EC2 → 키 페어 | SSH 키 (예: `mybot-key`, .pem) | 받은 파일은 **저장소 폴더 밖**에 보관 (커밋·공유 금지) |
| 6 | EC2 → 인스턴스 시작 | 서버 | **Ubuntu Server 24.04 LTS (64비트 Arm)**, **t4g.small**, 키 `mybot-key`, 보안 그룹 `mybot-web-sg`, 스토리지 **gp3 30GB**, 고급 세부 정보 → IAM 인스턴스 프로파일 `mybot-ec2-role` |
| 7 | EC2 → 탄력적 IP | 할당 → 6번 인스턴스에 연결 | 이 IP가 `EC2_HOST` |
| 8 | duckdns.org | `mybot-studio`의 IP를 **7번 IP로** 변경 | 하위 주소(shop-a·agency 등)는 자동으로 같은 IP |
| 9 | RDS → 데이터베이스 생성 | DB | 아래 "RDS 설정" |

**S3 권한 정책** (2번 역할에 인라인 정책으로 추가, `버킷이름`만 바꿈)

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:ListBucket"],
      "Resource": "arn:aws:s3:::버킷이름"
    },
    {
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::버킷이름/*"
    }
  ]
}
```

**EC2 메타데이터 옵션** (6번 인스턴스, EC2 → 작업 → 인스턴스 설정 → 인스턴스 메타데이터 옵션 수정)

- IMDSv2 **필수**, HTTP PUT 응답 **홉 제한 2**. 컨테이너(`mybot-app`) 안의 AWS SDK가 위 IAM 역할의 자격 증명을 받으려면 홉 제한이 2 이상이어야 합니다 (1이면 컨테이너에서 S3 인증이 실패).

**RDS 설정**

| 항목 | 값 |
|---|---|
| 엔진 | MySQL **8.4** |
| 템플릿 | 프리 티어 (보이면) |
| 인스턴스 | **db.t4g.micro**, 단일 AZ |
| 스토리지 | gp3 **20GB**, 스토리지 자동 조정 끔 |
| 연결 | **퍼블릭 액세스: 아니요**, 보안 그룹 **`mybot-db-sg`만** (default 그룹 빼기) |
| 초기 데이터베이스 이름 | `mybot` |
| 백업 | 자동 백업 **7일** |
| 마스터 사용자·비밀번호 | 직접 정해서 비밀번호 관리자에 보관 → 서버 `.env`에만 입력 |

> RDS는 만드는 데 10~20분 걸립니다. 기다리는 동안 3장을 진행합니다.

---

## 3. 처음 한 번: 서버 세팅 (EC2)

**접속** (내 PC PowerShell, .pem이 있는 폴더에서)

```powershell
ssh -i .\mybot-key.pem ubuntu@<탄력적 IP>
```

**① 스왑 2GB** (메모리 부족 시 안전망)

```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
free -m   # Swap 2047 확인
```

**② Docker 설치**

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker ubuntu
exit   # 다시 접속해야 docker 권한이 적용됨
```

다시 접속한 뒤 `docker compose version`이 나오면 됩니다.

**③ SSH 비밀번호 로그인 꺼져 있는지 확인** (Ubuntu 기본값은 꺼짐)

```bash
sudo sshd -T | grep -i passwordauthentication   # passwordauthentication no
```

**④ 폴더와 `.env`**

```bash
mkdir -p ~/mybot-studio/infra
sudo mkdir -p /var/www/certbot
nano ~/mybot-studio/infra/.env
chmod 600 ~/mybot-studio/infra/.env
```

`.env`에는 `infra/.env.example`의 **[운영] 구역만** 옮겨 적고 값을 채웁니다.

| 키 | 값 |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` — **반드시**. 비우면 기본 프로파일 `local`로 떠서 개발용 로그인 헤더(`X-Dev-User-Id`)가 켜지고 로컬 DB 주소를 찾음 |
| `APP_DOMAIN` | `mybot-studio.duckdns.org` |
| `WIDGET_BASE_URL` | `https://mybot-studio.duckdns.org` (끝에 `/` 없이). 위젯 설치 코드의 `loader.js` 주소. 비우면 `application-prod.yml` 기본값(같은 주소) |
| `APP_TAG` | 비워 둠 (deploy.sh가 채움) |
| `JAVA_OPTS` | `-Xmx1g -XX:+ExitOnOutOfMemoryError` |
| `DB_URL` | `jdbc:mysql://<RDS 엔드포인트>:3306/mybot?sslMode=REQUIRED` |
| `DB_USERNAME` / `DB_PASSWORD` | RDS 마스터 사용자·비밀번호 |
| `AWS_REGION` | `ap-southeast-2` (시드니) |
| `S3_BUCKET` | 1번 버킷 이름 |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | 운영용 OAuth 클라이언트 값 |
| `JWT_SECRET` | 로컬과 다른 값, **32바이트 이상**(짧으면 앱이 기동하지 않음). 위젯 토큰·서명 쿠키 키도 여기서 파생되므로 바꾸면 로그인·위젯 세션이 모두 끊김 |
| `ANTHROPIC_API_KEY` / `VOYAGE_API_KEY` | 답변(Claude)·임베딩(Voyage). `prod`에서는 실제 클라이언트가 쓰이므로 **입력 필요** — 비우면 앱은 뜨지만 지식 생성(임베딩)·답변 호출이 실패해 생성이 `EMBEDDING_FAILED`로 끝남 |
| `PORTONE_STORE_ID` / `PORTONE_API_SECRET` / `PORTONE_WEBHOOK_SECRET` / `PORTONE_CHANNEL_KEY` | 포트원 상점 ID·API 비밀키·웹훅 비밀키·채널 키. **4개 모두 필요.** 앞의 3개가 없으면 앱은 뜨지만 결제 확정과 환불 실행이 되지 않고(503·보류), 채널 키가 없으면 결제창을 열 수 없음. 현재 배포 서버에는 모두 설정돼 있고 결제·환불 동작을 확인함(2026-12-27). 이름은 `.env.example`의 [운영] 구역에 있음(2026-12-27 추가) |

> **비밀 값 입력 규칙**: 서버 `.env`에는 [운영] 구역만 옮겨 적습니다. 비밀 값은 터미널에 바로 붙여넣지 말고 `read -s`로 받은 뒤 길이를 확인합니다. 붙여넣기 오류와 쉘 기록 노출을 막고, 잘못 섞인 문자를 걸러내기 위해서입니다.
>
> ```bash
> read -s -p "값 붙여넣기 후 Enter: " S; echo
> echo ${#S}    # 길이 확인 (구글 시크릿은 35자)
> sed -i "s|^GOOGLE_CLIENT_SECRET=.*|GOOGLE_CLIENT_SECRET=$S|" ~/mybot-studio/infra/.env
> unset S
> ```
>
> 값을 바꾼 뒤에는 `docker compose -f docker-compose.prod.yml up -d app`으로 앱을 다시 띄웁니다.

> 임베딩 키 이름은 `VOYAGE_API_KEY`로 확정돼 `.env.example`에 들어 있습니다(#12·#44). 위 표대로 넣습니다.

**⑤ 인증서 첫 발급** (Nginx가 아직 없을 때 — certbot이 80번 포트를 직접 씀)

먼저 DNS가 이 서버를 가리키는지 확인합니다.

```bash
nslookup mybot-studio.duckdns.org          # 탄력적 IP가 나와야 함
nslookup shop-a.mybot-studio.duckdns.org   # 같은 IP
nslookup agency.mybot-studio.duckdns.org   # 같은 IP
```

```bash
sudo snap install --classic certbot
sudo ln -sf /snap/bin/certbot /usr/bin/certbot
sudo certbot certonly --standalone \
  --cert-name mybot-studio.duckdns.org \
  -d mybot-studio.duckdns.org \
  -d shop-a.mybot-studio.duckdns.org \
  -d shop-b.mybot-studio.duckdns.org \
  -d shop-c.mybot-studio.duckdns.org \
  -d agency.mybot-studio.duckdns.org \
  -m <팀장 메일> --agree-tos --no-eff-email
```

`Successfully received certificate`가 나오면 됩니다. 갱신 방식은 첫 배포 뒤에 바꿉니다 ([8. 인증서 갱신](#8-인증서-갱신)).

**⑥ RDS 확인** (RDS가 만들어진 뒤, 서버에서)

```bash
docker run --rm -it mysql:8.4 mysql -h <RDS 엔드포인트> -u <마스터 사용자> -p \
  -e "SELECT @@version, @@character_set_server, @@time_zone, @@ngram_token_size;"
```

`8.4.x`, `utf8mb4`, `UTC`(또는 `SYSTEM`), `2`가 나오면 됩니다. 내 PC에서는 접속되지 않아야 정상입니다 (퍼블릭 액세스 꺼짐).

---

## 4. 처음 한 번: GitHub

- [ ] Settings → Secrets and variables → Actions → **Secrets**
  - `EC2_HOST` = 탄력적 IP
  - `EC2_SSH_KEY` = `mybot-key.pem` 파일 내용 전체 (`-----BEGIN`부터 `END-----`까지)
- [ ] 첫 배포 후 저장소 오른쪽 **Packages**에 `mybot-studio-app`, `mybot-studio-web`이 생겼는지 확인
  - 저장소가 공개라 패키지도 **Public**으로 만들어집니다. Package settings → Visibility가 Public인지 확인만 합니다 (서버가 로그인 없이 받기 위해)

---

## 5. 배포 흐름 (태그)

| 태그 | 예 | 어디서 | 용도 |
|---|---|---|---|
| 정식 | `v0.1.0` | **main에 머지된 커밋만** | 실제 배포. 다른 브랜치 커밋이면 워크플로가 거절 |
| 시험 | `v0.1.0-rc1` | 작업 브랜치도 가능 | 머지 전 시험 배포·롤백 시험 |

**정식 배포 (팀장)**

1. dev → main PR (제목 `[릴리스] v버전 dev → main`, 예: `[릴리스] v0.1.9 dev → main`) → 팀원 승인 → 머지
2. main을 받아서 태그 push
   ```powershell
   git switch main
   git pull origin main
   git tag v0.1.0
   git push origin v0.1.0
   ```
3. Actions → **deploy** 실행 확인 (빌드 약 5~10분)
4. https://mybot-studio.duckdns.org/api/health → `{"status":"ok"}`
5. 팀에 배포 완료 알림

**시험 배포 (#23 머지 전)**

```powershell
git switch f/23-deploy
git tag v0.0.1-rc1
git push origin v0.0.1-rc1
```

> 태그 이름은 다시 쓰지 않습니다. 다시 시험하려면 `rc2`, `rc3`처럼 번호를 올립니다.

### 배포 이력 (2026-12-27 기준)

| 버전 | 배포일 | 주요 내용 |
|---|---|---|
| v0.1.3 | 12-19 이전 | 통합 테스트 1차(12-19) 기준 |
| v0.1.4 | 12-21 이전 | 새로 구현한 화면 포함. 통합 테스트 2차 시작 |
| v0.1.5 | 12-22 | 시연 사이트 공개 ID 교체, 운영자 제작 목록·상세 개선 |
| v0.1.6 | 12-22 | 상담방 업무 카드, 공지 페이지 번호·검색·이름 가림, 검수 사유 문구, 탈퇴 |
| v0.1.7 | 12-24 10:03 | 알림 추가와 클릭 이동, 제작 불가 판정·철회, 최초 환불을 전액 환불로 변경 |
| v0.1.8 | 12-24 14:11 | 토큰 상품 3종, 제작 불가 환불 실행 수정, 결제 결과 다시 확인, 운영자 결제 관리 |
| v0.1.9 | 12-25 | 자동 테스트의 범위 밖 질문 판정(#354), 환불로 종료된 챗봇 목록 표시(#359), 연속 질문 재구성 수정(#364), 환불 상세 연결·안내 문구(#69 후속), 휴대폰 제목 겹침 수정, 결제 내역 조회와 환불 상세 화면 개선(#254). DB 구조 변경 없음. 통합 테스트 3차(12-27) 기준 |

- dev에는 있지만 v0.1.9에는 없는 변경: 운영자 결제 상세의 고객 정보와 연결 정보(#370).
- 발표 전 수정 후보(아직 dev에 없음): 환불 승인 확인 창, 결제 내역의 [환불 취소] 제거, 챗봇 아이콘. 배포할지는 팀이 정합니다.
- 배포 뒤에는 챗봇 하나로 생성 → 자동 테스트 → 검수를 다시 확인합니다.

---

## 6. 롤백

**자동**: 헬스체크(3분)에 실패하면 `deploy.sh`가 바로 이전에 성공한 태그로 되돌리고, 워크플로는 실패(빨간색)로 끝납니다. 로그에 앱 로그 마지막 80줄이 남습니다.

**수동** (배포는 성공했는데 기능에 문제가 있을 때)

1. Actions → **deploy** → **Run workflow**
2. `tag`에 되돌릴 태그 입력 (예: `v0.1.0`) → 실행
3. 빌드 없이 그 태그 이미지로 다시 배포됩니다

> ⚠️ **이미지만 되돌아갑니다. DB는 되돌아가지 않습니다.** 마이그레이션은 이전 버전 앱에서도 동작하도록 **추가형**으로만 작성합니다 ([9. 운영 규칙](#9-운영-규칙-팀원-포함)). DB를 되돌려야 하면 RDS 특정 시점 복구를 씁니다 (새 DB가 만들어지므로 `DB_URL` 교체 필요).

**롤백 시험 (AC-35, #23 완료 조건)**

1. `v0.0.1-rc1`이 정상 배포된 상태에서
2. 시험용 브랜치에서 일부러 헬스체크가 실패하게 만든 커밋에 `v0.0.1-rc2` 태그 (예: `application-prod.yml`에 없는 DB 주소) — **이 브랜치는 머지하지 않음**
3. 배포 → 헬스체크 실패 → `rc1`로 자동 복귀 확인 → `/api/health` 200 확인
4. 결과를 #23 PR에 기록

---

## 7. 확인 체크리스트 (#23 테스트 항목)

- [ ] `https://mybot-studio.duckdns.org/api/health` → 200
- [ ] `https://shop-a/b/c.mybot-studio.duckdns.org`, `https://agency.mybot-studio.duckdns.org` → 예시 페이지, 자물쇠 표시(인증서 정상)
- [ ] 서버 `.env`에 `AWS_REGION`·`S3_BUCKET`이 있음 (`grep -c -E '^(AWS_REGION|S3_BUCKET)=' ~/mybot-studio/infra/.env` → 2). 없으면 prod 서버가 기동하지 않음
- [ ] 서버 `.env`가 `SPRING_PROFILES_ACTIVE=prod` (`grep '^SPRING_PROFILES_ACTIVE=' ~/mybot-studio/infra/.env`). 운영에서 `X-Dev-User-Id: 1` 헤더만으로 `GET /api/v1/me`를 불렀을 때 401이어야 함
- [ ] AI 키 2개가 비어 있지 않음 (`grep -c -E '^(ANTHROPIC_API_KEY|VOYAGE_API_KEY)=.+' ~/mybot-studio/infra/.env` → 2). 값을 출력하지 않도록 `-c`로만 확인
- [ ] 포트원 키 4개가 비어 있지 않음 (`grep -c -E '^PORTONE_(STORE_ID|API_SECRET|WEBHOOK_SECRET|CHANNEL_KEY)=.+' ~/mybot-studio/infra/.env` → 4). 값을 출력하지 않도록 `-c`로만 확인
- [ ] 위젯 설치 코드 주소가 운영 도메인 (`WIDGET_BASE_URL` 또는 기본값) — 고객 C08 화면·`GET /api/v1/bots/{id}/installation`의 `scriptCode`에서 확인
- [ ] `http://` 주소 → `https://`로 이동
- [ ] `https://mybot-studio.duckdns.org/login` → React 로그인 화면, 새로고침해도 화면 유지
- [ ] `/actuator/health`만 응답하고 `/actuator/env` 등은 404
- [ ] 일부러 실패하는 이미지 → 이전 태그로 복구 (6장)
- [ ] 내 PC에서 RDS 접속 안 됨 (`3306` 연결 실패)
- [ ] S3 객체 주소를 브라우저로 열면 `AccessDenied`
- [ ] 저장소·이미지·Actions 로그에 비밀 값 없음 (`.env`·`.pem`이 커밋되지 않았는지 `git log --all -- '*.env' '*.pem'` 결과 없음)

**서버 점검 결과 (2026-12-24, v0.1.8)** — 통합 테스트 2차에서 확인한 내용입니다.

| 항목 | 결과 |
|---|---|
| 서버 상태 | 재시작·메모리 부족 종료 없음. 스왑 2GB 추가 |
| 인증서 | 2027-03-12 만료 |
| 설정 | 필요한 18개 모두 입력, 운영 모드(`prod`) |
| 로그 | v0.1.8 앱 오류 0건, 경고 3건(동작 영향 없음) |
| 보안 | 비로그인 접근·개발용 로그인·내부 설정 주소 차단 |
| 데이터 | 만료된 토큰 예약, 잔액 어긋남 없음 |
| 결제 웹훅 | 최근 결제 완료 알림 모두 정상 처리 |

**서버 점검 결과 (2026-12-27, v0.1.9)** — [통합 테스트 3차](integration-test-3-results.md)에서 확인한 내용입니다.

| 항목 | 결과 |
|---|---|
| 배포 | 배포 태그와 컨테이너 2개 모두 v0.1.9, `/api/health` 200, Flyway 1·2·3 성공 |
| 접근 차단 | 비로그인·개발용 로그인 헤더 401, 고객의 운영자 API 403, 서명 없는 웹훅 400 |
| 로그 | 오류 0건, 경고 3줄(`@Valid` 위치 사용 중단 예정 안내, 동작 영향 없음) |
| 결제 웹훅 | 결제·환불 알림 모두 204. 결제창을 닫은 주문의 실패 알림은 503으로 응답해 같은 알림이 반복됨(결제·토큰 영향 없음, 후속) |
| 데이터 | 멈춘 환불 없음. 확정되지 않은 결제는 12-17 시험 주문 1건(#75) |

남은 일: 서버 재부팅은 시연이 끝난 뒤에 합니다.

## 7-1. 운영자 계정 등록 (처음 한 번)

운영자는 화면에서 만들 수 없어서 DB에서 역할을 바꿉니다.

1. 운영자로 쓸 구글 계정으로 사이트에 로그인해 이름·전화번호까지 저장합니다 (`members`에 행이 생김)
2. 서버에서 RDS에 접속합니다
   ```bash
   docker run --rm -it mysql:8.4 mysql --default-character-set=utf8mb4 -h <RDS 엔드포인트> -u <마스터 사용자> -p mybot
   ```
3. 대상 확인 후 역할을 바꿉니다
   ```sql
   SELECT id, name, role, status FROM members;
   UPDATE members SET role='ADMIN' WHERE id=<번호>;
   ```
4. 로그아웃 후 다시 로그인하면 `/admin` 화면이 열립니다 (역할은 요청마다 DB 값을 읽으므로 서버 쪽 권한은 바로 바뀌지만, 화면 라우팅은 `/me`를 다시 받아야 바뀜)

---

## 8. 인증서 갱신

Let's Encrypt 인증서는 90일짜리라 자동 갱신합니다. **첫 배포가 성공한 뒤 한 번만** 갱신 방식을 "Nginx를 켠 채로(webroot)"로 바꿉니다.

```bash
sudo certbot certonly --webroot -w /var/www/certbot \
  --cert-name mybot-studio.duckdns.org \
  -d mybot-studio.duckdns.org \
  -d shop-a.mybot-studio.duckdns.org \
  -d shop-b.mybot-studio.duckdns.org \
  -d shop-c.mybot-studio.duckdns.org \
  -d agency.mybot-studio.duckdns.org \
  --deploy-hook "docker exec mybot-nginx nginx -s reload" \
  --force-renewal
sudo certbot renew --dry-run   # Congratulations, all simulated renewals succeeded
```

이후에는 certbot 타이머가 알아서 갱신하고, 갱신되면 Nginx를 다시 읽게 합니다.

---

## 9. 운영 규칙 (팀원 포함)

- **비밀 값**: OAuth·포트원·AI 키는 팀장에게 1:1로 전달 → 팀장이 서버 `.env`(권한 600)에만 입력. 저장소·채널·채팅에 올리지 않음. `VITE_`로 시작하는 프론트 변수에는 비밀 값을 넣지 않음 (브라우저에 공개됨)
- **DB 마이그레이션은 추가형**: 컬럼 삭제·이름 변경 대신 추가. 이미지 롤백으로 DB는 되돌아가지 않음
- **접속 IP**: Nginx가 `X-Forwarded-For`를 실제 접속 IP로 덮어써서 넘김 → IP별 요청 제한은 이 헤더(또는 `request.getRemoteAddr()`, forward-headers 적용 후)를 쓰면 됨
- **배포 서버 측정 중**에는 배포 서버 테스트를 잠시 멈춤 (시간은 미리 공지)
- **경로 추가**: `/api`·`/ws`·`/oauth2`·`/login/oauth2`·`/actuator/health`·`/widget/`(Spring 프록시)와 `/widget-assets/`(Nginx가 React 빌드 `dist`에서 직접 응답)는 이미 반영돼 있음. 그 밖에 Spring이 직접 응답해야 하는 새 경로가 생기면 `infra/nginx/default.conf.template`에 location을 추가해야 함 → 팀장에게 알려 주기

**서버에서 자주 쓰는 명령** (`~/mybot-studio/infra`에서)

```bash
docker compose -f docker-compose.prod.yml ps              # 상태
docker compose -f docker-compose.prod.yml logs -f app     # 앱 로그
docker compose -f docker-compose.prod.yml logs -f web     # Nginx 로그
cat .deployed-tag                                         # 마지막으로 성공한 태그
free -m && docker stats --no-stream                       # 메모리 측정
```

---

## 10. 사양 상향

측정 기준과 결정은 #23 "정해야 할 것 → 확정" 문서를 따릅니다. 요약:

| 측정 결과 | 조치 |
|---|---|
| 메모리 부족 (85% 이상 지속, 스왑 지속, OOM 재시작 등) | 4GiB로 상향 → `.env`의 `JAVA_OPTS`를 `-Xmx2g`로 |
| CPU 크레딧만 부족 | 사양 유지, 크레딧 모드 unlimited (Free 플랜에서 되는지 그때 확인) |

| 상향 방법 | 절차 |
|---|---|
| A. Paid 플랜 + **t4g.medium** | 플랜 업그레이드 → 인스턴스 중지 → 유형 변경 → 시작 (탄력적 IP·DNS·인증서 그대로) |
| B. Free 플랜 + **c7i-flex.large** | **새 인스턴스**를 만들어 옮김 (아래 주의). 이미지는 arm64·amd64 두 가지로 빌드하므로 앱은 그대로 동작 |

> ⚠️ Arm(t4g)과 x86(c7i-flex)은 운영체제 이미지(AMI)가 달라서 **기존 인스턴스의 유형만 바꿀 수 없습니다.** B안은 x86용 Ubuntu 24.04로 새 인스턴스를 만들고 → 3장(스왑·Docker·`.env`)을 다시 진행 → 인증서는 기존 서버의 `/etc/letsencrypt`를 옮기거나 다시 발급 → 탄력적 IP를 새 인스턴스로 옮깁니다. **1~2시간** 걸리므로 측정 결과가 나오면 바로 결정합니다. 탄력적 IP가 그대로라 DNS·Google·포트원 설정은 바꾸지 않습니다.

---

## 11. 정리 (12/30 이후)

지우지 않으면 계속 크레딧이 줄어듭니다.

- [ ] RDS 스냅샷 만들기 → RDS 삭제
- [ ] EC2 종료 → 탄력적 IP **해제** (연결 안 된 IP도 과금)
- [ ] S3 버킷 비우기 → 삭제 (필요하면 먼저 내려받기)
- [ ] GitHub Secrets `EC2_HOST`·`EC2_SSH_KEY` 삭제, 키 페어 삭제
- [ ] Billing에서 남은 크레딧·이번 달 사용량 확인
