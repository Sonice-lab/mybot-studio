#!/usr/bin/env bash
# 운영 배포 스크립트 — EC2의 ~/mybot-studio/infra/ 에서 실행 (GitHub Actions가 SSH로 부름)
#   사용법: ./deploy.sh v0.1.0
#   순서  : ① 새 태그 이미지 받기 → ② .env의 APP_TAG 교체 → ③ 컨테이너 교체
#           → ④ 헬스체크(최대 3분) → 실패하면 ⑤ 이전 태그로 되돌리고 실패로 끝냄
#   주의  : 이미지만 되돌립니다. DB(Flyway 마이그레이션)는 되돌아가지 않습니다 → 마이그레이션은 추가형으로
set -euo pipefail

cd "$(dirname "$0")"

NEW_TAG="${1:-}"
if [[ -z "$NEW_TAG" ]]; then
  echo "사용법: ./deploy.sh <태그>   예) ./deploy.sh v0.1.0" >&2
  exit 2
fi

COMPOSE_FILE="docker-compose.prod.yml"
ENV_FILE=".env"
STATE_FILE=".deployed-tag"     # 마지막으로 성공한 태그
HEALTH_TIMEOUT=180             # 초
HEALTH_INTERVAL=5              # 초

compose() {
  docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
}

if [[ ! -f "$ENV_FILE" ]]; then
  echo "❌ $ENV_FILE 이 없습니다. docs/deploy.md의 '서버 처음 세팅'을 먼저 진행하세요." >&2
  exit 1
fi

APP_DOMAIN="$(grep -E '^APP_DOMAIN=' "$ENV_FILE" | tail -n 1 | cut -d= -f2-)"
if [[ -z "$APP_DOMAIN" ]]; then
  echo "❌ $ENV_FILE 에 APP_DOMAIN 값이 없습니다." >&2
  exit 1
fi

PREV_TAG="$(cat "$STATE_FILE" 2>/dev/null || true)"

# .env의 APP_TAG 줄을 바꿈 (없으면 추가). 파일 권한(600)은 유지됨
set_tag() {
  if grep -qE '^APP_TAG=' "$ENV_FILE"; then
    sed -i "s|^APP_TAG=.*|APP_TAG=$1|" "$ENV_FILE"
  else
    echo "APP_TAG=$1" >> "$ENV_FILE"
  fi
}

# 앱을 직접 + Nginx(HTTPS)를 거쳐 두 번 확인. 둘 다 200이어야 성공
wait_healthy() {
  local waited=0
  while (( waited < HEALTH_TIMEOUT )); do
    if curl -fsS --max-time 5 "http://127.0.0.1:8080/api/health" > /dev/null 2>&1 \
      && curl -fsS --max-time 5 --resolve "${APP_DOMAIN}:443:127.0.0.1" \
           "https://${APP_DOMAIN}/api/health" > /dev/null 2>&1; then
      return 0
    fi
    sleep "$HEALTH_INTERVAL"
    waited=$(( waited + HEALTH_INTERVAL ))
  done
  return 1
}

echo "▶ 배포 시작: ${PREV_TAG:-(처음 배포)} → $NEW_TAG"

# ① 이미지 먼저 받기 — 실패하면 아무것도 바꾸지 않고 끝냄 (없는 태그 등)
echo "▶ 이미지 받기"
if ! APP_TAG="$NEW_TAG" compose pull; then
  echo "❌ $NEW_TAG 이미지를 받지 못했습니다. 서버는 그대로입니다." >&2
  exit 1
fi

# ②③ 태그 교체 후 컨테이너 교체
set_tag "$NEW_TAG"
echo "▶ 컨테이너 교체"
compose up -d --remove-orphans

# ④ 헬스체크
echo "▶ 헬스체크 (최대 ${HEALTH_TIMEOUT}초)"
if wait_healthy; then
  echo "$NEW_TAG" > "$STATE_FILE"
  # 오래되고 쓰지 않는 이미지 정리 (필요하면 GHCR에서 다시 받으면 됨)
  docker image prune -af --filter "until=240h" > /dev/null || true
  echo "✅ 배포 성공: $NEW_TAG (https://${APP_DOMAIN}/api/health)"
  exit 0
fi

echo "❌ 헬스체크 실패: $NEW_TAG" >&2
echo "---- 앱 로그 (마지막 80줄) ----" >&2
compose logs --tail=80 app >&2 || true

# ⑤ 이전 태그로 되돌리기
if [[ -z "$PREV_TAG" ]]; then
  echo "⚠️ 이전에 성공한 태그가 없어 되돌릴 수 없습니다 (처음 배포). 로그를 확인하세요." >&2
  exit 1
fi

echo "▶ 이전 태그로 되돌리기: $PREV_TAG" >&2
set_tag "$PREV_TAG"
APP_TAG="$PREV_TAG" compose pull || true
compose up -d --remove-orphans

if wait_healthy; then
  echo "↩️ $PREV_TAG 로 되돌렸습니다. $NEW_TAG 배포는 실패로 처리합니다." >&2
else
  echo "🚨 되돌린 $PREV_TAG 도 헬스체크에 실패했습니다. 바로 서버를 확인하세요." >&2
fi
exit 1
