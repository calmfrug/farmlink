import { expect, test, toast } from './support';

const TITLE = '오늘 출근 공고';

test('[APP-04][PAY-01][PAY-02] 출근 처리에서 지급 완료까지', async ({ openAs }) => {
  const page = await openAs('e2e-seed-attendance-poster@example.com');

  await test.step('구인자가 지원자 관리에서 출근 체크를 열어 출근으로 처리한다', async () => {
    await page.goto('/my/jobs');
    await page.getByRole('listitem').filter({ hasText: TITLE }).getByRole('link', { name: '지원자 관리' }).click();
    await page.getByRole('link', { name: '출근 체크' }).click();
    await page.getByRole('button', { name: '출근', exact: true }).click();
    await expect(toast(page, '출근 처리했어요')).toBeVisible();
  });

  await test.step('지원이 근무완료가 되고 정산으로 이어진다', async () => {
    const summary = page.getByRole('region', { name: '지원 요약' });
    await expect(summary.getByText('근무완료', { exact: true })).toBeVisible();
    await page.getByRole('link', { name: '정산 보기' }).click();
    const row = page.getByRole('list', { name: '정산' }).getByRole('listitem').filter({ hasText: TITLE });
    await expect(row.getByText('미지급', { exact: true })).toBeVisible();
  });

  await test.step('구인자가 지급 완료로 표시한다', async () => {
    const row = page.getByRole('list', { name: '정산' }).getByRole('listitem').filter({ hasText: TITLE });
    await row.getByRole('button', { name: '지급 완료' }).click();
    await page
      .getByRole('alertdialog', { name: '지급 완료로 표시할까요?' })
      .getByRole('button', { name: '표시' })
      .click();
    await expect(toast(page, '지급 완료로 표시했어요')).toBeVisible();
    await expect(row.getByText('미지급', { exact: true })).toHaveCount(0);
    await expect(row.getByText('지급 완료', { exact: true })).toBeVisible();
  });
});
