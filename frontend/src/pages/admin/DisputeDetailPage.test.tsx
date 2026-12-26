import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';

function schedule(overrides: Partial<components['schemas']['ScheduleItem']>) {
  return {
    id: 1,
    applicationId: 8,
    workDate: '2026-12-10',
    attendance: 'ATTENDED',
    checkedBy: null,
    checkedAt: null,
    checkinAt: null,
    checkinType: null,
    checkinCode: null,
    noShowFrom: '2026-12-10T10:00:00+09:00',
    checkinAvailable: false,
    codeInputAvailable: false,
    disputable: false,
    dispute: null,
    ...overrides,
  } satisfies components['schemas']['ScheduleItem'];
}

const DETAIL = {
  id: 12,
  scheduleId: 3,
  applicationId: 8,
  workDate: '2026-12-11',
  job: { id: 101, title: '사과 수확 일손 구합니다' },
  poster: { id: 5, name: '이영희' },
  worker: { id: 9, name: '최민수' },
  status: 'RECEIVED',
  createdAt: '2026-12-11T11:00:00+09:00',
  processedAt: null,
  reason: '8시 50분에 도착해 오후 5시까지 일했습니다.',
  startTime: '08:00:00',
  checkinAt: '2026-12-11T08:52:00+09:00',
  checkinType: 'SELF',
  noShowAt: '2026-12-11T10:15:00+09:00',
  admin: null,
  adminComment: null,
  schedules: [
    schedule({ id: 2, workDate: '2026-12-10', attendance: 'ATTENDED', checkedBy: 'SYSTEM' }),
    schedule({
      id: 3,
      workDate: '2026-12-11',
      attendance: 'DISPUTED',
      checkinAt: '2026-12-11T08:52:00+09:00',
      checkinType: 'SELF',
      checkedBy: 'POSTER',
      dispute: {
        id: 12,
        status: 'RECEIVED',
        reason: '8시 50분에 도착했습니다.',
        createdAt: '2026-12-11T11:00:00+09:00',
      },
    }),
  ],
} satisfies components['schemas']['AttendanceDisputeAdminDetail'];

const PROCESSED = {
  ...DETAIL,
  status: 'ACCEPTED',
  adminComment: '출근 기록이 확인되었습니다.',
  admin: { id: 1, name: '관리자' },
  processedAt: '2026-12-12T11:00:00+09:00',
} satisfies components['schemas']['AttendanceDisputeAdminDetail'];

type Sent = { method: string; url: string; body: unknown };
type Answer = () => Response;

function failure(status: number, code: ErrorCode): Answer {
  return () => json(status, { code, message: '', fieldErrors: [] });
}

function detailApi({
  detail = () => json(200, DETAIL),
  accept = () => json(200, PROCESSED),
  dismiss = () => json(200, { ...PROCESSED, status: 'DISMISSED' }),
  sent = [],
}: { detail?: Answer; accept?: Answer; dismiss?: Answer; sent?: Sent[] } = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/admin/attendance-disputes/12') {
      return Promise.resolve(detail());
    }
    if (method === 'POST' && url === '/api/admin/attendance-disputes/12/accept') {
      sent.push(request);
      return Promise.resolve(accept());
    }
    if (method === 'POST' && url === '/api/admin/attendance-disputes/12/dismiss') {
      sent.push(request);
      return Promise.resolve(dismiss());
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/attendance-disputes')) {
      return Promise.resolve(json(200, { content: [], totalElements: 0, totalPages: 0 }));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = detailApi(), path = '/admin/disputes/12') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function detailRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line === 'GET /api/admin/attendance-disputes/12');
}

const ACCEPT_NOTICE = '근무가 출근으로 바뀌고 구인자에게 감점이 하나 붙어요.';
const DISMISS_NOTICE = '노쇼가 확정되고 작업자에게 감점이 하나 더 붙어요.';
const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';

describe('관리자 출근 이의 상세 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given 두 줄로 쓴 이의 사유, When 렌더, Then 줄마다 나뉘어 보인다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, reason: '8시에 도착했습니다.\n5시까지 일했습니다.' }),
      }),
    );

    expect(await screen.findByText('8시에 도착했습니다.')).toBeVisible();
    expect(screen.getByText('5시까지 일했습니다.')).toBeVisible();
  });

  it('[APP-04] Given 상세, When 렌더, Then 이의 내용이 일어난 시각 순서로, 근무 행, 링크가 보인다', async () => {
    enter();

    const heading = await screen.findByRole('heading', { name: /출근 이의 #12/ });
    expect(heading).toBeVisible();
    expect(heading.nextElementSibling).toHaveTextContent('접수');
    const summary = within(screen.getByRole('region', { name: '이의 내용' }));
    const events = within(summary.getByRole('list', { name: '기록' })).getAllByRole('listitem');
    expect(events.map((event) => event.textContent)).toEqual([
      '2026-12-11 08:00근무 시작',
      '2026-12-11 08:52작업자 출근 신고코드 없음',
      '2026-12-11 10:15구인자 노쇼 처리',
      '2026-12-11 11:00작업자 이의 제기8시 50분에 도착해 오후 5시까지 일했습니다.',
    ]);
    expect(summary.getByText('8시 50분에 도착해 오후 5시까지 일했습니다.')).toBeVisible();
    expect(summary.getByRole('link', { name: '사과 수확 일손 구합니다' })).toHaveAttribute(
      'href',
      '/admin/jobs/101',
    );
    expect(summary.getByRole('link', { name: '최민수' })).toHaveAttribute(
      'href',
      '/admin/members/9',
    );
    expect(summary.getByRole('link', { name: '이영희' })).toHaveAttribute(
      'href',
      '/admin/members/5',
    );
    const days = within(screen.getByRole('region', { name: '이 지원의 근무' }));
    const first = within(days.getByRole('row', { name: /2026-12-10/ }));
    expect(first.getByText('출근')).toBeVisible();
    expect(first.getByText('자동 처리')).toBeVisible();
    const second = within(days.getByRole('row', { name: /2026-12-11/ }));
    expect(second.getByText('이의 제기')).toBeVisible();
    expect(second.getByText('출근 신고 08:52 (코드 없음)')).toBeVisible();
    expect(second.getByText('접수')).toBeVisible();
    expect(second.queryByText('관리자 판정')).toBeNull();
  });

  it('[APP-04] Given status RECEIVED, When 처리 사유를 비운 채 [인정], Then 요청하지 않고 입력란 아래 필수 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await screen.findByLabelText('처리 사유');

    await user.click(screen.getByRole('button', { name: '인정' }));

    expect(await screen.findByText(REQUIRED)).toBeVisible();
    expect(queryAnyDialog()).toBeNull();
    expect(sent).toHaveLength(0);
  });

  it('[APP-04] Given 처리 사유 입력, When [인정] 뒤 확인, Then 모달 문구와 POST accept 본문, 토스트, 무효화다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    let processed = false;
    const { client, fetchMock } = enter(
      detailApi({
        sent,
        detail: () => json(200, processed ? PROCESSED : DETAIL),
        accept: () => {
          processed = true;
          return json(200, PROCESSED);
        },
      }),
    );
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await user.type(await screen.findByLabelText('처리 사유'), '출근 기록이 확인되었습니다.');

    await user.click(screen.getByRole('button', { name: '인정' }));
    const modal = within(await screen.findByRole('alertdialog'));
    expect(modal.getByText(ACCEPT_NOTICE)).toBeVisible();
    expect(sent).toHaveLength(0);
    await user.click(modal.getByRole('button', { name: '인정' }));

    expect(await screen.findByText('처리했어요')).toBeVisible();
    expect(sent[0]).toMatchObject({
      url: '/api/admin/attendance-disputes/12/accept',
      body: { comment: '출근 기록이 확인되었습니다.' },
    });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'disputes'] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'dispute', 12] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'pendingCounts'] });
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    expect(await screen.findByRole('region', { name: '처리 결과' })).toBeVisible();
  });

  it('[APP-04] Given 처리 사유 입력, When [기각] 뒤 확인, Then 모달 문구와 POST dismiss다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await user.type(await screen.findByLabelText('처리 사유'), '근거가 부족합니다.');

    await user.click(screen.getByRole('button', { name: '기각' }));
    const modal = within(await screen.findByRole('alertdialog'));
    expect(modal.getByText(DISMISS_NOTICE)).toBeVisible();
    await user.click(modal.getByRole('button', { name: '기각' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]).toMatchObject({
      url: '/api/admin/attendance-disputes/12/dismiss',
      body: { comment: '근거가 부족합니다.' },
    });
  });

  it('[APP-04] Given 처리 사유 입력, When [인정]·[기각] 확인 모달, Then 확인 버튼은 danger이고 본문 [기각]은 secondary다', async () => {
    const user = userEvent.setup();
    enter();
    await user.type(await screen.findByLabelText('처리 사유'), '근거가 부족합니다.');
    expect(screen.getByRole('button', { name: '기각' })).toHaveAttribute(
      'data-variant',
      'secondary',
    );
    expect(screen.getByRole('button', { name: '인정' })).toHaveAttribute('data-variant', 'primary');

    await user.click(screen.getByRole('button', { name: '인정' }));
    const accept = within(await screen.findByRole('alertdialog')).getByRole('button', {
      name: '인정',
    });
    expect(accept).toHaveAttribute('data-variant', 'destructive');
    await user.keyboard('{Escape}');

    await user.click(screen.getByRole('button', { name: '기각' }));
    const dismiss = within(await screen.findByRole('alertdialog')).getByRole('button', {
      name: '기각',
    });
    expect(dismiss).toHaveAttribute('data-variant', 'destructive');
  });

  it('[APP-04] Given 안전 정수를 넘는 id, When 렌더, Then 요청하지 않고 404와 같은 빈 상태다', async () => {
    const { fetchMock } = enter(detailApi(), '/admin/disputes/9007199254740993');

    expect(
      await screen.findByRole('heading', { name: '요청한 내용을 찾을 수 없어요' }),
    ).toBeVisible();
    expect(requestsOf(fetchMock).filter((line) => line.includes('attendance-disputes/'))).toEqual(
      [],
    );
  });

  it('[APP-04] Given status ACCEPTED, When 렌더, Then 버튼과 입력란이 없고 adminComment, admin, processedAt이 보인다', async () => {
    enter(detailApi({ detail: () => json(200, PROCESSED) }));

    const result = within(await screen.findByRole('region', { name: '처리 결과' }));
    expect(result.getByText('출근 기록이 확인되었습니다.')).toBeVisible();
    expect(result.getByText('관리자')).toBeVisible();
    expect(result.getByText('2026-12-12')).toBeVisible();
    expect(screen.queryByLabelText('처리 사유')).toBeNull();
    expect(screen.queryByRole('button', { name: '인정' })).toBeNull();
    expect(screen.queryByRole('button', { name: '기각' })).toBeNull();
  });

  it('[APP-04] Given 처리 전 상세의 admin이 null, When 렌더, Then 깨지지 않고 처리 입력란이 보인다', async () => {
    enter();

    expect(await screen.findByLabelText('처리 사유')).toBeVisible();
    expect(screen.queryByRole('region', { name: '처리 결과' })).toBeNull();
  });

  it('[APP-04] Given 판정이 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 상세와 목록이 무효화된다', async () => {
    const user = userEvent.setup();
    const { client, fetchMock } = enter(detailApi({ accept: failure(409, 'INVALID_STATE') }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await user.type(await screen.findByLabelText('처리 사유'), '출근 기록이 확인되었습니다.');
    await user.click(screen.getByRole('button', { name: '인정' }));

    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '인정' }),
    );

    expect(
      await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'dispute', 12] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'disputes'] });
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
  });

  it('[APP-04] Given 상세 404, When 렌더, Then 빈 상태 안내와 /admin/disputes 링크다', async () => {
    enter(detailApi({ detail: failure(404, 'NOT_FOUND') }));

    expect(
      await screen.findByRole('heading', { name: '요청한 내용을 찾을 수 없어요' }),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute(
      'href',
      '/admin/disputes',
    );
  });
});

describe('관리자 출근 이의 상세 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given 받은 이의, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByRole('heading', { name: /출근 이의 #12/ });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByRole('heading', { name: /출근 이의 #12/ })).toBeVisible();
  });
});
