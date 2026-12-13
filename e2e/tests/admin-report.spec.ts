import { statSync } from 'node:fs';
import { expect, test } from '@playwright/test';
import { ADMIN_EMAIL, ADMIN_PASSWORD, login } from './support';

const JOB_TITLE = '시드 승인 대기 공고';
const REPORTER = '신고자시드';
const TARGET = '피신고자시드';

test('[RPT-04] 관리자 승인과 신고 처리', async ({ page }) => {
  await login(page, ADMIN_EMAIL, ADMIN_PASSWORD);

  await test.step('PENDING 공고를 승인하면 검색에 보인다', async () => {
    await page.goto('/admin/jobs');
    await page.getByRole('link', { name: JOB_TITLE }).click();
    await page.getByRole('button', { name: '승인', exact: true }).click();
    await page
      .getByRole('dialog', { name: '공고를 승인할까요?' })
      .getByRole('button', { name: '승인' })
      .click();
    await expect(page.getByText('승인했습니다.')).toBeVisible();
    await expect(page).toHaveURL(/\/admin\/jobs(\?|$)/);

    await page.goto('/jobs');
    await expect(page.getByText(JOB_TITLE)).toBeVisible();
  });

  await test.step('RECEIVED 신고를 승인하면 차단이 생긴다', async () => {
    await page.goto('/admin/reports');
    const row = page.getByRole('row').filter({ hasText: TARGET });
    await row.getByRole('link').click();
    await page.getByLabel('처리 사유').fill('E2E 승인 사유');
    await page.getByRole('button', { name: '승인', exact: true }).click();
    await page
      .getByRole('dialog', { name: '신고를 승인할까요?' })
      .getByRole('button', { name: '승인' })
      .click();
    await expect(page.getByText('승인했습니다.')).toBeVisible();
    const result = page.getByRole('region', { name: '처리 결과' });
    await expect(result.getByText('차단 번호').locator('xpath=following-sibling::dd')).toHaveText(/^\d+$/);
  });

  await test.step('차단 목록에 두 회원의 활성 차단이 보인다', async () => {
    await page.goto('/admin/blocks');
    const row = page.getByRole('row').filter({ hasText: REPORTER }).filter({ hasText: TARGET });
    await expect(row).toBeVisible();
    await expect(row.getByText('차단 중')).toBeVisible();
  });

  await test.step('통계 엑셀을 실제 브라우저가 저장한다', async () => {
    await page.goto('/admin');
    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', { name: '통계 엑셀' }).click();
    const download = await downloadPromise;
    expect(download.suggestedFilename()).toMatch(/^farmlink-stats-\d{8}\.xlsx$/);
    const path = await download.path();
    expect(statSync(path).size).toBeGreaterThan(0);
  });
});
