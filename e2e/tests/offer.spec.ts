import { expect, test } from '@playwright/test';
import { login, logout, SEED_PASSWORD, toast } from './support';

test('[SEK-04] 구직 글 제안과 수락 흐름', async ({ page }) => {
  await test.step('구인자가 구직 글에 일을 제안한다', async () => {
    await login(page, 'e2e-seed-offer-poster@example.com', SEED_PASSWORD);
    await page.goto('/seekers');
    await page.getByRole('link', { name: '제안받을 구직 글' }).click();
    await page.getByRole('button', { name: '일 제안 보내기' }).click();
    const dialog = page.getByRole('dialog', { name: '일 제안 보내기' });
    await dialog.getByRole('radio', { name: /제안용 모집 공고/ }).check();
    await dialog.getByRole('button', { name: '제안 보내기' }).click();
    await expect(toast(page, '일을 제안했어요. 작업자가 응답하면 알림이 와요.')).toBeVisible();
    await logout(page);
  });

  await test.step('구직자가 받은 제안을 수락한다', async () => {
    await login(page, 'e2e-seed-offer-seeker@example.com', SEED_PASSWORD);
    await page.goto('/my/offers');
    const row = page.getByRole('row').filter({ hasText: '제안용 모집 공고' });
    await row.getByRole('button', { name: '수락' }).click();
    await page
      .getByRole('alertdialog', { name: '이 제안을 수락할까요?' })
      .getByRole('button', { name: '수락' })
      .click();
    await expect(toast(page, '제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
    await row.getByRole('link', { name: '내 지원에서 보기' }).click();
  });

  await test.step('내 지원에서 ACCEPTED와 구인자 연락처를 확인한다', async () => {
    const row = page.getByRole('row').filter({ hasText: '제안용 모집 공고' });
    await expect(row.getByText('수락', { exact: true })).toBeVisible();
    await expect(row.getByRole('link', { name: '010-4000-0001' })).toBeVisible();
  });
});
