import { expect, type Page } from '@playwright/test';

export const SEED_PASSWORD = 'E2eSeedPass1234';
export const ADMIN_EMAIL = process.env.ADMIN_EMAIL ?? 'admin@example.com';
export const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD ?? 'FakeAdmin1234!';

export function uniqueSuffix(): string {
  return `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
}

export function isoDate(daysFromToday: number): string {
  const date = new Date();
  date.setDate(date.getDate() + daysFromToday);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export async function signup(page: Page, email: string, name: string): Promise<void> {
  await page.goto('/signup');
  await page.getByLabel('이메일').fill(email);
  await page.getByLabel('비밀번호', { exact: true }).fill(SEED_PASSWORD);
  await page.getByLabel('비밀번호 확인').fill(SEED_PASSWORD);
  await page.getByLabel('이름').fill(name);
  await page.getByLabel('연락처').fill('010-5555-0000');
  await page.getByLabel('이용약관에 동의합니다 (필수)').check();
  await page.getByLabel('개인정보 수집·이용에 동의합니다 (필수)').check();
  await page.getByRole('button', { name: '가입하기' }).click();
  await expect(page).toHaveURL(/\/login\?signup=1/);
}

export async function login(page: Page, email: string, password: string): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('이메일').fill(email);
  await page.getByLabel('비밀번호').fill(password);
  await page.getByRole('button', { name: '로그인' }).click();
  await expect(page).not.toHaveURL(/\/login/);
}

export async function logout(page: Page): Promise<void> {
  await page
    .getByRole('navigation', { name: '주 메뉴' })
    .locator('button[aria-haspopup="menu"]')
    .click();
  await page.getByRole('menuitem', { name: '로그아웃' }).click();
  await expect(page.getByRole('link', { name: '로그인' }).first()).toBeVisible();
}
