import { expect, test } from '@playwright/test';

test('[JOB-03] 공고 더 보기와 뒤로 가기', async ({ page }) => {
  const rows = page.getByRole('link', { name: /^더보기 공고 \d+$/ });
  const main = page.getByRole('main');
  const scrollTop = () => main.evaluate((element) => element.scrollTop);

  await test.step('더 보기로 45건을 겹치지 않게 끝까지 본다', async () => {
    await page.goto('/jobs?regionCode=50');
    await expect(rows).toHaveCount(20);
    await page.getByRole('button', { name: '더 보기' }).click();
    await expect(rows).toHaveCount(40);
    await page.getByRole('button', { name: '더 보기' }).click();
    await expect(rows).toHaveCount(45);
    await expect(page.getByRole('button', { name: '더 보기' })).toHaveCount(0);
    expect(new Set(await rows.allTextContents()).size).toBe(45);
  });

  await test.step('상세에서 뒤로 오면 불러온 목록과 스크롤 위치가 그대로다', async () => {
    const target = rows.nth(35);
    await target.scrollIntoViewIfNeeded();
    const before = await scrollTop();
    expect(before).toBeGreaterThan(0);
    await target.click();
    await expect(page).toHaveURL(/\/jobs\/\d+$/);
    await expect(page.getByRole('heading', { level: 1 })).toBeInViewport();
    await page.goBack();
    await expect(rows).toHaveCount(45);
    await expect.poll(scrollTop).toBe(before);
  });
});
