# 빌드: 테스트는 CI에서 실행한다 (Testcontainers는 docker build 안에서 Docker를 쓸 수 없다).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true
COPY src src
RUN ./gradlew --no-daemon bootJar -x test

FROM eclipse-temurin:21-jre
ARG UPLOAD_DIR=/data/uploads
ENV UPLOAD_DIR=${UPLOAD_DIR} TZ=Asia/Seoul
WORKDIR /app
RUN mkdir -p "${UPLOAD_DIR}"
COPY --from=build /workspace/build/libs/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
