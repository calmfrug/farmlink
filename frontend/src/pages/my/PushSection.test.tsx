import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { cleanupPushFake, installPushFake } from '../../testing/pushFake';
import { json, renderAt, requestsOf, type ApiHandler, type Session } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';

const USER_ME = {
  id: 1,
  email: 'farmer@example.com',
  name: '김농부',
  phone: '010-1234-5678',
  regionCode: '46',
  regionName: '전남',
  memberType: 'USER',
  status: 'ACTIVE',
  gradeCode: 'GOOD',
  gradeName: '우수',
  gradeLockedUntil: null,
  createdAt: '2026-03-01T09:00:00+09:00',
  passwordChangeRequired: false,
  otpSetupRequired: false,
} satisfies components['schemas']['MemberMe'];

const ADMIN_ME = {
  id: 2,
  email: 'admin@example.com',
  name: '관리자',
  phone: null,
  regionCode: null,
  memberType: 'ADMIN',
  status: 'ACTIVE',
  gradeCode: null,
  gradeName: null,
  gradeLockedUntil: null,
  createdAt: '2026-03-01T09:00:00+09:00',
  passwordChangeRequired: false,
  otpSetupRequired: false,
} satisfies components['schemas']['MemberMe'];

const REGIONS = [
  { groupCode: 'REGION', code: '46', codeName: '전남', sortOrder: 1, useYn: 'Y' },
] satisfies components['schemas']['CodeItem'][];

const PROGRESS = {
  gradeCode: 'NORMAL',
  gradeName: '일반',
  gradeLockedUntil: null,
  completedCount: 0,
  avgRating: null,
  penalty: 0,
  current: {
    gradeCode: 'NORMAL',
    gradeName: '일반',
    minCompleted: 0,
    minRating: null,
    maxPenalty: null,
  },
  next: null,
  nextMet: null,
} satisfies components['schemas']['GradeProgress'];

const DESCRIPTION = '지원 결과와 날씨 경보 등을 휴대폰으로 알려요.';
const DENIED = '브라우저 설정에서 알림을 허용해 주세요.';
const NO_KEY = '푸시 알림을 지금은 쓸 수 없어요.';
const UNSUPPORTED = '홈 화면에 추가하면 푸시 알림을 받을 수 있어요.';
const IPHONE_HINT = 'iPhone은 공유 버튼에서 홈 화면에 추가를 누른 뒤 앱을 열어 주세요.';
const GENERIC_ERROR = '잠시 문제가 생겼어요. 다시 시도해 주세요.';

type Sent = { method: string; url: string; body: unknown };

type PushApiOptions = {
  me?: components['schemas']['MemberMe'];
  pushEnabled?: boolean;
  subscriptionCount?: number;
  publicKey?: string;
  settingFails?: number;
  publicKeyFails?: number;
  saveStatus?: number;
  unsubscribeStatus?: number;
  updateStatus?: number;
  sent?: Sent[];
};

function errorBody(code: ErrorCode) {
  return { code, message: '', fieldErrors: [] };
}

function pushApi({
  me = USER_ME,
  pushEnabled = false,
  subscriptionCount = 0,
  publicKey = 'test-public-key',
  settingFails = 0,
  publicKeyFails = 0,
  saveStatus = 200,
  unsubscribeStatus = 204,
  updateStatus = 200,
  sent = [],
}: PushApiOptions = {}): ApiHandler {
  const state = {
    pushEnabled,
    subscriptionCount,
  } satisfies components['schemas']['NotificationSetting'];
  let remainingSettingFails = settingFails;
  let remainingPublicKeyFails = publicKeyFails;
  const setting = () =>
    json(200, { pushEnabled: state.pushEnabled, subscriptionCount: state.subscriptionCount });
  return ({ method, url, body }) => {
    const pushRequest =
      url.startsWith('/api/push/') || url === '/api/members/me/notification-setting';
    if (pushRequest) {
      sent.push({ method, url, body });
    }
    if (method === 'GET' && url === '/api/members/me') {
      return Promise.resolve(json(200, me));
    }
    if (method === 'GET' && url === '/api/codes/REGION') {
      return Promise.resolve(json(200, REGIONS));
    }
    if (method === 'GET' && url.startsWith('/api/members/me/grade-history')) {
      return Promise.resolve(
        json(200, { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      );
    }
    if (method === 'GET' && url === '/api/members/me/grade-progress') {
      return Promise.resolve(json(200, PROGRESS));
    }
    if (method === 'GET' && url === '/api/members/me/notification-setting') {
      if (remainingSettingFails > 0) {
        remainingSettingFails -= 1;
        return Promise.resolve(json(404, errorBody('NOT_FOUND')));
      }
      return Promise.resolve(setting());
    }
    if (method === 'GET' && url === '/api/push/public-key') {
      if (remainingPublicKeyFails > 0) {
        remainingPublicKeyFails -= 1;
        return Promise.resolve(json(404, errorBody('NOT_FOUND')));
      }
      return Promise.resolve(json(200, { publicKey }));
    }
    if (method === 'POST' && url === '/api/push/subscriptions') {
      if (saveStatus !== 200) {
        return Promise.resolve(json(saveStatus, errorBody('INTERNAL_ERROR')));
      }
      state.subscriptionCount += 1;
      return Promise.resolve(setting());
    }
    if (method === 'POST' && url === '/api/push/subscriptions/unsubscribe') {
      if (unsubscribeStatus !== 204) {
        return Promise.resolve(json(unsubscribeStatus, errorBody('INTERNAL_ERROR')));
      }
      state.subscriptionCount = Math.max(0, state.subscriptionCount - 1);
      return Promise.resolve(new Response(null, { status: 204 }));
    }
    if (method === 'PATCH' && url === '/api/members/me/notification-setting') {
      if (updateStatus !== 200) {
        return Promise.resolve(json(updateStatus, errorBody('INTERNAL_ERROR')));
      }
      state.pushEnabled =
        typeof body === 'object' &&
        body !== null &&
        'pushEnabled' in body &&
        body.pushEnabled === true;
      return Promise.resolve(setting());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, session: Session = 'USER') {
  return renderAt({ path: '/my', session, routes: <AppRoutes />, handle });
}

function card() {
  return screen.findByRole('region', { name: '알림 설정' });
}

describe('마이페이지 알림 설정 카드', () => {
  afterEach(() => {
    cleanupPushFake();
  });

  it('[NOT-07] Given 푸시를 쓸 수 있는 환경과 pushEnabled true·구독 0대, When 마이페이지 렌더, Then 카드에 꺼진 스위치, 설명, "이 계정으로 켠 기기 0대"가 보인다', async () => {
    installPushFake();
    enter(pushApi({ pushEnabled: true, subscriptionCount: 0 }));

    const section = await card();

    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    expect(within(section).getByText(DESCRIPTION)).toBeVisible();
    expect(push).not.toBeChecked();
    expect(within(section).getByText('이 계정으로 켠 기기 0대')).toBeVisible();
  });

  it('[NOT-03] Given 권한이 허용되는 환경, When 스위치를 켬, Then 공개 키 조회 뒤 구독 저장과 설정 PATCH를 보내고 토스트가 보인다', async () => {
    const fake = installPushFake();
    const sent: Sent[] = [];
    enter(pushApi({ sent }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(sent.filter((request) => request.method === 'GET')).toHaveLength(2));

    await user.click(push);

    expect(await screen.findByText('푸시 알림을 켰어요')).toBeVisible();
    const subscription = sent.find(
      (request) => request.method === 'POST' && request.url === '/api/push/subscriptions',
    );
    expect(subscription?.body).toEqual({
      endpoint: fake.endpoint,
      p256dh: fake.keys.p256dh,
      auth: fake.keys.auth,
    });
    const patch = sent.find(
      (request) =>
        request.method === 'PATCH' && request.url === '/api/members/me/notification-setting',
    );
    expect(patch?.body).toEqual({ pushEnabled: true });
    expect(fake.subscription).not.toBeNull();
    const requests = sent.map((request) => `${request.method} ${request.url}`);
    expect(requests.indexOf('GET /api/push/public-key')).toBeLessThan(
      requests.indexOf('POST /api/push/subscriptions'),
    );
    expect(requests.indexOf('POST /api/push/subscriptions')).toBeLessThan(
      requests.indexOf('PATCH /api/members/me/notification-setting'),
    );
    expect(localStorage.getItem('push.memberId')).toBe('1');
  });

  it('[NOT-03] Given 사용자가 권한 요청을 거부, When 스위치를 켬, Then 구독·설정 요청 없이 스위치는 꺼진 채이고 거부 안내가 보인다', async () => {
    const fake = installPushFake({ permissionAnswer: 'denied' });
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: false, subscriptionCount: 0 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(sent).toHaveLength(2));

    await user.click(push);

    expect(await within(section).findByText(DENIED)).toBeVisible();
    expect(within(section).getByRole('switch', { name: '푸시 알림' })).not.toBeChecked();
    expect(sent.some((request) => request.method === 'POST' || request.method === 'PATCH')).toBe(
      false,
    );
    expect(fake.calls.subscribe).toBe(0);
    expect(screen.queryByText('푸시 알림을 켰어요')).not.toBeInTheDocument();
  });

  it('[NOT-07] Given 권한이 이미 denied, When 렌더, Then 스위치가 비활성이고 같은 안내가 보인다', async () => {
    const fake = installPushFake({ permission: 'denied' });
    enter(pushApi());

    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });

    expect(push).toHaveAttribute('aria-disabled', 'true');
    expect(within(section).getByText(DENIED)).toBeVisible();
    expect(fake.calls.requestPermission).toBe(0);
  });

  it('[NOT-07] Given PushManager가 없는 환경, When 렌더, Then 스위치가 없고 설치 안내 두 문구가 보이며 서버를 조회하지 않는다', async () => {
    installPushFake({ pushManager: false });
    const sent: Sent[] = [];
    enter(pushApi({ sent }));

    const section = await card();

    expect(within(section).queryByRole('switch', { name: '푸시 알림' })).not.toBeInTheDocument();
    expect(within(section).getByText(UNSUPPORTED)).toBeVisible();
    expect(within(section).getByText(IPHONE_HINT)).toBeVisible();
    expect(sent).toEqual([]);
  });

  it('[NOT-07] Given 공개 키가 빈 문자열, When 렌더, Then 스위치가 비활성이고 사용할 수 없다는 안내가 보인다', async () => {
    installPushFake();
    enter(pushApi({ publicKey: '' }));

    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });

    expect(push).toHaveAttribute('aria-disabled', 'true');
    expect(within(section).getByText(NO_KEY)).toBeVisible();
  });

  it('[NOT-07] Given 권한이 denied이고 공개 키도 빈 문자열, When 렌더, Then 빈 공개 키 안내만 보인다', async () => {
    installPushFake({ permission: 'denied' });
    enter(pushApi({ publicKey: '' }));

    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });

    expect(push).toHaveAttribute('aria-disabled', 'true');
    expect(within(section).getByText(NO_KEY)).toBeVisible();
    expect(within(section).queryByText(DENIED)).not.toBeInTheDocument();
  });

  it('[NOT-03] Given 기기 2대가 켜진 계정, When 스위치를 끔, Then PATCH 없이 이 기기만 해지하고 토스트가 보이며 다른 기기는 켜진 채다', async () => {
    const fake = installPushFake({ subscribed: true });
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: true, subscriptionCount: 2 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(push).toBeChecked());
    expect(within(section).getByText('스위치를 끄면 이 기기에서만 꺼져요.')).toBeVisible();

    await user.click(push);

    expect(await screen.findByText('이 기기의 푸시 알림을 껐어요')).toBeVisible();
    expect(sent.filter((request) => request.method === 'PATCH')).toEqual([]);
    const unsubscribe = sent.find(
      (request) =>
        request.method === 'POST' && request.url === '/api/push/subscriptions/unsubscribe',
    );
    expect(unsubscribe?.body).toEqual({ endpoint: fake.endpoint });
    expect(fake.subscription).toBeNull();
    expect(fake.calls.unsubscribe).toBe(1);
    expect(localStorage.getItem('push.memberId')).toBeNull();
    await waitFor(() => expect(push).not.toBeChecked());
    expect(await within(section).findByText('이 계정으로 켠 기기 1대')).toBeVisible();
    expect(within(section).getByRole('button', { name: '모든 기기에서 끄기' })).toBeVisible();
  });

  it('[NOT-03] Given 기기 2대가 켜진 계정, When [모든 기기에서 끄기], Then PATCH false만 보내고 구독은 남으며 다시 켜는 방법이 보인다', async () => {
    const fake = installPushFake({ subscribed: true });
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: true, subscriptionCount: 2 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(push).toBeChecked());

    await user.click(within(section).getByRole('button', { name: '모든 기기에서 끄기' }));

    expect(await screen.findByText('모든 기기의 푸시 알림을 껐어요')).toBeVisible();
    expect(
      sent
        .filter((request) => request.method !== 'GET')
        .map(({ method, url, body }) => [method, url, body]),
    ).toEqual([['PATCH', '/api/members/me/notification-setting', { pushEnabled: false }]]);
    expect(fake.subscription).not.toBeNull();
    await waitFor(() => expect(push).not.toBeChecked());
    expect(
      within(section).getByText(
        '모든 기기에서 꺼져 있어요. 스위치를 켜면 전에 켠 기기에도 다시 보내요.',
      ),
    ).toBeVisible();
    expect(
      within(section).queryByRole('button', { name: '모든 기기에서 끄기' }),
    ).not.toBeInTheDocument();
  });

  it('[NOT-03] Given 다른 기기만 켜진 계정, When 렌더, Then 스위치는 꺼짐이고 [모든 기기에서 끄기]를 쓸 수 있다', async () => {
    installPushFake();
    enter(pushApi({ pushEnabled: true, subscriptionCount: 1 }));
    const section = await card();

    expect(await within(section).findByRole('switch', { name: '푸시 알림' })).not.toBeChecked();
    expect(within(section).getByRole('button', { name: '모든 기기에서 끄기' })).toBeEnabled();
    expect(within(section).queryByText('스위치를 끄면 이 기기에서만 꺼져요.')).toBeNull();
  });

  it('[NOT-03] Given 구독 저장이 500, When 켬, Then 오류 토스트가 보이고 브라우저 구독을 해지하며 스위치는 서버 값으로 돌아간다', async () => {
    const fake = installPushFake();
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: true, subscriptionCount: 0, saveStatus: 500 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(push).not.toBeChecked());

    await user.click(push);

    expect(await screen.findByText(GENERIC_ERROR)).toBeVisible();
    await waitFor(async () =>
      expect(within(await card()).getByRole('switch', { name: '푸시 알림' })).not.toBeChecked(),
    );
    expect(fake.calls.subscribe).toBe(1);
    expect(fake.calls.unsubscribe).toBe(1);
    expect(fake.subscription).toBeNull();
    expect(
      sent.some(
        (request) =>
          request.method === 'PATCH' && request.url === '/api/members/me/notification-setting',
      ),
    ).toBe(false);
  });

  it('[NOT-03] Given 해지 요청이 500, When 끔, Then 오류 토스트가 보이고 브라우저 구독은 남으며 스위치는 켜진 채다', async () => {
    const fake = installPushFake({ subscribed: true });
    enter(pushApi({ pushEnabled: true, subscriptionCount: 1, unsubscribeStatus: 500 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    expect(push).toBeChecked();

    await user.click(push);

    expect(await screen.findByText(GENERIC_ERROR)).toBeVisible();
    await waitFor(() => expect(push).not.toHaveAttribute('aria-disabled', 'true'));
    expect(push).toBeChecked();
    expect(fake.calls.unsubscribe).toBe(0);
    expect(fake.subscription).not.toBeNull();
    expect(screen.queryByText('이 기기의 푸시 알림을 껐어요')).not.toBeInTheDocument();
  });

  it('[NOT-03] Given 구독 저장은 성공하고 설정 변경이 500, When 켬, Then 오류 토스트가 보이고 구독은 남으며 스위치는 서버 값(꺼짐)이다', async () => {
    const fake = installPushFake();
    enter(pushApi({ pushEnabled: false, updateStatus: 500 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });

    await user.click(push);

    expect(await screen.findByText(GENERIC_ERROR)).toBeVisible();
    expect(await within(section).findByText('이 계정으로 켠 기기 1대')).toBeVisible();
    expect(push).not.toBeChecked();
    expect(fake.calls.unsubscribe).toBe(0);
    expect(fake.subscription).not.toBeNull();
  });

  it('[NOT-07] Given 이 기기에 브라우저 구독이 남았지만 구독 수가 0, When 렌더, Then 스위치는 꺼짐이다', async () => {
    installPushFake({ subscribed: true });
    enter(pushApi({ pushEnabled: true, subscriptionCount: 0 }));

    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });

    expect(push).not.toBeChecked();
  });

  it('[NOT-03] Given 권한 창을 고르지 않고 닫힘, When 스위치를 켬, Then 요청과 안내 없이 꺼진 채 활성 상태다', async () => {
    const fake = installPushFake({ permissionAnswer: 'default' });
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: true, subscriptionCount: 1 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(push).not.toBeChecked());

    await user.click(push);

    await waitFor(() => expect(fake.calls.requestPermission).toBe(1));
    await waitFor(() =>
      expect(within(section).getByRole('switch', { name: '푸시 알림' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    const current = within(section).getByRole('switch', { name: '푸시 알림' });
    expect(current).not.toBeChecked();
    expect(sent.some((request) => request.method === 'POST' || request.method === 'PATCH')).toBe(
      false,
    );
    expect(within(section).queryByText(DENIED)).not.toBeInTheDocument();
    expect(within(section).queryByText(NO_KEY)).not.toBeInTheDocument();

    await user.click(current);
    await waitFor(() => expect(fake.calls.requestPermission).toBe(2));
  });

  it('[NOT-07] Given 수신 설정 조회가 실패, When 렌더, Then 카드 안에만 AreaError와 [다시 시도]가 보이고 다시 시도하면 그린다', async () => {
    installPushFake();
    enter(pushApi({ settingFails: 1 }));
    const user = userEvent.setup();

    const section = await card();
    const retry = await within(section).findByRole('button', { name: '다시 시도' });
    expect(within(section).queryByRole('switch', { name: '푸시 알림' })).not.toBeInTheDocument();

    await user.click(retry);

    expect(await within(section).findByRole('switch', { name: '푸시 알림' })).toBeVisible();
  });

  it('[NOT-03] Given 권한 요청이 진행 중, When 스위치를 누름, Then 즉시 권한을 묻고 공개 키를 다시 조회하지 않으며 다시 누를 수 없다', async () => {
    const fake = installPushFake();
    let answerPermission: (value: NotificationPermission) => void = () => undefined;
    fake.setRequestPermission(
      () =>
        new Promise<NotificationPermission>((resolve) => {
          answerPermission = resolve;
        }),
    );
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: true, subscriptionCount: 1 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(push).not.toBeChecked());
    await waitFor(() => expect(sent.filter((request) => request.method === 'GET')).toHaveLength(2));

    await user.click(push);

    expect(fake.calls.requestPermission).toBe(1);
    const publicKeyRequests = () =>
      sent.filter((request) => request.method === 'GET' && request.url === '/api/push/public-key');
    expect(publicKeyRequests()).toHaveLength(1);
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
    const busy = within(section).getByRole('switch', { name: '푸시 알림' });
    expect(busy).toHaveAttribute('aria-disabled', 'true');
    await user.click(busy);
    expect(fake.calls.requestPermission).toBe(1);

    fake.permission = 'granted';
    answerPermission('granted');

    expect(await screen.findByText('푸시 알림을 켰어요')).toBeVisible();
    expect(publicKeyRequests()).toHaveLength(1);
    expect(sent.filter((request) => request.method === 'POST')).toHaveLength(1);
  });

  it('[NOT-07] Given 관리자 계정, When 마이페이지 렌더, Then 알림 설정 카드가 없고 푸시 API를 부르지 않는다', async () => {
    installPushFake();
    const sent: Sent[] = [];
    enter(pushApi({ me: ADMIN_ME, sent }), 'ADMIN');

    await screen.findByRole('region', { name: '내 정보' });
    expect(screen.queryByRole('region', { name: '알림 설정' })).not.toBeInTheDocument();
    expect(sent).toEqual([]);
  });

  it('[NOT-07] Given USER, When 마이페이지 렌더, Then 카드는 등급과 탈퇴 사이에 있다', async () => {
    installPushFake();
    enter(pushApi());

    await card();
    const names = screen
      .getAllByRole('region')
      .map((element) => element.getAttribute('aria-label'));
    expect(names).toEqual(['내 정보', '비밀번호 변경', '등급', '알림 설정', '탈퇴']);
  });
});

describe('마이페이지 알림 설정 서버 요청 기록', () => {
  afterEach(() => {
    cleanupPushFake();
  });

  it('[NOT-03] Given 수신 설정 조회, When 렌더, Then 수신 설정과 공개 키를 조회한다', async () => {
    installPushFake();
    const { fetchMock } = renderAt({
      path: '/my',
      session: 'USER',
      routes: <AppRoutes />,
      handle: pushApi(),
    });

    await card();
    await waitFor(() => {
      const requests = requestsOf(fetchMock);
      expect(requests).toContain('GET /api/members/me/notification-setting');
      expect(requests).toContain('GET /api/push/public-key');
    });
  });
});

describe('다른 회원의 푸시 구독 정리', () => {
  afterEach(() => {
    cleanupPushFake();
  });

  it('[NOT-03] Given 다른 회원이 만든 브라우저 구독과 pushEnabled true·구독 1대, When 렌더, Then 스위치는 꺼져 있고 브라우저 구독을 해지한다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 2 });
    enter(pushApi({ pushEnabled: true, subscriptionCount: 1 }));

    const section = await card();
    await waitFor(() => expect(fake.calls.unsubscribe).toBe(1));

    expect(await within(section).findByRole('switch', { name: '푸시 알림' })).not.toBeChecked();
    expect(fake.subscription).toBeNull();
    expect(localStorage.getItem('push.memberId')).toBeNull();
  });

  it('[NOT-03] Given 다른 회원의 구독 해지가 실패, When 렌더, Then 화면에 오류 없이 스위치는 꺼져 있다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 2 });
    fake.unsubscribeFails = true;
    enter(pushApi({ pushEnabled: true, subscriptionCount: 1 }));

    const section = await card();
    await waitFor(() => expect(fake.calls.unsubscribe).toBe(1));

    expect(await within(section).findByRole('switch', { name: '푸시 알림' })).not.toBeChecked();
    expect(screen.queryByText(GENERIC_ERROR)).not.toBeInTheDocument();
  });

  it('[NOT-03] Given 같은 회원이 남긴 구독, When 렌더, Then 해지하지 않고 스위치는 켜져 있다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 1 });
    enter(pushApi({ pushEnabled: true, subscriptionCount: 1 }));

    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(push).toBeChecked());

    expect(fake.calls.unsubscribe).toBe(0);
    expect(fake.subscription).not.toBeNull();
    expect(localStorage.getItem('push.memberId')).toBe('1');
  });

  it('[NOT-03] Given 적힌 회원 id가 없는 구독, When 렌더, Then 브라우저 구독을 해지하고 스위치는 꺼져 있다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: null });
    enter(pushApi({ pushEnabled: true, subscriptionCount: 1 }));

    const section = await card();
    await waitFor(() => expect(fake.calls.unsubscribe).toBe(1));

    expect(await within(section).findByRole('switch', { name: '푸시 알림' })).not.toBeChecked();
    expect(fake.subscription).toBeNull();
  });

  it('[NOT-03] Given ADMIN으로 로그인했고 이전 회원의 구독이 있으면, When 렌더, Then 서버 해지 요청 없이 브라우저 구독을 해지한다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 9 });
    const sent: Sent[] = [];
    enter(pushApi({ me: ADMIN_ME, sent }), 'ADMIN');

    await screen.findByRole('region', { name: '내 정보' });
    await waitFor(() => expect(fake.calls.unsubscribe).toBe(1));

    expect(fake.subscription).toBeNull();
    expect(sent).toEqual([]);
  });

  it('[NOT-03] Given 다른 회원의 구독 해지가 끝나지 않음, When 스위치를 켜면, Then 해지가 끝날 때까지 subscribe를 부르지 않고 끝난 뒤 새 구독과 새 회원 id를 남긴다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 2 });
    let finishUnsubscribe: () => void = () => undefined;
    fake.unsubscribeGate = new Promise<void>((resolve) => {
      finishUnsubscribe = resolve;
    });
    const sent: Sent[] = [];
    enter(pushApi({ sent, pushEnabled: true, subscriptionCount: 1 }));
    const user = userEvent.setup();
    const section = await card();
    const push = await within(section).findByRole('switch', { name: '푸시 알림' });
    await waitFor(() => expect(fake.calls.unsubscribe).toBe(1));
    const registersBefore = fake.calls.register;

    await user.click(push);
    await waitFor(() => expect(fake.calls.register).toBe(registersBefore + 1));
    for (let index = 0; index < 5; index++) {
      await Promise.resolve();
    }
    try {
      expect(fake.calls.subscribe).toBe(0);
    } finally {
      finishUnsubscribe();
    }

    expect(await screen.findByText('푸시 알림을 켰어요')).toBeVisible();
    await waitFor(() => expect(fake.calls.subscribe).toBe(1));
    expect(fake.subscription).not.toBeNull();
    expect(localStorage.getItem('push.memberId')).toBe('1');
  });

  it('[NOT-03] Given 비로그인 상태이고 이전 회원의 구독이 있으면, When 렌더, Then 구독을 그대로 둔다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 2 });
    renderAt({ path: '/', session: 'guest', routes: <AppRoutes /> });

    await screen.findByRole('link', { name: '로그인' });
    await Promise.resolve();

    expect(fake.calls.unsubscribe).toBe(0);
    expect(fake.subscription).not.toBeNull();
    expect(localStorage.getItem('push.memberId')).toBe('2');
  });
});

describe('마이페이지 알림 설정 다시 받기 실패', () => {
  afterEach(() => {
    cleanupPushFake();
  });

  it('[NOT-07] Given 받은 알림 설정, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    installPushFake();
    const rendered = enter(pushApi());
    await within(await card()).findByRole('switch', { name: '푸시 알림' });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(3));
    expect(within(await card()).getByRole('switch', { name: '푸시 알림' })).toBeVisible();
  });
});
