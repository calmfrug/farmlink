FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_KAKAO_MAP_KEY
ENV VITE_KAKAO_MAP_KEY=$VITE_KAKAO_MAP_KEY
RUN npm run build
# nginx가 요청마다 압축하면 응답이 끝날 때까지 메모리를 쥔다. 원본은 gzip을 받지 않는 클라이언트에 준다.
RUN find dist/assets -type f \( -name '*.js' -o -name '*.css' \) -exec gzip -9 -k {} +

FROM nginxinc/nginx-unprivileged:1.31.7-alpine
USER root
# 기본 이미지가 다시 나오기 전에 배포판이 먼저 낸 보안 수정을 받는다.
RUN apk upgrade --no-cache
USER 101:101
# 로그 시각을 backend와 같은 한국 시각으로 남긴다. 시간대 파일이 없는 이미지라 이름 대신 UTC와의 차이로 적는다.
ENV TZ=KST-9
COPY nginx-main.conf /etc/nginx/nginx.conf
COPY nginx-common.conf /etc/nginx/nginx-common.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
