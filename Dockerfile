# cd.yml에서 ./gradlew build로 만든 jar를 이미지에 담습니다 (저장소 루트에 둡니다)
# build.gradle에 아래 설정을 넣어 jar 이름을 app.jar 하나로 고정합니다.
#   bootJar { archiveFileName = 'app.jar' }
#   jar { enabled = false }
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY build/libs/app.jar app.jar
ENV TZ=Asia/Seoul
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
