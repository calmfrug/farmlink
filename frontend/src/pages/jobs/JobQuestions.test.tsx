import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  type ResponseBody,
  currentLocation,
  json,
  renderAt,
  urlOf,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { ErrorCode } from '../../api/apiError';
import type { components } from '../../api/schema';
import { jobDetailOf } from '../../testing/fixtures';

const MY_ID = 1;
const USER: Session = 'USER';
const ADMIN: Session = 'ADMIN';

const DETAIL = {
  ...jobDetailOf(),
  id: 101,
  title: '사과 수확 일손 구합니다',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  status: 'OPEN',
  headcount: 5,
  remainingHeadcount: 2,
  dailyWage: 120000,
  workDates: ['2099-12-10'],
  dateSlots: [{ workDate: '2099-12-10', acceptedCount: 0, remaining: 5 }],
  files: [],
  poster: { id: 12, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  myApplication: null,
  weather: [],
} satisfies components['schemas']['JobDetail'];

const OWN = {
  ...DETAIL,
  poster: { ...DETAIL.poster, id: MY_ID },
} satisfies components['schemas']['JobDetail'];

const WAITING = {
  id: 7,
  jobPostId: 101,
  asker: { id: 2, name: '이일꾼' },
  content: '주차할 곳이 있나요?',
  createdAt: '2099-12-02T10:30:00+09:00',
  deletable: false,
} satisfies components['schemas']['JobQuestionItem'];

const ANSWERED = {
  ...WAITING,
  id: 8,
  asker: { id: 3, name: '박작업' },
  content: '점심은 주시나요?',
  answer: '도시락을 드립니다.',
  answeredAt: '2099-12-03T08:15:00+09:00',
} satisfies components['schemas']['JobQuestionItem'];

const MINE = {
  ...WAITING,
  id: 9,
  content: '제 문의입니다.',
  asker: { id: MY_ID, name: '김농부' },
  deletable: true,
} satisfies components['schemas']['JobQuestionItem'];

const MESSAGES = {
  INVALID_STATE: '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.',
  NOT_FOUND: '요청한 내용을 찾을 수 없어요',
} as const;

type Answer = () => Response | Promise<Response>;

const ok =
  (status: number, body: ResponseBody): Answer =>
  () =>
    json(status, body);

const failure = (status: number, code: ErrorCode): Answer =>
  ok(status, { code, message: '', fieldErrors: [] });

const page = (
  content: components['schemas']['JobQuestionItem'][],
  totalPages = 1,
  totalElements = content.length,
) => ({
  content,
  page: 0,
  size: 10,
  totalElements,
  totalPages,
});

function questionsApi({
  detail = ok(200, DETAIL),
  list = ok(200, page([WAITING, ANSWERED])),
  create = ok(201, WAITING),
  remove = () => new Response(null, { status: 204 }),
  answer = ok(200, ANSWERED),
}: {
  detail?: Answer;
  list?: Answer;
  create?: Answer;
  remove?: Answer;
  answer?: Answer;
} = {}): ApiHandler {
  return ({ method, url }) => {
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(detail());
    }
    if (method === 'GET' && url.startsWith('/api/jobs/101/questions')) {
      return Promise.resolve(list());
    }
    if (method === 'POST' && url === '/api/jobs/101/questions') {
      return Promise.resolve(create());
    }
    if (method === 'DELETE' && url === '/api/jobs/101/questions/9') {
      return Promise.resolve(remove());
    }
    if (method === 'PUT' && url === '/api/jobs/101/questions/8/answer') {
      return Promise.resolve(answer());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, session: Session = 'USER', path = '/jobs/101') {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((request) =>
    request.startsWith('GET /api/jobs/101/questions'),
  );
}

function bodyOfRequest(
  fetchMock: Parameters<typeof requestsOf>[0],
  method: string,
  url: string,
): unknown {
  const call = fetchMock.mock.calls.find(
    ([input, init]) => urlOf(input) === url && (init?.method ?? 'GET').toUpperCase() === method,
  );
  return typeof call?.[1]?.body === 'string' ? JSON.parse(call[1].body) : undefined;
}

async function pick(user: ReturnType<typeof userEvent.setup>, label: string): Promise<void> {
  for (const more of screen.getAllByRole('button', { name: '더보기' })) {
    await user.click(more);
    const item = screen.queryByRole('menuitem', { name: label });
    if (item !== null) {
      await user.click(item);
      return;
    }
    await user.keyboard('{Escape}');
  }
  throw new Error(`메뉴 항목 "${label}"이 없다`);
}

async function loaded(): Promise<void> {
  await screen.findByText('주차할 곳이 있나요?');
}

function questionBox(): HTMLElement {
  return screen.getByRole('textbox', { name: '문의 내용' });
}

describe('공고 상세 문의 영역 입력', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-06] Given USER이고 다른 회원의 OPEN 공고, When 렌더, Then 문의 입력란과 [문의 등록]이 보인다', async () => {
    enter(questionsApi());
    await loaded();

    expect(questionBox()).toBeVisible();
    expect(screen.getByRole('button', { name: '문의 등록' })).toBeVisible();
  });

  it('[JOB-06] Given 비로그인, When 렌더, Then 입력란 대신 "로그인하고 문의하기" 링크다', async () => {
    enter(questionsApi(), 'guest');
    await loaded();

    const link = screen.getByRole('link', { name: '로그인하고 문의하기' });
    const next = new URLSearchParams((link.getAttribute('href') ?? '').split('?')[1]).get('next');
    expect(next).toBe('/jobs/101');
    expect(screen.queryByRole('textbox', { name: '문의 내용' })).not.toBeInTheDocument();
  });

  it.each([
    ['본인 공고', ok(200, OWN), USER],
    ['CLOSED 공고', ok(200, { ...DETAIL, status: 'CLOSED' }), USER],
    ['ADMIN', ok(200, DETAIL), ADMIN],
  ])('[JOB-06] Given %s, When 렌더, Then 문의 입력란이 없다', async (_name, detail, session) => {
    enter(questionsApi({ detail }), session);
    await loaded();

    expect(screen.queryByRole('textbox', { name: '문의 내용' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '문의 등록' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: '로그인하고 문의하기' })).not.toBeInTheDocument();
  });

  it.each([
    ['1자', '가', '문의 내용은 2~500자로 입력하세요.'],
    ['501자', '가'.repeat(501), '문의 내용은 2~500자로 입력하세요.'],
    ['공백만', '   ', '필수 항목입니다. 값을 입력하거나 고르세요.'],
  ])(
    '[JOB-06] Given content가 %s, When [문의 등록], Then 요청하지 않고 5절 문구가 입력 아래에 보인다',
    async (_name, content, message) => {
      const user = userEvent.setup();
      const { fetchMock } = enter(questionsApi());
      await loaded();

      await user.click(questionBox());
      await user.paste(content);
      await user.click(screen.getByRole('button', { name: '문의 등록' }));

      expect(await screen.findByText(message)).toBeVisible();
      expect(requestsOf(fetchMock)).not.toContain('POST /api/jobs/101/questions');
    },
  );

  it('[JOB-06] Given URL qpage=3에서 유효한 content, When [문의 등록] 성공, Then POST 뒤 qpage가 1이 되고 입력란이 비며 토스트와 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      questionsApi({ list: ok(200, page([WAITING, ANSWERED], 3)) }),
      'USER',
      '/jobs/101?qpage=3',
    );
    await loaded();
    const before = listRequests(fetchMock).length;

    await user.type(questionBox(), '주차 가능합니다?');
    await user.click(screen.getByRole('button', { name: '문의 등록' }));

    expect(await screen.findByText('문의를 등록했어요')).toBeVisible();
    expect(bodyOfRequest(fetchMock, 'POST', '/api/jobs/101/questions')).toEqual({
      content: '주차 가능합니다?',
    });
    await waitFor(() => expect(currentLocation()).toBe('/jobs/101?qpage=1'));
    expect(questionBox()).toHaveValue('');
    await waitFor(() => expect(listRequests(fetchMock).length).toBeGreaterThan(before));
  });

  it('[JOB-06] Given 문의 등록이 409 BLOCKED, When 응답, Then 토스트가 "차단 관계인 회원의 공고에는 문의할 수 없어요"다', async () => {
    const user = userEvent.setup();
    enter(questionsApi({ create: failure(409, 'BLOCKED') }));
    await loaded();

    await user.type(questionBox(), '주차 가능합니다?');
    await user.click(screen.getByRole('button', { name: '문의 등록' }));

    expect(await screen.findByText('차단 관계인 회원의 공고에는 문의할 수 없어요')).toBeVisible();
    expect(screen.queryByText('문의를 등록했어요')).not.toBeInTheDocument();
  });

  it('[JOB-06] Given 문의 등록이 409 INVALID_STATE, When 응답, Then 3절 문구 토스트 뒤 문의 목록이 다시 조회된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(questionsApi({ create: failure(409, 'INVALID_STATE') }));
    await loaded();
    const before = listRequests(fetchMock).length;

    await user.type(questionBox(), '주차 가능합니다?');
    await user.click(screen.getByRole('button', { name: '문의 등록' }));

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock).length).toBeGreaterThan(before));
  });
});

describe('공고 상세 문의 영역 목록과 삭제', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-06] Given URL qpage=2, When 렌더, Then GET /api/jobs/{id}/questions에 page=1을 보낸다', async () => {
    const { fetchMock } = enter(questionsApi(), 'USER', '/jobs/101?qpage=2');
    await loaded();

    expect(listRequests(fetchMock)).toEqual(['GET /api/jobs/101/questions?page=1']);
  });

  it('[JOB-06] Given 문의 목록 조회가 404 NOT_FOUND, When 렌더, Then 공고 상세를 다시 조회해 404 빈 상태가 보인다', async () => {
    let detailCalls = 0;
    const detail: Answer = () => {
      detailCalls += 1;
      return detailCalls === 1 ? json(200, DETAIL) : failure(404, 'NOT_FOUND')();
    };
    enter(questionsApi({ detail, list: failure(404, 'NOT_FOUND') }));

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없어요.' })).toBeVisible();
    expect(detailCalls).toBe(2);
  });

  it('[JOB-06] Given qpage가 마지막 쪽보다 크고 전체 문의가 1건 이상, When 렌더, Then 빈 상태 대신 페이지 이동만 보인다', async () => {
    enter(questionsApi({ list: ok(200, page([], 1, 3)) }), 'USER', '/jobs/101?qpage=5');

    expect(await screen.findByRole('navigation', { name: '페이지' })).toBeVisible();
    expect(screen.queryByText('아직 문의가 없어요.')).not.toBeInTheDocument();
  });

  it('[JOB-06] Given 전체 문의가 0건, When 렌더, Then "아직 문의가 없어요."가 보인다', async () => {
    enter(questionsApi({ list: ok(200, page([], 0, 0)) }));

    expect(await screen.findByText('아직 문의가 없어요.')).toBeVisible();
  });

  it('[JOB-06] Given 문의 목록이 404이고 상세 재조회는 200, When 렌더, Then 오류와 [다시 시도]가 보이고 누르면 목록이 다시 조회된다', async () => {
    const user = userEvent.setup();
    let listCalls = 0;
    const list: Answer = () => {
      listCalls += 1;
      return listCalls === 1 ? failure(404, 'NOT_FOUND')() : json(200, page([WAITING]));
    };
    enter(questionsApi({ list }));

    await user.click(await screen.findByRole('button', { name: '다시 시도' }));

    expect(await screen.findByText(WAITING.content)).toBeVisible();
  });

  it('[JOB-06] Given deletable true와 false, When 렌더, Then true인 행만 [삭제]가 보인다. 단순 확인 뒤 DELETE와 토스트 "문의를 삭제했어요"다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(questionsApi({ list: ok(200, page([WAITING, MINE])) }));
    await loaded();
    const before = listRequests(fetchMock).length;

    expect(screen.getAllByRole('button', { name: '더보기' })).toHaveLength(1);
    await pick(user, '삭제');
    const dialog = within(screen.getByRole('alertdialog'));
    expect(requestsOf(fetchMock)).not.toContain('DELETE /api/jobs/101/questions/9');
    await user.click(dialog.getByRole('button', { name: '삭제' }));

    expect(await screen.findByText('문의를 삭제했어요')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('DELETE /api/jobs/101/questions/9');
    await waitFor(() => expect(listRequests(fetchMock).length).toBeGreaterThan(before));
  });

  it('[JOB-06] Given 문의 삭제가 404 NOT_FOUND, When 응답, Then 3절 문구 토스트 뒤 문의 목록이 다시 조회된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      questionsApi({ list: ok(200, page([WAITING, MINE])), remove: failure(404, 'NOT_FOUND') }),
    );
    await loaded();
    const before = listRequests(fetchMock).length;

    await pick(user, '삭제');
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '삭제' }));

    expect(await screen.findByText(MESSAGES.NOT_FOUND)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock).length).toBeGreaterThan(before));
  });
});

describe('공고 상세 문의 영역 답변', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-07] Given poster.id가 내 id, When 렌더, Then answer가 없는 행은 [답변], 있는 행은 [답변 수정]이 보이고 다른 회원에게는 없다', async () => {
    enter(questionsApi({ detail: ok(200, OWN) }));
    await loaded();

    const user = userEvent.setup();
    const labels: string[] = [];
    for (const more of screen.getAllByRole('button', { name: '더보기' })) {
      await user.click(more);
      const menu = screen
        .getAllByRole('menu')
        .find((candidate) => candidate.id === more.getAttribute('aria-controls'));
      if (!menu) throw new Error('더보기가 여는 메뉴가 없다');
      within(menu)
        .getAllByRole('menuitem')
        .forEach((item) => labels.push(item.textContent ?? ''));
      await user.keyboard('{Escape}');
    }

    expect(labels.sort()).toEqual(['답변', '답변 수정']);
  });

  it('[JOB-07] Given 다른 회원, When 렌더, Then [답변]과 [답변 수정]이 없다', async () => {
    enter(questionsApi());
    await loaded();

    expect(screen.queryByRole('button', { name: '더보기' })).not.toBeInTheDocument();
  });

  it('[JOB-07] Given [답변 수정], When 클릭, Then 입력란에 기존 answer가 채워진다', async () => {
    const user = userEvent.setup();
    enter(questionsApi({ detail: ok(200, OWN) }));
    await loaded();

    await pick(user, '답변 수정');

    expect(screen.getByRole('textbox', { name: '답변' })).toHaveValue('도시락을 드립니다.');
  });

  it('[JOB-07] Given 유효한 answer, When [저장] 성공, Then PUT 뒤 입력란이 닫히고 토스트 "답변을 저장했어요"다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(questionsApi({ detail: ok(200, OWN) }));
    await loaded();

    await pick(user, '답변 수정');
    const box = screen.getByRole('textbox', { name: '답변' });
    await user.clear(box);
    await user.type(box, '간식도 드립니다.');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('답변을 저장했어요')).toBeVisible();
    expect(bodyOfRequest(fetchMock, 'PUT', '/api/jobs/101/questions/8/answer')).toEqual({
      answer: '간식도 드립니다.',
    });
    expect(screen.queryByRole('textbox', { name: '답변' })).not.toBeInTheDocument();
  });

  it('[JOB-07] Given 모든 요청이 네트워크 오류, When 답변을 고쳐 [저장], Then 문의 다시 받기가 실패해도 입력란과 고친 답변이 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = questionsApi({ detail: ok(200, OWN) });
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    await loaded();

    await pick(user, '답변 수정');
    const box = screen.getByRole('textbox', { name: '답변' });
    await user.clear(box);
    await user.type(box, '간식도 드립니다.');
    offline = true;
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(
      () => expect(screen.getByRole('button', { name: '저장' })).not.toHaveAttribute('aria-busy'),
      { timeout: 4000 },
    );
    expect(screen.getByRole('textbox', { name: '답변' })).toHaveValue('간식도 드립니다.');
  });

  it('[JOB-07] Given answer가 PRD 6절 길이 밖, When [저장], Then 요청하지 않고 5절 문구다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(questionsApi({ detail: ok(200, OWN) }));
    await loaded();

    await pick(user, '답변 수정');
    const box = screen.getByRole('textbox', { name: '답변' });
    await user.clear(box);
    await user.type(box, '네');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('답변은 2~500자로 입력하세요.')).toBeVisible();
    expect(requestsOf(fetchMock).filter((request) => request.startsWith('PUT'))).toEqual([]);
  });

  it('[JOB-06] Given 답변이 404 NOT_FOUND, When 응답, Then 3절 문구 토스트 뒤 문의 목록이 다시 조회된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      questionsApi({ detail: ok(200, OWN), answer: failure(404, 'NOT_FOUND') }),
    );
    await loaded();
    const before = listRequests(fetchMock).length;

    await pick(user, '답변 수정');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText(MESSAGES.NOT_FOUND)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock).length).toBeGreaterThan(before));
  });
});

describe('공고 상세 문의 영역 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-06] Given 받은 문의 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(questionsApi());
    await screen.findByText(WAITING.content);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByText(WAITING.content)).toBeVisible();
  });
});
