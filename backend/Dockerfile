# 빌드 단계: 테스트는 CI가 돌리므로 이미지 빌드에서는 건너뛴다(Testcontainers 불필요).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null
COPY src src
RUN ./gradlew --no-daemon bootJar -x test

# 실행 단계: 비루트 UID/GID 10001, 업로드 디렉터리는 이미지에서 만들고 소유를 넘긴다.
FROM eclipse-temurin:21-jre
ARG UPLOAD_DIR=/data/uploads
RUN groupadd --gid 10001 farmlink \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin farmlink \
    && mkdir -p "${UPLOAD_DIR}" \
    && chown -R 10001:10001 "${UPLOAD_DIR}"
WORKDIR /app
COPY --from=build /workspace/build/libs/app.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-Duser.timezone=Asia/Seoul", "-jar", "/app/app.jar"]
