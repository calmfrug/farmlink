import { expect, test, type Locator, type Page } from '@playwright/test';
import { isoDate, login, pickDate, pickOption, SEED_PASSWORD, stubKakao, toast } from './support';

const WRITER = 'e2e-seed-session-writer@example.com';
const OTHER = 'e2e-seed-session-other@example.com';
const TITLE = '세션 만료 공고';
const OFFLINE = '인터넷 연결이 끊겼어요. 다시 연결되면 이어서 불러와요.';

function restored(page: Page): Locator {
  return page.getByRole('main').getByText('로그아웃되기 전에 쓰던 내용을 불러왔어요.');
}

async function submitAfterSessionEnds(page: Page): Promise<void> {
  await stubKakao(page);
  await login(page, WRITER, SEED_PASSWORD);
  await page.goto('/jobs/new');
  await page.getByLabel('제목').fill(TITLE);
  await pickOption(page, '지역', '경북');
  await pickOption(page, '품목', '과수');
  await pickOption(page, '작업 종류', '수확');
  await page.getByLabel('세부 작업').fill('사과 수확');
  await page.getByLabel('주소', { exact: true }).fill('경북 영주시 테스트로 1');
  await page.getByLabel('주소 검색').fill('영주 테스트로');
  await page.getByRole('button', { name: '검색', exact: true }).click();
  await page.getByRole('list', { name: '검색 결과' }).getByRole('button').first().click();
  await pickDate(page, isoDate(3));
  await page.getByLabel('시작 시간').pressSequentially('08:00');
  await page.getByLabel('끝나는 시간').pressSequentially('17:00');
  await page.getByLabel('날짜별 모집 인원(명)').fill('1');
  await page.getByLabel('일당(원)').fill('100000');
  await page.context().clearCookies({ name: 'JSESSIONID' });
  await page.getByRole('button', { name: '등록', exact: true }).click();
  await expect(page).toHaveURL(/\/login\?next=.*expired=1/);
}

async function loginFromHere(page: Page, email: string): Promise<void> {
  await page.getByLabel('이메일').fill(email);
  await page.getByLabel('비밀번호').fill(SEED_PASSWORD);
  await page.getByRole('button', { name: '로그인' }).click();
  await expect(page).toHaveURL(/\/jobs\/new$/);
  await expect(page.getByRole('heading', { level: 1, name: '공고 등록' })).toBeVisible();
}

test('[JOB-01] 공고를 쓰다 세션이 끝나면 다시 로그인해 이어서 등록한다', async ({ page }) => {
  await submitAfterSessionEnds(page);
  await loginFromHere(page, WRITER);
  await expect(restored(page)).toBeVisible();
  await expect(page.getByLabel('제목')).toHaveValue(TITLE);
  await page.getByRole('button', { name: '등록', exact: true }).click();
  await expect(toast(page, '공고를 올렸어요')).toBeVisible();
  await expect(page.getByRole('listitem').filter({ hasText: TITLE })).toHaveCount(1);
});

test('[JOB-01] 세션이 끝난 뒤 다른 회원이 로그인하면 앞 사람의 입력이 보이지 않고 지워진다', async ({
  page,
}) => {
  await submitAfterSessionEnds(page);
  const kept = () => page.evaluate(() => JSON.stringify({ ...sessionStorage }));
  expect(await kept()).toContain(TITLE);
  await loginFromHere(page, OTHER);
  await expect(page.getByLabel('제목')).toHaveValue('');
  await expect(restored(page)).toHaveCount(0);
  expect(await kept()).not.toContain(TITLE);
});

test('[APP-02] 연결이 끊긴 동안 누른 수락은 바로 실패하고 다시 연결돼도 실행되지 않는다', async ({
  page,
}) => {
  await login(page, WRITER, SEED_PASSWORD);
  await page.goto('/my/jobs');
  await page
    .getByRole('listitem')
    .filter({ hasText: '오프라인 수락 공고' })
    .getByRole('link', { name: '지원자 관리' })
    .click();
  const accept = page.getByRole('button', { name: '수락', exact: true });
  await expect(accept).toBeVisible();

  await page.context().setOffline(true);
  await expect(page.getByText(OFFLINE).first()).toBeVisible();
  await accept.click();
  const dialog = page.getByRole('alertdialog', { name: '지원을 수락할까요?' });
  await dialog.getByRole('button', { name: '수락' }).click();
  await expect(toast(page, '잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();

  const sent: string[] = [];
  page.on('request', (request) => {
    if (request.method() !== 'GET') {
      sent.push(request.url());
    }
  });
  const refetched = page.waitForResponse((response) => /\/api\/jobs\/\d+\/applications/.test(response.url()));
  await page.context().setOffline(false);
  await refetched;
  await expect(page.getByText(OFFLINE)).toHaveCount(0);
  await expect(accept).toBeVisible();
  expect(sent).toEqual([]);
});

test('(ID 없음) 화면을 옮기면 맨 위에서 시작하고 제목에 포커스가 간다', async ({ page }) => {
  const main = page.getByRole('main');
  const jobsTitle = /^\d+월 \d+일 .요일$/;
  const heading = (name: string | RegExp) => page.getByRole('heading', { level: 1, name });
  const nav = page.getByRole('navigation', { name: '주 메뉴' });
  const tabs = page.getByRole('navigation', { name: '하위 메뉴' });
  const scrollTop = () => main.evaluate((element) => element.scrollTop);
  await stubKakao(page);
  await login(page, WRITER, SEED_PASSWORD);

  for (const visit of ['처음 받는 화면', '이미 받은 화면']) {
    await test.step(visit, async () => {
      await nav.getByRole('link', { name: '일자리' }).click();
      await expect(heading(jobsTitle)).toBeFocused();
      await expect(page.getByRole('list', { name: jobsTitle })).toBeVisible();
      await main.evaluate((element) => {
        element.scrollTop = element.scrollHeight;
      });
      expect(await scrollTop()).toBeGreaterThan(0);
      await nav.getByRole('link', { name: '공고 관리' }).click();
      await expect(heading('내 공고')).toBeFocused();
      expect(await scrollTop()).toBe(0);
      await tabs.getByRole('link', { name: '공고 등록' }).click();
      await expect(heading('공고 등록')).toBeFocused();
      expect(await scrollTop()).toBe(0);
      expect(
        await main.evaluate((element) => element.scrollHeight - element.clientHeight),
      ).toBeGreaterThan(0);
    });
  }

  await test.step('나가기 확인을 거쳐도 새 제목으로 간다', async () => {
    await page.getByLabel('제목').fill('쓰다 만 공고');
    await nav.getByRole('link', { name: '일자리' }).click();
    await page.getByRole('button', { name: '나가기' }).click();
    await expect(heading(jobsTitle)).toBeFocused();
  });

  await test.step('이름 메뉴로 옮겨도 메뉴 버튼이 아니라 제목으로 간다', async () => {
    for (let visit = 0; visit < 2; visit += 1) {
      await nav.locator('button[aria-haspopup="menu"]').click();
      await page.getByRole('menuitem', { name: '내 신고' }).click();
      await expect(heading('내 신고')).toBeFocused();
      await nav.getByRole('link', { name: '일자리' }).click();
      await expect(heading(jobsTitle)).toBeFocused();
    }
  });
});
