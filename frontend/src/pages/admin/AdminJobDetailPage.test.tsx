import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { addDays, todayKst } from '../../lib/date';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';

const FIRST_WORK_DATE = addDays(todayKst(), 5);

const DETAIL = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'PENDING',
  regionName: '경북',
  cropName: '사과',
  workTypeName: '수확',
  address: '경북 안동시 길안면 1',
  description: '사과 따기',
  headcount: 5,
  remainingHeadcount: 5,
  dailyWage: 120000,
  startTime: '08:00',
  endTime: '17:00',
  firstWorkDate: FIRST_WORK_DATE,
  lastWorkDate: FIRST_WORK_DATE,
  workDates: [FIRST_WORK_DATE],
  files: [],
  poster: { id: 12, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  rejectReason: null,
  cancelReason: null,
  myApplication: null,
};

const QUESTION = {
  id: 7,
  jobPostId: 101,
  asker: { id: 2, name: '이일꾼' },
  content: '주차할 곳이 있나요?',
  createdAt: '2026-12-02T10:30:00+09:00',
  deletable: false,
};

const ANSWERED = {
  ...QUESTION,
  id: 8,
  content: '점심은 주시나요?',
  answer: '도시락을 드립니다.',
  answeredAt: '2026-12-03T08:15:00+09:00',
};

const MESSAGES = {
  INVALID_STATE: '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.',
  NOT_FOUND: '요청하신 내용을 찾을 수 없습니다.',
} as const;

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const REASON_MESSAGE = '사유는 2~500자로 입력하세요.';

type Answer = () => Response;
type Sent = { method: string; url: string; body: unknown };

function failure(status: number, code: string): Answer {
  return () => json(status, { code, message: '', fieldErrors: [] });
}

function questionPage(content: readonly unknown[]) {
  return { content, page: 0, size: 10, totalElements: content.length, totalPages: 1 };
}

function detailApi({
  detail = () => json(200, DETAIL),
  approve = () => json(200, { ...DETAIL, status: 'OPEN' }),
  reject = () => json(200, { ...DETAIL, status: 'REJECTED' }),
  questions = [QUESTION, ANSWERED],
  list,
  remove = () => new Response(null, { status: 204 }),
  sent = [],
}: {
  detail?: Answer;
  approve?: Answer;
  reject?: Answer;
  questions?: readonly unknown[];
  list?: Answer;
  remove?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/admin/jobs/101') {
      return Promise.resolve(detail());
    }
    if (method === 'GET' && url.startsWith('/api/jobs/101/questions')) {
      return Promise.resolve(list ? list() : json(200, questionPage(questions)));
    }
    if (method === 'GET' && url.startsWith('/api/admin/jobs?')) {
      return Promise.resolve(json(200, questionPage([])));
    }
    if (method === 'POST' && url === '/api/admin/jobs/101/approve') {
      sent.push(request);
      return Promise.resolve(approve());
    }
    if (method === 'POST' && url === '/api/admin/jobs/101/reject') {
      sent.push(request);
      return Promise.resolve(reject());
    }
    if (method === 'DELETE' && url === '/api/admin/jobs/101/questions/7') {
      sent.push(request);
      return Promise.resolve(remove());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/admin/jobs/101') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function detailRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line === 'GET /api/admin/jobs/101');
}

function dialog(role: 'alertdialog' | 'dialog' = 'alertdialog') {
  return within(screen.getByRole(role));
}

describe('관리자 공고 상세 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-04] Given JobDetail, When 렌더, Then 4.5 표시 필드와 rejectReason, cancelReason이 보인다', async () => {
    enter(
      detailApi({
        detail: () =>
          json(200, { ...DETAIL, status: 'REJECTED', rejectReason: '사진이 없습니다.' }),
      }),
    );

    expect(await screen.findByRole('heading', { name: '사과 수확 일손 구합니다' })).toBeVisible();
    expect(screen.getByText('경북 안동시 길안면 1')).toBeVisible();
    expect(screen.getByText('사과 따기')).toBeVisible();
    expect(screen.getByText('김농부')).toBeVisible();
    expect(screen.getByText(/반려 사유.*사진이 없습니다\./)).toBeVisible();
  });

  it('[JOB-04] Given status CANCELED, When 렌더, Then cancelReason이 보인다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, status: 'CANCELED', cancelReason: '일정 변경' }),
      }),
    );

    expect(await screen.findByText(/취소 사유.*일정 변경/)).toBeVisible();
    expect(screen.queryByRole('button', { name: '승인' })).toBeNull();
    expect(screen.queryByRole('button', { name: '반려' })).toBeNull();
  });

  it('[JOB-04] Given status PENDING이고 첫 작업일 전, When 렌더, Then [승인]과 [반려]가 활성이다', async () => {
    enter(detailApi());

    expect(await screen.findByRole('button', { name: '승인' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '반려' })).toBeEnabled();
  });

  it('[JOB-04] Given status PENDING이고 오늘이 firstWorkDate와 같음, When 렌더, Then [승인]이 비활성이고 안내가 보인다 (PRD 10절 D9)', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, firstWorkDate: todayKst(), workDates: [todayKst()] }),
      }),
    );

    expect(await screen.findByRole('button', { name: '승인' })).toBeDisabled();
    expect(screen.getByText('첫 작업일이 지나 승인할 수 없습니다. 반려하세요.')).toBeVisible();
    expect(screen.getByRole('button', { name: '반려' })).toBeEnabled();
  });

  it('[JOB-04] Given 상세 404, When 렌더, Then 3절 NOT_FOUND 빈 상태와 /admin/jobs 링크다', async () => {
    enter(detailApi({ detail: failure(404, 'NOT_FOUND') }));

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없습니다.' })).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute('href', '/admin/jobs');
  });
});

describe('관리자 공고 승인·반려', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-04] Given [승인], When 단순 확인 모달에서 확인, Then POST approve 뒤 토스트와 /admin/jobs 이동이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '승인' }));
    await user.click(dialog().getByRole('button', { name: '승인' }));

    expect(await screen.findByText('승인했습니다.')).toBeVisible();
    await waitFor(() => expect(currentLocation()).toBe('/admin/jobs'));
    expect(sent.map(({ method, url }) => `${method} ${url}`)).toEqual([
      'POST /api/admin/jobs/101/approve',
    ]);
  });

  it('[JOB-04] Given [반려], When 사유 없이 확인, Then 요청하지 않고 필수 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '반려' }));
    await user.click(dialog('dialog').getByRole('button', { name: '반려' }));

    expect(await dialog('dialog').findByText(REQUIRED)).toBeVisible();
    expect(sent).toEqual([]);
  });

  it('[JOB-04] Given [반려], When 사유가 처리 사유 길이 밖, Then 요청하지 않고 5절 reason 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '반려' }));
    await user.type(dialog('dialog').getByRole('textbox', { name: '반려 사유' }), '가');
    await user.click(dialog('dialog').getByRole('button', { name: '반려' }));

    expect(await dialog('dialog').findByText(REASON_MESSAGE)).toBeVisible();
    expect(sent).toEqual([]);
  });

  it('[JOB-04] Given [반려], When 사유를 넣고 확인, Then POST reject 본문에 reason이 있고 토스트와 /admin/jobs 이동이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '반려' }));
    await user.type(
      dialog('dialog').getByRole('textbox', { name: '반려 사유' }),
      '사진이 없습니다.',
    );
    await user.click(dialog('dialog').getByRole('button', { name: '반려' }));

    expect(await screen.findByText('반려했습니다.')).toBeVisible();
    await waitFor(() => expect(currentLocation()).toBe('/admin/jobs'));
    expect(sent).toEqual([
      expect.objectContaining({
        method: 'POST',
        url: '/api/admin/jobs/101/reject',
        body: { reason: '사진이 없습니다.' },
      }),
    ]);
  });

  it('[JOB-04] Given 승인이 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 [admin, job, id]가 무효화되고 이동하지 않는다', async () => {
    const user = userEvent.setup();
    const { client, fetchMock } = enter(detailApi({ approve: failure(409, 'INVALID_STATE') }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await user.click(await screen.findByRole('button', { name: '승인' }));
    await user.click(dialog().getByRole('button', { name: '승인' }));

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'job', 101] });
    expect(currentLocation()).toBe('/admin/jobs/101');
  });
});

describe('관리자 공고 상세 문의', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-06] Given 문의가 있는 공고, When 관리자 공고 상세 렌더, Then 문의 목록이 보이고 행마다 [삭제]가 있으며 입력란과 답변 버튼은 없다', async () => {
    enter(detailApi());

    expect(await screen.findByText('주차할 곳이 있나요?')).toBeVisible();
    expect(screen.getByText('점심은 주시나요?')).toBeVisible();
    expect(screen.getAllByRole('button', { name: '삭제' })).toHaveLength(2);
    expect(screen.queryByRole('textbox', { name: '문의 내용' })).toBeNull();
    expect(screen.queryByRole('button', { name: '문의 등록' })).toBeNull();
    expect(screen.queryByRole('button', { name: /^답변/ })).toBeNull();
  });

  it('[JOB-06] Given [삭제], When 단순 확인, Then DELETE 뒤 토스트 "문의를 삭제했습니다."와 목록 새로고침이고 화면에 머문다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(detailApi({ sent }));
    await screen.findByText('주차할 곳이 있나요?');

    const [first] = screen.getAllByRole('button', { name: '삭제' });
    if (first === undefined) {
      throw new Error('삭제 버튼이 없습니다.');
    }
    await user.click(first);
    await user.click(dialog().getByRole('button', { name: '삭제' }));

    expect(await screen.findByText('문의를 삭제했습니다.')).toBeVisible();
    expect(sent.map(({ method, url }) => `${method} ${url}`)).toEqual([
      'DELETE /api/admin/jobs/101/questions/7',
    ]);
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((line) => line.startsWith('GET /api/jobs/101/questions')),
      ).toHaveLength(2),
    );
    expect(currentLocation()).toBe('/admin/jobs/101');
  });

  it('[JOB-06] Given 문의 목록 조회가 404 NOT_FOUND, When 렌더, Then [admin, job, id]를 다시 조회해 화면 전체가 404 빈 상태다', async () => {
    let detailCalls = 0;
    const detail: Answer = () => {
      detailCalls += 1;
      return detailCalls === 1 ? json(200, DETAIL) : failure(404, 'NOT_FOUND')();
    };
    enter(detailApi({ detail, list: failure(404, 'NOT_FOUND') }));

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없습니다.' })).toBeVisible();
    expect(detailCalls).toBe(2);
  });

  it('[JOB-06] Given 문의 0건, When 렌더, Then "아직 문의가 없습니다."다', async () => {
    enter(detailApi({ questions: [] }));

    expect(await screen.findByText('아직 문의가 없습니다.')).toBeVisible();
  });
});
