import { expect, test, type Page } from '@playwright/test';
import {
  isoDate,
  login,
  logout,
  SEED_PASSWORD,
  signup,
  STUB_LATITUDE,
  STUB_LONGITUDE,
  stubKakao,
  toast,
  uniqueSuffix,
} from './support';

async function pickDate(page: Page, date: string): Promise<void> {
  const [year = 0, month = 1, day = 1] = date.split('-').map(Number);
  const weekday = new Intl.DateTimeFormat('ko-KR', { weekday: 'long' }).format(
    new Date(year, month - 1, day),
  );
  const button = page.getByRole('button', {
    name: `${year}년 ${month}월 ${day}일 ${weekday}`,
    exact: true,
  });
  const pickable = async () => (await button.isVisible()) && (await button.isEnabled());
  for (let step = 0; step < 3 && !(await pickable()); step += 1) {
    await page.getByRole('button', { name: '다음 달' }).click();
  }
  await button.click();
}

async function pickOption(page: Page, label: string, option: string): Promise<void> {
  await page.getByRole('combobox', { name: label }).click();
  await page.getByRole('option', { name: option, exact: true }).click();
}

test('[APP-02][JOB-08][SEK-07] 구인·구직 전체 흐름', async ({ page }) => {
  test.setTimeout(60_000);
  const suffix = uniqueSuffix();
  const posterEmail = `e2e-poster-${suffix}@example.com`;
  const workerEmail = `e2e-worker-${suffix}@example.com`;
  const title = `E2E 사과 수확 ${suffix}`;
  const workDate = isoDate(3 + (Date.now() % 20));

  await stubKakao(page);

  await test.step('구인자가 가입하고 공고를 등록한다', async () => {
    await signup(page, posterEmail, '흐름구인자');
    await login(page, posterEmail, SEED_PASSWORD);
    await page.goto('/jobs/new');
    await page.getByLabel('제목').fill(title);
    await pickOption(page, '지역', '경북');
    await pickOption(page, '품목', '과수');
    await pickOption(page, '작업 종류', '수확');
    await page.getByLabel('세부 작업').fill('사과 수확');
    await page.getByLabel('주소', { exact: true }).fill('경북 영주시 테스트로 1');
    await page.getByLabel('주소 검색').fill('영주 테스트로');
    await page.getByRole('button', { name: '검색', exact: true }).click();
    await page.getByRole('list', { name: '검색 결과' }).getByRole('button').first().click();
    await pickDate(page, workDate);
    await page.getByLabel('시작 시간').pressSequentially('08:00');
    await page.getByLabel('모집 인원').fill('1');
    await page.getByLabel('일당').fill('100000');
    await page.getByRole('button', { name: '등록', exact: true }).click();
    await expect(toast(page, '공고를 올렸어요')).toBeVisible();
    await expect(page).toHaveURL(/\/my\/jobs/);
    await logout(page);
  });

  await test.step('작업자가 가입하고 검색에서 공고를 찾아 지원한다', async () => {
    await signup(page, workerEmail, '흐름작업자');
    await login(page, workerEmail, SEED_PASSWORD);
    await page.goto('/jobs');
    await page.getByRole('link', { name: title }).click();
    const content = page.getByRole('region', { name: '공고 내용' });
    await expect(content.getByText('과수', { exact: true })).toBeVisible();
    await expect(content.getByText('사과 수확', { exact: true })).toBeVisible();
    const map = page.getByTestId('kakao-map-stub');
    await expect(map).toHaveAttribute('data-lat', String(STUB_LATITUDE));
    await expect(map).toHaveAttribute('data-lng', String(STUB_LONGITUDE));
    await page.getByRole('button', { name: '지원하기' }).click();
    await expect(toast(page, '지원했어요')).toBeVisible();
    await page.goto('/my/applications');
    await expect(page.getByRole('row').filter({ hasText: title })).toBeVisible();
    await logout(page);
  });

  await test.step('구인자가 지원을 수락한다', async () => {
    await login(page, posterEmail, SEED_PASSWORD);
    await page.goto('/my/jobs');
    await page.getByRole('row').filter({ hasText: title }).getByRole('link', { name: '지원자 관리' }).click();
    await page.getByRole('button', { name: '수락', exact: true }).click();
    await page
      .getByRole('alertdialog', { name: '지원을 수락할까요?' })
      .getByRole('button', { name: '수락' })
      .click();
    await expect(toast(page, '수락했어요')).toBeVisible();
    await logout(page);
  });

  await test.step('작업자의 내 지원에서 수락을 확인한다', async () => {
    await login(page, workerEmail, SEED_PASSWORD);
    await page.goto('/my/applications');
    await expect(page.getByRole('row').filter({ hasText: title }).getByText('수락', { exact: true })).toBeVisible();
    await logout(page);
  });

  await test.step('시드 구인자가 지급 완료로 표시한다', async () => {
    await login(page, 'e2e-seed-flow-poster@example.com', SEED_PASSWORD);
    await page.goto('/my/settlements?as=POSTER');
    const row = page.getByRole('row').filter({ hasText: '시드 완료 공고' });
    await row.getByRole('button', { name: '지급 완료' }).click();
    await page
      .getByRole('alertdialog', { name: '지급 완료로 표시할까요?' })
      .getByRole('button', { name: '표시' })
      .click();
    await expect(toast(page, '지급 완료로 표시했어요')).toBeVisible();
    await expect(row.getByRole('button', { name: '지급 완료' })).toHaveCount(0);
    await expect(row.getByText('지급 완료', { exact: true })).toBeVisible();
  });

  await test.step('시드 구인자가 평가를 저장한다', async () => {
    await page.goto('/my/jobs');
    await page.getByRole('row').filter({ hasText: '시드 완료 공고' }).getByRole('link', { name: '지원자 관리' }).click();
    await page.getByRole('link', { name: '평가' }).click();
    await page.getByRole('radio', { name: '5점' }).click();
    await page.getByRole('button', { name: '저장' }).click();
    await expect(toast(page, '평가를 저장했어요')).toBeVisible();
    await expect(page).toHaveURL(/\/my\/jobs\/\d+\/applicants/);
  });

  await test.step('구인자가 시드작업자를 다시 부르기에 담고 공고와 날짜를 골라 제안한다', async () => {
    await page.getByRole('link', { name: '시드작업자' }).click();
    await page.getByRole('button', { name: '다시 부르기에 담기' }).click();
    await expect(toast(page, '다시 부르기에 담았어요')).toBeVisible();

    await page.goto('/my/favorites');
    const row = page.getByRole('row').filter({ hasText: '시드작업자' });
    await row.getByRole('button', { name: '일 제안 보내기' }).click();
    const dialog = page.getByRole('dialog', { name: '시드작업자님께 일 제안' });
    await dialog.getByRole('radio', { name: /다시 부르기 모집 공고/ }).check();
    await expect(dialog.getByRole('checkbox', { name: /모집 1명/ }).first()).toBeChecked();
    await dialog.getByRole('button', { name: '제안 보내기' }).click();
    await expect(toast(page, '일을 제안했어요. 작업자가 응답하면 알림이 와요.')).toBeVisible();
    await logout(page);
  });

  await test.step('시드작업자가 제안을 수락하고 내 지원에서 근무를 확인한다', async () => {
    await login(page, 'e2e-seed-flow-worker@example.com', SEED_PASSWORD);
    await page.goto('/my/offers');
    const row = page.getByRole('row').filter({ hasText: '다시 부르기 모집 공고' });
    await row.getByRole('button', { name: '수락' }).click();
    await page
      .getByRole('alertdialog', { name: '이 제안을 수락할까요?' })
      .getByRole('button', { name: '수락' })
      .click();
    await expect(toast(page, '제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
    await row.getByRole('link', { name: '내 지원에서 보기' }).click();
    const application = page.getByRole('row').filter({ hasText: '다시 부르기 모집 공고' });
    await expect(application.getByText('수락', { exact: true })).toBeVisible();
  });
});
