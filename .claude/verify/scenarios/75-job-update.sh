# JOB-01: 공고 수정. API "공고" 표의 PATCH /api/jobs/{id} 행, "공고" 규칙의 수정 항목과 "공고 수정 판정 순서", "공통" PATCH 본문 문단(공고 PATCH 예외).
admin_email=$(dc exec -T backend printenv ADMIN_EMAIL)
admin_pw=$(dc exec -T backend printenv ADMIN_PASSWORD)
poster_email="jobu${RUN_ID}@example.com"
other_email="jobo${RUN_ID}@example.com"
worker_email="jobw${RUN_ID}@example.com"
default_jar="$jar"
poster_jar="$out/upd-poster-cookies.txt"
other_jar="$out/upd-other-cookies.txt"
worker_jar="$out/upd-worker-cookies.txt"
anon_jar="$out/upd-anon-cookies.txt"
admin_jar="$out/upd-admin-cookies.txt"
rm -f "$poster_jar" "$other_jar" "$worker_jar" "$anon_jar" "$admin_jar"

seoul_day() { python3 -c "import datetime,zoneinfo,sys;print((datetime.datetime.now(zoneinfo.ZoneInfo('Asia/Seoul')).date()+datetime.timedelta(days=int(sys.argv[1]))).isoformat())" "$1"; }
d1=$(seoul_day 3)
n1=$(seoul_day 5)
n2=$(seoul_day 6)
n3=$(seoul_day 8)
today=$(seoul_day 0)
job_body='{"title":"수정 공고","regionCode":"47","cropCode":"APPLE","workTypeCode":"HARVEST","address":"경북 안동시 임동면 사과로 12","startTime":"08:00","endTime":"17:00","headcount":2,"dailyWage":110000,"description":"점심 제공","workDates":["'"$d1"'"]}'

jar="$poster_jar"
csrf
call POST /api/auth/signup "{\"email\":\"$poster_email\",\"password\":\"verifyPass1\",\"name\":\"수정구인자\",\"phone\":\"010-1234-5678\",\"agreeTerms\":true,\"agreePrivacy\":true}"
expect_status 201 "구인자 가입 201"
call POST /api/auth/login "{\"email\":\"$poster_email\",\"password\":\"verifyPass1\"}"
expect_status 200 "구인자 로그인 200"
csrf
call POST /api/jobs "$job_body"
expect_status 201 "OPEN 공고 등록 201"
edit_job=$(echo "$body" | jq -r '.id')
call POST /api/jobs "$job_body"
expect_status 201 "내릴 공고 등록 201"
hidden_job=$(echo "$body" | jq -r '.id')
call POST /api/jobs "$job_body"
expect_status 201 "지원 없는 OPEN 공고 등록 201"
open_job=$(echo "$body" | jq -r '.id')
call POST /api/jobs "$job_body"
expect_status 201 "지원 받을 OPEN 공고 등록 201"
applied_job=$(echo "$body" | jq -r '.id')

jar="$admin_jar"
csrf
call POST /api/auth/login "{\"email\":\"$admin_email\",\"password\":\"$admin_pw\"}"
expect_status 200 "관리자 로그인 200"
csrf
call POST "/api/admin/jobs/$hidden_job/hide" '{"reason":"작업 내용 불명확"}'
expect_status 200 "공고 내리기 200"
call PATCH "/api/jobs/$open_job" '{"title":"관리자 수정"}'
expect_status 403 "관리자 수정 403"
expect_body '.code == "FORBIDDEN"' "관리자 수정 FORBIDDEN"

jar="$anon_jar"
csrf
call PATCH "/api/jobs/$open_job" '{"title":"비로그인 수정"}'
expect_status 401 "비로그인 수정 401"
expect_body '.code == "UNAUTHORIZED"' "비로그인 수정 UNAUTHORIZED"

jar="$other_jar"
csrf
call POST /api/auth/signup "{\"email\":\"$other_email\",\"password\":\"verifyPass1\",\"name\":\"다른회원\",\"phone\":\"010-3456-7890\",\"agreeTerms\":true,\"agreePrivacy\":true}"
expect_status 201 "다른 회원 가입 201"
call POST /api/auth/login "{\"email\":\"$other_email\",\"password\":\"verifyPass1\"}"
expect_status 200 "다른 회원 로그인 200"
csrf
call PATCH "/api/jobs/$open_job" '{"title":"남의 공고 수정"}'
expect_status 403 "다른 회원의 OPEN 공고 수정 403"
expect_body '.code == "FORBIDDEN"' "다른 회원의 OPEN 공고 FORBIDDEN"
call PATCH "/api/jobs/$edit_job" '{"title":"남의 공고 수정"}'
expect_status 403 "다른 회원의 OPEN 공고 title 수정 403"
expect_body '.code == "FORBIDDEN"' "다른 회원의 OPEN 공고 title FORBIDDEN"
call PATCH "/api/jobs/$hidden_job" '{"title":"남의 공고 수정"}'
expect_status 404 "다른 회원의 HIDDEN 공고 수정 404"
expect_body '.code == "NOT_FOUND"' "다른 회원의 HIDDEN 공고 NOT_FOUND"

jar="$worker_jar"
csrf
call POST /api/auth/signup "{\"email\":\"$worker_email\",\"password\":\"verifyPass1\",\"name\":\"수정작업자\",\"phone\":\"010-2345-6789\",\"agreeTerms\":true,\"agreePrivacy\":true}"
expect_status 201 "작업자 가입 201"
call POST /api/auth/login "{\"email\":\"$worker_email\",\"password\":\"verifyPass1\"}"
expect_status 200 "작업자 로그인 200"
csrf
call POST "/api/jobs/$applied_job/applications" "$(all_dates $applied_job)"
expect_status 201 "OPEN 공고 지원 201"

jar="$poster_jar"
sed -i.bak '/XSRF-TOKEN/d' "$poster_jar"
call PATCH "/api/jobs/$edit_job" '{"title":"토큰 없음"}'
expect_status 403 "CSRF 토큰 없는 수정 403"
expect_body '.code == "CSRF_INVALID"' "수정 CSRF 오류 code"
csrf

call PATCH "/api/jobs/$edit_job" '{}'
expect_status 400 "빈 본문 수정 400"
expect_body '.code == "INVALID_INPUT"' "빈 본문 INVALID_INPUT"

call PATCH "/api/jobs/$edit_job" '{"title":"바뀐 제목"}'
expect_status 200 "OPEN 공고 title 수정 200"
expect_body ".id == $edit_job and .status == \"OPEN\" and .title == \"바뀐 제목\"" "OPEN 유지와 title 반영"

call PATCH "/api/jobs/$edit_job" "{\"workDates\":[\"$n3\",\"$n1\",\"$n2\"]}"
expect_status 200 "workDates 3개 수정 200"
expect_body ".workDates == [\"$n1\",\"$n2\",\"$n3\"] and .firstWorkDate == \"$n1\" and .lastWorkDate == \"$n3\" and .workDayCount == 3" "작업일 교체와 첫·마지막 작업일 재계산"

call PATCH "/api/jobs/$edit_job" "{\"workDates\":[\"$today\"]}"
expect_status 400 "오늘 날짜 workDates 수정 400"
expect_body '.code == "INVALID_INPUT" and any(.fieldErrors[]; .field == "workDates")' "오늘 날짜 field workDates"

call PATCH "/api/jobs/$hidden_job" '{"description":"작업 내용 보강"}'
expect_status 409 "내린 공고 description 수정 409"
expect_body '.code == "INVALID_STATE"' "HIDDEN 공고 수정 INVALID_STATE"
call GET "/api/jobs/$hidden_job"
expect_status 200 "수정 거부 뒤 작성자 상세 200"
expect_body '.status == "HIDDEN" and .hiddenReason == "작업 내용 불명확" and .description != "작업 내용 보강"' "수정 거부 뒤 HIDDEN·내린 사유 유지"

call PATCH "/api/jobs/$open_job" '{"description":"설명만 수정"}'
expect_status 200 "지원 없는 OPEN 공고 description 수정 200"
expect_body '.status == "OPEN" and .description == "설명만 수정"' "지원 없는 OPEN 유지"

call PATCH "/api/jobs/$applied_job" '{"description":"지원 있는 공고 설명"}'
expect_status 200 "지원 있는 OPEN 공고 description 수정 200"
expect_body '.status == "OPEN" and .description == "지원 있는 공고 설명"' "지원 있는 OPEN 유지"

call PATCH "/api/jobs/$applied_job" '{"title":"수정 공고"}'
expect_status 409 "지원 있는 OPEN 공고 title 수정 409"
expect_body '.code == "INVALID_STATE"' "제한 항목 INVALID_STATE"
call GET "/api/jobs/$applied_job"
expect_status 200 "제한 항목 거부 뒤 상세 200"
expect_body '.status == "OPEN" and .title == "수정 공고"' "제한 항목 거부 뒤 상태·값 유지"

# E-04, D250: 모집 인원을 어느 작업일의 수락 인원보다 줄이는 수정은 409 INVALID_STATE. 수락 이력(COMPLETED)은 배치 전이라 수락 인원을 SQL로 만든다.
sql() { dc exec -T mysql sh -c 'mysql -N --default-character-set=utf8mb4 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null' <<<"$1"; }
sql "UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = $edit_job"
call PATCH "/api/jobs/$edit_job" '{"headcount":1}'
expect_status 409 "수락 인원보다 작은 모집 인원 수정 409"
expect_body '.code == "INVALID_STATE"' "수락 인원 미만 headcount INVALID_STATE"
call PATCH "/api/jobs/$edit_job" '{"headcount":2}'
expect_status 200 "수락 인원과 같은 모집 인원 수정 200"

rm -f "$poster_jar" "$poster_jar.bak" "$other_jar" "$worker_jar" "$anon_jar" "$admin_jar"
jar="$default_jar"
rm -f "$jar"
