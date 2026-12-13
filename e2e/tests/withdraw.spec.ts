import { expect, test } from '@playwright/test';
import { login, SEED_PASSWORD, signup, uniqueSuffix } from './support';

test('[MEM-05] 탈퇴 차단 조건', async ({ page }) => {
  await test.step('공고를 가진 회원의 탈퇴는 차단 안내와 정리 링크를 보인다', async () => {
    await login(page, 'e2e-seed-owner@example.com', SEED_PASSWORD);
    await page.goto('/my');
    await page.getByRole('button', { name: '탈퇴', exact: true }).click();
    const modal = page.getByRole('dialog', { name: '탈퇴할까요?' });
    await modal.getByLabel('비밀번호').fill(SEED_PASSWORD);
    await modal.getByRole('button', { name: '탈퇴하기' }).click();

    await expect(modal.getByText('진행 중인 공고, 근무, 미지급 정산이 있어 탈퇴할 수 없습니다.')).toBeVisible();
    await expect(modal.getByRole('link', { name: '내 공고' })).toHaveAttribute('href', '/my/jobs');
    await expect(modal.getByRole('link', { name: '내 지원' })).toHaveAttribute('href', '/my/applications');
    await expect(modal.getByRole('link', { name: '정산' })).toHaveAttribute('href', '/my/settlements');
    await modal.getByRole('button', { name: '닫기' }).click();
    await page.getByRole('button', { name: '로그아웃' }).click();
  });

  await test.step('조건이 없는 새 회원은 탈퇴한다', async () => {
    const email = `e2e-withdraw-${uniqueSuffix()}@example.com`;
    await signup(page, email, '탈퇴회원');
    await login(page, email, SEED_PASSWORD);
    await page.goto('/my');
    await page.getByRole('button', { name: '탈퇴', exact: true }).click();
    const modal = page.getByRole('dialog', { name: '탈퇴할까요?' });
    await modal.getByLabel('비밀번호').fill(SEED_PASSWORD);
    await modal.getByRole('button', { name: '탈퇴하기' }).click();

    await expect(page).toHaveURL(/\/jobs$/);
    await expect(page.getByText('탈퇴했습니다.')).toBeVisible();
  });
});
