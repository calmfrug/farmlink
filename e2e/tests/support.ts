import {
  expect,
  test as base,
  type Browser,
  type BrowserContext,
  type Locator,
  type Page,
} from '@playwright/test';

export { expect };

export const SEED_PASSWORD = 'E2eSeedPass1234';
export const ADMIN_EMAIL = process.env.ADMIN_EMAIL ?? 'admin@example.com';
export const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD ?? 'FakeAdmin1234!';

export function uniqueSuffix(): string {
  return `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
}

export function dayName(offset: number): RegExp {
  const [, month, day] = isoDate(offset).split('-').map(Number);
  return new RegExp(`^${month}월 ${day}일 .요일`);
}

export function isoDate(daysFromToday: number): string {
  const date = new Date();
  date.setDate(date.getDate() + daysFromToday);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export async function signup(
  page: Page,
  email: string,
  name: string,
  phone = '010-5555-0000',
): Promise<void> {
  await page.goto('/signup');
  await page.getByLabel('이메일').fill(email);
  await page.getByLabel('비밀번호', { exact: true }).fill(SEED_PASSWORD);
  await page.getByLabel('비밀번호 확인').fill(SEED_PASSWORD);
  await page.getByLabel('이름').fill(name);
  await page.getByLabel('연락처').fill(phone);
  await page.getByLabel('이용약관에 동의합니다').check();
  await page.getByLabel('개인정보 수집·이용에 동의합니다').check();
  await page.getByRole('button', { name: '가입하기' }).click();
  await expect(page).toHaveURL(/\/login\?signup=1/);
}

export async function login(page: Page, email: string, password: string): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('이메일').fill(email);
  await page.getByLabel('비밀번호').fill(password);
  await page.getByRole('button', { name: '로그인' }).click();
  await expect(page).not.toHaveURL(/\/login/);
}

type StorageState = Awaited<ReturnType<BrowserContext['storageState']>>;

const signedIn = new Map<string, StorageState>();

async function sessionOf(browser: Browser, email: string, password: string): Promise<StorageState> {
  const saved = signedIn.get(email);
  if (saved !== undefined) {
    return saved;
  }
  const context = await browser.newContext();
  await login(await context.newPage(), email, password);
  const state = await context.storageState();
  await context.close();
  signedIn.set(email, state);
  return state;
}

type OpenAs = (email: string, password?: string) => Promise<Page>;

export const test = base.extend<{ openAs: OpenAs }>({
  openAs: async ({ browser }, use) => {
    const contexts: BrowserContext[] = [];
    await use(async (email, password = SEED_PASSWORD) => {
      const context = await browser.newContext({
        storageState: await sessionOf(browser, email, password),
      });
      contexts.push(context);
      return context.newPage();
    });
    await Promise.all(contexts.map((context) => context.close()));
  },
});

export async function logout(page: Page): Promise<void> {
  await page
    .getByRole('navigation', { name: '주 메뉴' })
    .locator('button[aria-haspopup="menu"]')
    .click();
  await page.getByRole('menuitem', { name: '로그아웃' }).click();
  await expect(page.getByRole('link', { name: '로그인' }).first()).toBeVisible();
}

export const STUB_LATITUDE = 36.567891;
export const STUB_LONGITUDE = 128.725678;

const KAKAO_STUB = `
(() => {
  class LatLng {
    constructor(lat, lng) { this.lat = lat; this.lng = lng; }
    getLat() { return this.lat; }
    getLng() { return this.lng; }
  }
  class Map {
    constructor(container, options) {
      this.element = document.createElement('div');
      this.element.dataset.testid = 'kakao-map-stub';
      container.append(this.element);
      this.setCenter(options.center);
    }
    setCenter(center) {
      this.element.dataset.lat = String(center.getLat());
      this.element.dataset.lng = String(center.getLng());
    }
    setLevel() {}
  }
  class Marker {
    constructor(options) {
      this.map = options.map;
      this.position = options.position;
      this.setPosition(options.position);
    }
    setPosition(position) {
      this.position = position;
      this.map.element.dataset.lat = String(position.getLat());
      this.map.element.dataset.lng = String(position.getLng());
    }
    getPosition() { return this.position; }
    setMap() {}
    setDraggable() {}
  }
  class Geocoder {
    addressSearch(query, callback) {
      callback(
        [{
          address_name: query,
          x: '${STUB_LONGITUDE}',
          y: '${STUB_LATITUDE}',
          road_address: { address_name: '경북 영주시 테스트로 1' },
          address: null,
        }],
        'OK',
      );
    }
  }
  class Places {
    keywordSearch(query, callback) { callback([], 'ZERO_RESULT'); }
  }
  window.kakao = {
    maps: {
      load: (callback) => callback(),
      LatLng,
      Map,
      Marker,
      event: { addListener: () => {} },
      services: { Geocoder, Places, Status: { OK: 'OK', ZERO_RESULT: 'ZERO_RESULT', ERROR: 'ERROR' } },
    },
  };
})();
`;

export async function stubKakao(page: Page): Promise<void> {
  await page.route('https://dapi.kakao.com/v2/maps/sdk.js*', (route) =>
    route.fulfill({ status: 200, contentType: 'text/javascript', body: KAKAO_STUB }),
  );
}

export function toast(page: Page, text: string): Locator {
  return page.getByRole('region', { name: '알림' }).getByText(text);
}

export async function pickDate(page: Page, date: string): Promise<void> {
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

export async function pickOption(page: Page, label: string, option: string): Promise<void> {
  await page.getByRole('combobox', { name: label }).click();
  await page.getByRole('option', { name: option, exact: true }).click();
}
