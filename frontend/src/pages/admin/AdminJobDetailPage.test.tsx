import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { addDays, todayKst } from '../../lib/date';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { stubScreen } from '../../testing/media';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import { jobDetailOf, jobFileOf } from '../../testing/fixtures';

const FIRST_WORK_DATE = addDays(todayKst(), 5);

const DETAIL = {
  ...jobDetailOf(),
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  regionName: '경북',
  cropName: '과수',
  workTypeName: '수확',
  address: '경북 안동시 길안면 1',
  description: '사과 따기',
  headcount: 5,
  remainingHeadcount: 5,
  dailyWage: 120000,
  startTime: '08:00',
  firstWorkDate: FIRST_WORK_DATE,
  lastWorkDate: FIRST_WORK_DATE,
  workDates: [FIRST_WORK_DATE],
  files: [],
  poster: { id: 12, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  hiddenReason: null,
  cancelReason: null,
  myApplication: null,
  weather: [],
} satisfies components['schemas']['JobDetail'];

const QUESTION = {
  id: 7,
  jobPostId: 101,
  asker: { id: 2, name: '이일꾼' },
  content: '주차할 곳이 있나요?',
  createdAt: '2026-12-02T10:30:00+09:00',
  deletable: false,
} satisfies components['schemas']['JobQuestionItem'];

const ANSWERED = {
  ...QUESTION,
  id: 8,
  content: '점심은 주시나요?',
  answer: '도시락을 드립니다.',
  answeredAt: '2026-12-03T08:15:00+09:00',
} satisfies components['schemas']['JobQuestionItem'];

const MESSAGES = {
  INVALID_STATE: '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.',
  NOT_FOUND: '요청한 내용을 찾을 수 없어요',
} as const;

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const REASON_MESSAGE = '사유는 2~500자로 입력하세요.';

type Answer = () => Response;
type Sent = { method: string; url: string; body: unknown };

function failure(status: number, code: ErrorCode): Answer {
  return () => json(status, { code, message: '', fieldErrors: [] });
}

function questionPage<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 10, totalElements: content.length, totalPages: 1 };
}

function detailApi({
  detail = () => json(200, DETAIL),
  hide = () => json(200, { ...DETAIL, status: 'HIDDEN', hiddenReason: '부적절한 내용입니다.' }),
  questions = [QUESTION, ANSWERED],
  list,
  remove = () => new Response(null, { status: 204 }),
  unblind = () => json(200, DETAIL),
  sent = [],
}: {
  detail?: Answer;
  hide?: Answer;
  unblind?: Answer;
  questions?: readonly components['schemas']['JobQuestionItem'][];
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
    if (method === 'GET' && hasQuery(url, '/api/admin/jobs')) {
      return Promise.resolve(json(200, questionPage([])));
    }
    if (method === 'POST' && url === '/api/admin/jobs/101/hide') {
      sent.push(request);
      return Promise.resolve(hide());
    }
    if (method === 'POST' && url === '/api/admin/jobs/101/unblind') {
      sent.push(request);
      return Promise.resolve(unblind());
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

  it('[JOB-04] Given status HIDDEN인 JobDetail, When 렌더, Then 4.5 표시 필드와 "내린 사유" 줄이 보이고 [내리기]는 없다', async () => {
    enter(
      detailApi({
        detail: () =>
          json(200, { ...DETAIL, status: 'HIDDEN', hiddenReason: '부적절한 내용입니다.' }),
      }),
    );

    expect(await screen.findByRole('heading', { name: '사과 수확 일손 구합니다' })).toBeVisible();
    expect(screen.getByText('경북 안동시 길안면 1')).toBeVisible();
    expect(screen.getByText('사과 따기')).toBeVisible();
    expect(screen.getByText('김농부')).toBeVisible();
    expect(screen.getByText('내린 사유: 부적절한 내용입니다.')).toBeVisible();
    expect(screen.queryByRole('button', { name: '내리기' })).toBeNull();
  });

  it('[JOB-04] Given 좁은 화면, When 관리자 상세 렌더, Then 하는 일이 공고 내용보다 먼저다', async () => {
    stubScreen(true);
    enter(detailApi({ detail: () => json(200, { ...DETAIL, status: 'COMPLETED' }) }));
    const content = await screen.findByRole('region', { name: '하는 일' });
    const facts = screen.getByRole('region', { name: '공고 내용' });

    expect(content.compareDocumentPosition(facts) & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
  });

  it('[JOB-02] Given 사진이 있는 공고의 관리자 상세, When "농가가 올린 사진 2장 보기"를 누름, Then 사진 두 장이 모두 보인다', async () => {
    const files = [55, 56].map((id) => ({ ...jobFileOf(id), originalName: `p${id}.jpg` }));
    enter(detailApi({ detail: () => json(200, { ...DETAIL, files }) }));

    await userEvent.click(await screen.findByRole('button', { name: '농가가 올린 사진 2장 보기' }));

    const photos = within(await screen.findByRole('dialog', { name: '농가가 올린 사진' }));
    expect(photos.getAllByRole('img').map((image) => image.getAttribute('src'))).toEqual([
      '/api/files/55',
      '/api/files/56',
    ]);
  });

  it('[JOB-04] Given status CANCELED, When 렌더, Then cancelReason이 보이고 [내리기] [승인] [반려]가 없다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, status: 'CANCELED', cancelReason: '일정 변경' }),
      }),
    );

    expect(await screen.findByText(/취소 사유.*일정 변경/)).toBeVisible();
    expect(screen.queryByRole('button', { name: '내리기' })).toBeNull();
    expect(screen.queryByRole('button', { name: '승인' })).toBeNull();
    expect(screen.queryByRole('button', { name: '반려' })).toBeNull();
  });

  it.each(['OPEN', 'CLOSED'] as const)(
    '[JOB-04] Given status %s이고 마지막 작업일 전, When 렌더, Then [내리기]가 있고 [승인] [반려]는 없다',
    async (status) => {
      enter(detailApi({ detail: () => json(200, { ...DETAIL, status }) }));

      expect(await screen.findByRole('button', { name: '내리기' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      );
      expect(screen.queryByRole('button', { name: '승인' })).toBeNull();
      expect(screen.queryByRole('button', { name: '반려' })).toBeNull();
    },
  );

  it('[JOB-04] Given status COMPLETED, When 렌더, Then [내리기]가 없다', async () => {
    enter(detailApi({ detail: () => json(200, { ...DETAIL, status: 'COMPLETED' }) }));

    await screen.findByRole('heading', { name: '사과 수확 일손 구합니다' });
    expect(screen.queryByRole('button', { name: '내리기' })).toBeNull();
  });

  it('[JOB-04] Given 마지막 작업일이 어제인 OPEN 공고, When 렌더, Then [내리기]가 없다', async () => {
    const yesterday = addDays(todayKst(), -1);
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, firstWorkDate: yesterday, lastWorkDate: yesterday }),
      }),
    );

    await screen.findByRole('heading', { name: '사과 수확 일손 구합니다' });
    expect(screen.queryByRole('button', { name: '내리기' })).toBeNull();
  });

  it('[JOB-04] Given 마지막 작업일이 오늘인 OPEN 공고, When 렌더, Then [내리기]가 있다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, firstWorkDate: todayKst(), lastWorkDate: todayKst() }),
      }),
    );

    expect(await screen.findByRole('button', { name: '내리기' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[JOB-04] Given 상세 404, When 렌더, Then 3절 NOT_FOUND 빈 상태와 /admin/jobs 링크다', async () => {
    enter(detailApi({ detail: failure(404, 'NOT_FOUND') }));

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없어요.' })).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute('href', '/admin/jobs');
  });
});

describe('관리자 공고 내리기', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-04] Given [내리기], When 모달을 열고 사유를 적어 "내리기", Then 모달 문구가 보이고 POST hide에 reason을 보내며 토스트 뒤 상세를 새로고침한다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { client, fetchMock } = enter(detailApi({ sent }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await user.click(await screen.findByRole('button', { name: '내리기' }));
    expect(dialog('dialog').getByText('공고를 내릴까요?')).toBeVisible();
    expect(
      dialog('dialog').getByText(
        '내리면 작성자 말고는 볼 수 없어요. 진행 중인 지원과 제안은 취소돼요. 노쇼 이의가 있거나 오늘 출근을 신고한 지원은 처리가 끝날 때까지 남아요. 되돌릴 수 없어요.',
      ),
    ).toBeVisible();
    await user.type(
      dialog('dialog').getByRole('textbox', { name: '내린 사유' }),
      '부적절한 내용입니다.',
    );
    await user.click(dialog('dialog').getByRole('button', { name: '내리기' }));

    expect(await screen.findByText('공고를 내렸어요')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({
        method: 'POST',
        url: '/api/admin/jobs/101/hide',
        body: { reason: '부적절한 내용입니다.' },
      }),
    ]);
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    for (const queryKey of [
      ['admin', 'jobs'],
      ['admin', 'job', 101],
      ['jobs'],
      ['admin', 'pendingCounts'],
    ]) {
      expect(invalidate).toHaveBeenCalledWith({ queryKey });
    }
    expect(currentLocation()).toBe('/admin/jobs/101');
  });

  it('[JOB-04] Given 사유 입력이 비어 있음, When "내리기", Then 요청하지 않고 필드 아래에 필수 문구가 보인다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '내리기' }));
    await user.click(dialog('dialog').getByRole('button', { name: '내리기' }));

    expect(await dialog('dialog').findByText(REQUIRED)).toBeVisible();
    expect(sent).toEqual([]);
  });

  it('[JOB-04] Given 사유가 처리 사유 길이 밖, When "내리기", Then 요청하지 않고 reason 문구가 보인다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '내리기' }));
    await user.type(dialog('dialog').getByRole('textbox', { name: '내린 사유' }), '가');
    await user.click(dialog('dialog').getByRole('button', { name: '내리기' }));

    expect(await dialog('dialog').findByText(REASON_MESSAGE)).toBeVisible();
    expect(sent).toEqual([]);
  });

  it('[JOB-04] Given 내리기가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 [admin, job, id]가 무효화되고 이동하지 않는다', async () => {
    const user = userEvent.setup();
    const { client, fetchMock } = enter(detailApi({ hide: failure(409, 'INVALID_STATE') }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await user.click(await screen.findByRole('button', { name: '내리기' }));
    await user.type(
      dialog('dialog').getByRole('textbox', { name: '내린 사유' }),
      '부적절한 내용입니다.',
    );
    await user.click(dialog('dialog').getByRole('button', { name: '내리기' }));

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'job', 101] });
    expect(currentLocation()).toBe('/admin/jobs/101');
  });

  it('[JOB-04] Given 모든 요청이 네트워크 오류, When 사유를 넣고 "내리기", Then 상세 다시 받기가 실패해도 모달과 입력한 사유가 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = detailApi();
    const { fetchMock } = enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );

    await user.click(await screen.findByRole('button', { name: '내리기' }));
    await user.type(
      dialog('dialog').getByRole('textbox', { name: '내린 사유' }),
      '부적절한 내용입니다.',
    );
    offline = true;
    await user.click(dialog('dialog').getByRole('button', { name: '내리기' }));

    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(3), { timeout: 4000 });
    await waitFor(() =>
      expect(dialog('dialog').getByRole('button', { name: '내리기' })).not.toHaveAttribute(
        'aria-busy',
      ),
    );
    expect(dialog('dialog').getByRole('textbox', { name: '내린 사유' })).toHaveValue(
      '부적절한 내용입니다.',
    );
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

  it('[JOB-06] Given [삭제], When 단순 확인, Then DELETE 뒤 토스트 "문의를 삭제했어요"와 목록 새로고침이고 화면에 머문다', async () => {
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

    expect(await screen.findByText('문의를 삭제했어요')).toBeVisible();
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

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없어요.' })).toBeVisible();
    expect(detailCalls).toBe(2);
  });

  it('[JOB-06] Given 문의 0건, When 렌더, Then "아직 문의가 없어요."다', async () => {
    enter(detailApi({ questions: [] }));

    expect(await screen.findByText('아직 문의가 없어요.')).toBeVisible();
  });
});

describe('관리자 공고 상세 다시 보이기', () => {
  const BLINDED = {
    ...DETAIL,
    blindedAt: '2026-12-02T10:30:00+09:00',
  } satisfies components['schemas']['JobDetail'];

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-09] Given blindedAt이 있는 OPEN 공고, When [다시 보이기]를 누르고 모달에서 확인, Then POST unblind 뒤 토스트 "다시 보이게 했어요"와 상세 재조회다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { client, fetchMock } = enter(detailApi({ detail: () => json(200, BLINDED), sent }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    expect(await screen.findByText('검토 중')).toBeVisible();
    expect(screen.getByText('2026-12-02 10:30부터 가려짐')).toBeVisible();
    await user.click(screen.getByRole('button', { name: '다시 보이기' }));
    expect(dialog().getByText('글을 다시 보이게 할까요?')).toBeVisible();
    expect(
      dialog().getByText(
        '검색과 상세에 다시 나와요. 이 글은 신고가 더 들어와도 자동으로 가려지지 않아요.',
      ),
    ).toBeVisible();
    await user.click(dialog().getByRole('button', { name: '다시 보이기' }));

    expect(await screen.findByText('다시 보이게 했어요')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({ method: 'POST', url: '/api/admin/jobs/101/unblind' }),
    ]);
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    for (const queryKey of [
      ['admin', 'jobs'],
      ['admin', 'job', 101],
      ['jobs'],
      ['admin', 'pendingCounts'],
    ]) {
      expect(invalidate).toHaveBeenCalledWith({ queryKey });
    }
  });

  it('[RPT-09] Given blindedAt이 있는 OPEN 공고, When 렌더, Then 제목 옆에 "검토 중" 배지가 있고 안내 상자에 "부터 가려짐"과 [내리기], [다시 보이기]가 있다', async () => {
    enter(detailApi({ detail: () => json(200, BLINDED) }));

    const title = await screen.findByRole('heading', { name: DETAIL.title });
    expect(title.parentElement).toContainElement(screen.getByText('검토 중'));
    const box = within(screen.getByRole('region', { name: '신고가 들어와 검색에서 가려졌어요.' }));
    expect(box.getByText('2026-12-02 10:30부터 가려짐')).toBeVisible();
    expect(box.getByRole('button', { name: '내리기' })).toBeVisible();
    expect(box.getByRole('button', { name: '다시 보이기' })).toBeVisible();
    expect(screen.getAllByRole('button', { name: '내리기' })).toHaveLength(1);
  });

  it('[RPT-09] Given blindedAt이 null인 공고, When 렌더, Then [다시 보이기]가 없다', async () => {
    enter(detailApi());
    await screen.findByRole('button', { name: '내리기' });

    expect(screen.queryByRole('button', { name: '다시 보이기' })).not.toBeInTheDocument();
  });

  it('[RPT-09] Given blindedAt이 있는 HIDDEN 공고, When 렌더, Then [다시 보이기]와 "검토 중" 배지가 없다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...BLINDED, status: 'HIDDEN', hiddenReason: '부적절' }),
      }),
    );
    await screen.findByText('내린 사유: 부적절');
    expect(screen.queryByRole('button', { name: '다시 보이기' })).not.toBeInTheDocument();
    expect(screen.queryByText('검토 중')).not.toBeInTheDocument();
  });

  it('[RPT-09] Given 다시 보이기가 409 INVALID_STATE, When 확인, Then 모달이 닫히고 표준 토스트 뒤 상세를 다시 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      detailApi({ detail: () => json(200, BLINDED), unblind: failure(409, 'INVALID_STATE') }),
    );

    await user.click(await screen.findByRole('button', { name: '다시 보이기' }));
    await user.click(dialog().getByRole('button', { name: '다시 보이기' }));

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
  });
});

describe('관리자 공고 상세 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-04] Given 받은 공고, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(detailApi());
    await screen.findByRole('heading', { name: DETAIL.title });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByRole('heading', { name: DETAIL.title })).toBeVisible();
  });
});
