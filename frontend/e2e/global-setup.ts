import { execFileSync } from 'node:child_process';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const seedDir = join(dirname(fileURLToPath(import.meta.url)), 'seed');

function mysql(args: string[], input?: string): string {
  return execFileSync(
    'docker',
    [
      'compose',
      '-f',
      'deploy/docker-compose.yml',
      'exec',
      '-T',
      'mysql',
      'sh',
      '-c',
      'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE" "$@"',
      'mysql',
      ...args,
    ],
    { cwd: root, input, encoding: 'utf8' },
  );
}

function verifySeed(): void {
  const counts = mysql([
    '-N',
    '-e',
    `SELECT
       (SELECT COUNT(*) FROM job_application WHERE status = 'COMPLETED'
          AND DATE(finished_at) >= CURDATE() - INTERVAL 14 DAY) AS finished_in_window,
       (SELECT COUNT(*) FROM job_post WHERE status = 'OPEN'
          AND first_work_date > CURDATE()) AS open_in_future,
       (SELECT COUNT(*) FROM job_post JOIN member ON member.id = job_post.poster_id
          WHERE member.email = 'e2e-seed-owner@example.com' AND job_post.status = 'OPEN'
          AND job_post.first_work_date > CURDATE()) AS withdraw_blocker_open,
       (SELECT COUNT(*) FROM settlement WHERE status IN ('UNPAID', 'PAID')) AS settlements,
       (SELECT COUNT(*) FROM report WHERE status IN ('RECEIVED', 'ACCEPTED')) AS reports`,
  ])
    .trim()
    .split(/\s+/)
    .map(Number);
  if (counts.some((count) => count < 1)) {
    throw new Error(`E2E 시드가 ERD 기준과 다르다: ${counts.join(' ')}`);
  }
}

export default function globalSetup(): void {
  const seeded = mysql([
    '-N',
    '-e',
    "SELECT COUNT(*) FROM member WHERE email LIKE 'e2e-seed-%'",
  ]).trim();
  if (seeded !== '0') {
    throw new Error('신선한 스택에서 돌린다(ADR-016): docker compose -f deploy/docker-compose.yml down -v 뒤 다시 띄운다.');
  }
  for (const file of readdirSync(seedDir).filter((name) => name.endsWith('.sql')).sort()) {
    mysql([], readFileSync(join(seedDir, file), 'utf8'));
  }
  verifySeed();
}
