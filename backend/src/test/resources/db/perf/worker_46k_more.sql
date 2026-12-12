SET SESSION cte_max_recursion_depth = 46000;

INSERT INTO member (email, password, name, member_type, status, grade_code, created_at, updated_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 46000)
SELECT CONCAT('perf-worker-more', n, '@perf.local'), 'not-a-login-hash', CONCAT('성능작업자추가', n),
       'USER', 'ACTIVE', 'SPROUT', NOW(), NOW()
FROM seq;

ANALYZE TABLE member;
