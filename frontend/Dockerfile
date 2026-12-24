FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_KAKAO_MAP_KEY
ENV VITE_KAKAO_MAP_KEY=$VITE_KAKAO_MAP_KEY
RUN npm run build

FROM nginxinc/nginx-unprivileged:alpine
USER root
# 기본 이미지가 다시 나오기 전에 배포판이 먼저 낸 보안 수정을 받는다.
RUN apk upgrade --no-cache
USER 101:101
COPY nginx-main.conf /etc/nginx/nginx.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
