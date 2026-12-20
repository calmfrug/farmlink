FROM eclipse-temurin:21-jre
RUN groupadd --gid 10001 farmlink \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin farmlink \
    && mkdir -p /data/uploads \
    && chown -R 10001:10001 /data/uploads
WORKDIR /app
COPY build/libs/app.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-Duser.timezone=Asia/Seoul", "-jar", "/app/app.jar"]
