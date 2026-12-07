#!/usr/bin/env bash
# 사용법: wait-for.sh <url> [timeout_seconds=120]
# URL이 HTTP 200을 줄 때까지 2초 간격으로 확인한다. 시간 초과 시 exit 1.
url="${1:?usage: wait-for.sh <url> [timeout_seconds]}"
timeout="${2:-120}"
start=$(date +%s)
while true; do
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$url" || true)
  if [ "$code" = "200" ]; then echo "ready: $url"; exit 0; fi
  if [ $(( $(date +%s) - start )) -ge "$timeout" ]; then
    echo "timeout after ${timeout}s: $url (last status: ${code:-none})" >&2
    exit 1
  fi
  sleep 2
done
