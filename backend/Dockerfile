# 빌드: 테스트는 CI에서 실행한다 (Testcontainers는 docker build 안에서 Docker를 쓸 수 없다).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN ./gradlew --no-daemon --quiet dependencies
COPY src src
RUN ./gradlew --no-daemon bootJar -x test

FROM eclipse-temurin:21-jre
ARG UPLOAD_DIR=/data/uploads
ENV UPLOAD_DIR=${UPLOAD_DIR} TZ=Asia/Seoul
WORKDIR /app
RUN groupadd --system --gid 10001 farmlink \
    && useradd --system --uid 10001 --gid farmlink --no-create-home farmlink \
    && mkdir -p "${UPLOAD_DIR}" \
    && chown farmlink:farmlink "${UPLOAD_DIR}"
COPY --from=build /workspace/build/libs/app.jar app.jar
USER farmlink
EXPOSE 8080
ENTRYPOINT ["java", "-Duser.timezone=Asia/Seoul", "-jar", "app.jar"]
