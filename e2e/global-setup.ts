import { execFileSync } from 'node:child_process';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const seedDir = join(dirname(fileURLToPath(import.meta.url)), 'seed');

function mysql(args: string[], input?: string): string {
  return execFileSync(
    'docker',
    [
      'compose',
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

export default function globalSetup(): void {
  const seeded = mysql([
    '-N',
    '-e',
    "SELECT COUNT(*) FROM member WHERE email LIKE 'e2e-seed-%'",
  ]).trim();
  if (seeded !== '0') {
    return;
  }
  for (const file of readdirSync(seedDir).filter((name) => name.endsWith('.sql')).sort()) {
    mysql([], readFileSync(join(seedDir, file), 'utf8'));
  }
}
