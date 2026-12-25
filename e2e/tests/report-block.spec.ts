import { ADMIN_EMAIL, ADMIN_PASSWORD, expect, test, toast } from './support';

const TITLE = '차단할 구인자 공고';
const TARGET = '차단구인자';
const SEARCH = `/jobs?${new URLSearchParams({ keyword: TITLE }).toString()}`;

test('[RPT-01][RPT-04][RPT-06] 신고 승인 뒤 상대 공고가 검색에서 빠지고 지원이 막힌다', async ({
  openAs,
}) => {
  const worker = await openAs('e2e-seed-block-worker@example.com');
  const admin = await openAs(ADMIN_EMAIL, ADMIN_PASSWORD);

  await test.step('작업자가 공고에서 구인자를 신고한다', async () => {
    await worker.goto(SEARCH);
    await worker.getByRole('link', { name: TITLE }).click();
    await worker.getByRole('button', { name: '신고하기' }).click();
    const dialog = worker.getByRole('dialog', { name: '신고하기' });
    const reason = dialog.getByRole('combobox', { name: '사유 유형' });
    await reason.press('Enter');
    await expect(worker.getByRole('option', { name: '기타', exact: true })).toBeVisible();
    await reason.press('End');
    await reason.press('Enter');
    await expect(reason).toHaveText('기타');
    await dialog.getByLabel('신고 내용').fill('E2E 신고 내용입니다.');
    await dialog.getByRole('button', { name: '신고하기' }).click();
    await expect(toast(worker, '신고를 접수했어요')).toBeVisible();
  });

  await test.step('관리자가 신고를 승인한다', async () => {
    await admin.goto('/admin/reports');
    await admin.getByRole('row').filter({ hasText: TARGET }).getByRole('link').first().click();
    await admin.getByLabel('처리 사유').fill('E2E 승인 사유');
    await admin.getByRole('button', { name: '승인', exact: true }).click();
    await admin
      .getByRole('alertdialog', { name: '신고를 승인할까요?' })
      .getByRole('button', { name: '승인' })
      .click();
    await expect(toast(admin, '승인했어요')).toBeVisible();
  });

  await test.step('열어 둔 공고에서 지원하면 막힌다', async () => {
    await worker.getByRole('button', { name: '지원하기' }).click();
    await expect(toast(worker, '차단 관계인 회원의 공고에는 지원할 수 없어요.')).toBeVisible();
  });

  await test.step('작업자의 검색에서 공고가 빠지고 관리자에게는 그대로 보인다', async () => {
    await admin.goto(SEARCH);
    await expect(admin.getByRole('link', { name: TITLE })).toBeVisible();
    await worker.goto(SEARCH);
    await expect(worker.getByRole('heading', { name: '조건에 맞는 공고가 없어요.' })).toBeVisible();
    await expect(worker.getByRole('link', { name: TITLE })).toHaveCount(0);
  });
});
