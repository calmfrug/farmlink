import { expect, test, toast } from './support';

const TITLE = '모바일 출근 공고';

test('[APP-04] 좁은 화면에서 아래 메뉴로 내 지원을 열어 출근을 신고한다', async ({ openAs }) => {
  const page = await openAs('e2e-seed-mobile-worker@example.com');
  await page.goto('/jobs');
  await page.getByRole('navigation', { name: '아래 메뉴' }).getByRole('link', { name: '내 일정' }).click();

  const item = page.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: TITLE });
  await item.getByRole('button', { name: '근무일' }).click();
  await item.getByRole('button', { name: '출근 신고' }).click();
  const dialog = page.getByRole('dialog', { name: '출근을 신고할까요?' });
  await dialog.getByLabel('현장 확인 코드').fill('135790');
  await dialog.getByRole('button', { name: '출근 신고' }).click();

  await expect(toast(page, '출근을 신고했어요')).toBeVisible();
  await expect(item.getByText(/^출근 신고 \d{2}:\d{2} \(현장 확인\)$/)).toBeVisible();
});

test('[MEM-01] 375 폭의 가입 화면은 이름과 연락처를 한 줄에 하나씩 두어 번호가 잘리지 않는다', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 });
  await page.goto('/signup');
  const name = page.getByLabel('이름');
  const phone = page.getByLabel('연락처');
  await phone.fill('01055550000');
  await expect(phone).toHaveValue('010-5555-0000');

  const nameBox = await name.boundingBox();
  const phoneBox = await phone.boundingBox();
  expect(phoneBox?.y).toBeGreaterThan((nameBox?.y ?? 0) + (nameBox?.height ?? 0));
  expect(phoneBox?.x).toBe(nameBox?.x);
  expect(await phone.evaluate((input) => input.scrollWidth - input.clientWidth)).toBeLessThanOrEqual(0);
});
