import { statSync } from 'node:fs';
import { ADMIN_EMAIL, ADMIN_PASSWORD, expect, isoDate, test, toast } from './support';

const JOB_TITLE = '시드 검색 공고';
const OTHER_OPEN_TITLE = '내리지 않은 공고';
const PERIOD = `/jobs?dateFrom=${isoDate(1)}&dateTo=${isoDate(20)}`;
const REPORTER = '제보자시드';
const TARGET = '피신고자시드';

test('[JOB-04][RPT-04] 관리자 공고 내리기와 신고 처리', async ({ openAs }) => {
  const page = await openAs(ADMIN_EMAIL, ADMIN_PASSWORD);

  await test.step('공고를 내리면 검색에서 사라진다', async () => {
    await page.goto(PERIOD);
    await expect(page.getByText(JOB_TITLE)).toBeVisible();

    await page.goto('/admin/jobs');
    await page.getByRole('link', { name: JOB_TITLE }).click();
    await page.getByRole('button', { name: '내리기', exact: true }).click();
    const modal = page.getByRole('dialog', { name: '공고를 내릴까요?' });
    await modal.getByLabel('내린 사유').fill('E2E 내린 사유');
    await modal.getByRole('button', { name: '내리기' }).click();
    await expect(toast(page, '공고를 내렸어요')).toBeVisible();

    await page.goto(PERIOD);
    await expect(page.getByText(OTHER_OPEN_TITLE)).toBeVisible();
    await expect(page.getByText(JOB_TITLE)).toHaveCount(0);
  });

  await test.step('RECEIVED 신고를 승인하면 차단이 생긴다', async () => {
    await page.goto('/admin/reports');
    const row = page.getByRole('row').filter({ hasText: TARGET });
    await row.getByRole('link').click();
    await page.getByLabel('처리 사유').fill('E2E 승인 사유');
    await page.getByRole('button', { name: '승인', exact: true }).click();
    await page
      .getByRole('alertdialog', { name: '신고를 승인할까요?' })
      .getByRole('button', { name: '승인' })
      .click();
    await expect(toast(page, '승인했어요')).toBeVisible();
    const result = page.getByRole('region', { name: '처리 결과' });
    await expect(result).toContainText(/차단 번호\s*\d+/);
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

test('(ID 없음) 관리자 화면이 보내는 요청의 Referer에 검색어가 없다', async ({ openAs }) => {
  const page = await openAs(ADMIN_EMAIL, ADMIN_PASSWORD);
  const me = page.waitForRequest((request) => request.url().endsWith('/api/members/me'));

  await page.goto('/admin/members?keyword=e2e-secret');

  const referer = await (await me).headerValue('referer');
  expect(referer).toBe(`${new URL(page.url()).origin}/`);
});
