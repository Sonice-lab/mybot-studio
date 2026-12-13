# 웹 이미지 — Nginx + React 빌드 결과 + 고객사 예시 페이지 (여기서 빌드하지 않음)
#   빌드 위치: 저장소 루트 (docker build -f infra/docker/web.Dockerfile .)
#   이미지에 들어가는 파일은 web.Dockerfile.dockerignore 에서 제한
FROM nginx:stable-alpine

# 설정 템플릿: 컨테이너가 시작될 때 ${APP_DOMAIN}만 실제 값으로 바꿔 conf.d/default.conf를 만듦
#   (필터를 걸어 Nginx 변수 $host 등은 그대로 둠)
ENV NGINX_ENVSUBST_FILTER=APP_DOMAIN
COPY infra/nginx/default.conf.template /etc/nginx/templates/default.conf.template

# 플랫폼 화면 (React)
COPY frontend/dist /usr/share/nginx/html

# 위젯 테스트용 고객사 예시 페이지 (shop-a·b·c·agency)
COPY infra/web/shops /usr/share/nginx/shops
