import { expect, test, toast } from './support';

const TITLE = '모바일 출근 공고';

test('[APP-04] 좁은 화면에서 메뉴로 내 지원을 열어 출근을 신고한다', async ({ openAs }) => {
  const page = await openAs('e2e-seed-mobile-worker@example.com');
  await page.goto('/jobs');
  await page.getByRole('button', { name: '메뉴' }).click();
  await page.getByRole('link', { name: '내 지원' }).click();

  const item = page.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: TITLE });
  await item.getByRole('button', { name: '근무일' }).click();
  await item.getByRole('button', { name: '출근 신고' }).click();
  const dialog = page.getByRole('dialog', { name: '출근을 신고할까요?' });
  await dialog.getByLabel('현장 확인 코드').fill('135790');
  await dialog.getByRole('button', { name: '출근 신고' }).click();

  await expect(toast(page, '출근을 신고했어요')).toBeVisible();
  await expect(item.getByText(/^출근 신고 \d{2}:\d{2} \(현장 확인\)$/)).toBeVisible();
});
