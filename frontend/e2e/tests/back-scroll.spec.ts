import { expect, test } from '@playwright/test';

test('(ID 없음) 목록이 아닌 화면으로 뒤로 가면 맨 위에서 시작한다', async ({ page }) => {
  const main = page.getByRole('main');
  const heading = (name: string) => page.getByRole('heading', { level: 1, name });
  const scrollTop = () => main.evaluate((element) => element.scrollTop);
  await page.setViewportSize({ width: 800, height: 320 });
  await page.goto('/signup');
  await expect(heading('가입')).toBeVisible();
  await main.getByRole('link', { name: '로그인' }).click();
  await expect(heading('로그인')).toBeVisible();
  await main.evaluate((element) => element.scrollTo(0, 100));
  expect(await scrollTop()).toBe(100);

  await page.goBack();

  await expect(heading('가입')).toBeVisible();
  await expect.poll(scrollTop).toBe(0);
});
