# 백엔드 이미지 — GitHub Actions에서 미리 만든 app.jar만 복사 (여기서 빌드하지 않음)
#   빌드 위치: 저장소 루트 (docker build -f infra/docker/app.Dockerfile .)
#   이미지에 들어가는 파일은 app.Dockerfile.dockerignore 에서 app.jar 하나로 제한
#   arm64(t4g)·amd64(c7i-flex 상향 대비) 두 가지로 빌드
FROM eclipse-temurin:21-jre

WORKDIR /app

# root가 아닌 사용자로 실행
RUN groupadd --system app && useradd --system --gid app --no-create-home app

COPY backend/build/libs/app.jar /app/app.jar

USER app
EXPOSE 8080

# JAVA_OPTS는 서버 .env에서 받음 (t4g.small 기준 -Xmx1g)
ENV JAVA_OPTS=""
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
