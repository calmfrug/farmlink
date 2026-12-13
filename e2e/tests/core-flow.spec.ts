import { expect, test, type Page } from '@playwright/test';
import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  isoDate,
  login,
  logout,
  SEED_PASSWORD,
  signup,
  uniqueSuffix,
} from './support';

async function pickDate(page: Page, date: string): Promise<void> {
  const button = page.getByRole('button', { name: date, exact: true });
  for (let month = 0; month < 3 && !(await button.isVisible()); month += 1) {
    await page.getByRole('button', { name: '다음 달' }).click();
  }
  await button.click();
}

test('[APP-02] 구인·구직 전체 흐름', async ({ page }) => {
  const suffix = uniqueSuffix();
  const posterEmail = `e2e-poster-${suffix}@example.com`;
  const workerEmail = `e2e-worker-${suffix}@example.com`;
  const title = `E2E 사과 수확 ${suffix}`;
  const workDate = isoDate(3 + (Date.now() % 20));

  await test.step('구인자가 가입하고 공고를 등록한다', async () => {
    await signup(page, posterEmail, '흐름구인자');
    await login(page, posterEmail, SEED_PASSWORD);
    await page.goto('/jobs/new');
    await page.getByLabel('제목').fill(title);
    await page.getByLabel('지역').selectOption({ label: '경북' });
    await page.getByLabel('작물').selectOption({ label: '사과' });
    await page.getByLabel('작업 종류').selectOption({ label: '수확' });
    await page.getByLabel('주소').fill('경북 영주시 테스트로 1');
    await pickDate(page, workDate);
    await page.getByLabel('시작 시간').fill('08:00');
    await page.getByLabel('종료 시간').fill('17:00');
    await page.getByLabel('모집 인원').fill('1');
    await page.getByLabel('일당').fill('100000');
    await page.getByRole('button', { name: '등록 요청' }).click();
    await expect(page.getByText('공고를 등록했습니다. 관리자 승인 후 검색에 보입니다.')).toBeVisible();
    await expect(page).toHaveURL(/\/my\/jobs/);
    await logout(page);
  });

  await test.step('관리자가 공고를 승인한다', async () => {
    await login(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await page.goto('/admin/jobs');
    await page.getByRole('link', { name: title }).click();
    await page.getByRole('button', { name: '승인', exact: true }).click();
    await page
      .getByRole('alertdialog', { name: '공고를 승인할까요?' })
      .getByRole('button', { name: '승인' })
      .click();
    await expect(page).toHaveURL(/\/admin\/jobs(\?|$)/);
    await logout(page);
  });

  await test.step('작업자가 가입하고 지원한다', async () => {
    await signup(page, workerEmail, '흐름작업자');
    await login(page, workerEmail, SEED_PASSWORD);
    await page.goto('/jobs');
    await page.getByRole('link', { name: title }).click();
    await page.getByRole('button', { name: '지원하기' }).click();
    await expect(page.getByText('지원했습니다.')).toBeVisible();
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
    await expect(page.getByText('수락했습니다.')).toBeVisible();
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
      .getByRole('button', { name: '확인' })
      .click();
    await expect(page.getByText('지급 완료로 표시했습니다.')).toBeVisible();
    await expect(row.getByRole('button', { name: '지급 완료' })).toHaveCount(0);
    await expect(row.getByText('지급 완료', { exact: true })).toBeVisible();
  });

  await test.step('시드 구인자가 평가를 저장한다', async () => {
    await page.goto('/my/jobs');
    await page.getByRole('row').filter({ hasText: '시드 완료 공고' }).getByRole('link', { name: '지원자 관리' }).click();
    await page.getByRole('link', { name: '평가' }).click();
    await page.getByRole('radio', { name: '5점' }).click();
    await page.getByRole('button', { name: '저장' }).click();
    await expect(page.getByText('평가를 저장했습니다.')).toBeVisible();
    await expect(page).toHaveURL(/\/my\/jobs\/\d+\/applicants/);
  });
});
