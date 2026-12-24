FROM eclipse-temurin:21-jre
# 기본 이미지가 다시 나오기 전에 배포판이 먼저 낸 보안 수정을 받는다.
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y && rm -rf /var/lib/apt/lists/*
RUN groupadd --gid 10001 farmlink \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin farmlink \
    && mkdir -p /data/uploads \
    && chown -R 10001:10001 /data/uploads
WORKDIR /app
COPY build/libs/app.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
# JDK는 파일을 읽고 쓸 때 만든 힙 밖 버퍼를 스레드마다 남겨 둔다. 값이 없으면 사진 크기의 버퍼가 요청 스레드 수만큼 쌓인다. 128 KB는 JDK가 소켓에 쓰는 버퍼의 최대 크기다.
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-Djdk.nio.maxCachedBufferSize=131072", "-Duser.timezone=Asia/Seoul", "-jar", "/app/app.jar"]
