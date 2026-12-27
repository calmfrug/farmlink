import { type BoundFunctions, type queries, screen, waitFor, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { stubScreen } from '../../testing/media';
import { hasQuery, json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import type { FieldError } from '../../api/apiError';
import { jobDetailOf } from '../../testing/fixtures';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  workDayCount: 3,
  dailyWage: 120000,
  startTime: '08:00',
  restMinutes: 0,
  headcount: 5,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: 1,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: null,
  createdAt: '2099-12-01T09:40:00+09:00',
  editable: true,
  deletable: false,
} satisfies components['schemas']['JobSummary'];

const JOB_DELETABLE = { ...JOB, deletable: true } satisfies components['schemas']['JobSummary'];
const OTHER = {
  ...JOB,
  id: 102,
  title: '배 수확 일손',
} satisfies components['schemas']['JobSummary'];

const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';
const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const REASON_MESSAGE = '사유는 2~500자로 입력하세요.';
const SERVER_REASON = '서버가 거절한 사유입니다.';
const INVALID_INPUT = '입력값을 확인해 주세요.';

type Answer = () => Response;
type Sent = { method: string; url: string; body: unknown };

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []): Answer {
  return () => json(status, { code, message: '', fieldErrors });
}

function myJobsApi({
  jobs = [JOB],
  remove = () => new Response(null, { status: 204 }),
  cancel = () => json(200, jobDetailOf({ status: 'CANCELED' })),
  sent = [],
}: {
  jobs?: readonly components['schemas']['JobSummary'][];
  remove?: Answer;
  cancel?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/jobs/mine')) {
      sent.push(request);
      return Promise.resolve(json(200, page(jobs)));
    }
    if (method === 'DELETE' && url === '/api/jobs/101') {
      sent.push(request);
      return Promise.resolve(remove());
    }
    if (method === 'POST' && url === '/api/jobs/101/cancel') {
      sent.push(request);
      return Promise.resolve(cancel());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/jobs') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): number {
  return requestsOf(fetchMock).filter((request) => request.startsWith('GET /api/jobs/mine?'))
    .length;
}

type Cells = BoundFunctions<typeof queries>;

async function openMore(user: UserEvent, cells: Cells): Promise<HTMLElement> {
  const more = cells.getByRole('button', { name: '더보기' });
  await user.click(more);
  const menu = document.getElementById(more.getAttribute('aria-controls') ?? '');
  if (menu === null) {
    throw new Error('더보기 메뉴가 없습니다.');
  }
  return menu;
}

async function choose(user: UserEvent, cells: Cells, name: string) {
  const menu = await openMore(user, cells);
  await user.click(within(menu).getByRole('menuitem', { name }));
}

async function row(title = JOB.title): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  const item = link.closest('li');
  if (item === null) {
    throw new Error('공고 행이 없습니다.');
  }
  return item;
}

describe('내 공고 /my/jobs 표시', () => {
  it('[RPT-08] Given blindedAt이 있는 내 OPEN 공고, When 내 공고 렌더, Then 그 행의 "모집중" 배지 옆에 "검토 중" 배지가 보이고 blindedAt이 null인 행에는 없다', async () => {
    enter(
      myJobsApi({
        jobs: [
          { ...JOB, blindedAt: '2099-12-02T10:30:00+09:00' },
          { ...JOB, id: 102, title: '배 포장 도우미', blindedAt: null },
        ],
      }),
    );
    const blinded = within(await row());
    const plain = within(await row('배 포장 도우미'));

    expect(blinded.getByText('모집중')).toBeVisible();
    expect(blinded.getByText('검토 중')).toBeVisible();
    expect(plain.queryByText('검토 중')).toBeNull();
  });
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-01] Given JobSummary 목록, When 렌더, Then 행에 4.8 행 필드가 보이고 title은 /jobs/:id 링크다', async () => {
    enter(myJobsApi());
    const cells = within(await row());

    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByText('모집중')).toBeVisible();
    expect(cells.getByText('12월 10일 ~ 12월 14일')).toBeVisible();
    expect(cells.getByText('남은 자리 2')).toBeVisible();
    expect(cells.getByText('일당 120,000원')).toBeVisible();
    expect(cells.getByRole('link', { name: '지원자 관리' })).toHaveAttribute(
      'href',
      '/my/jobs/101/applicants',
    );
  });

  it('[JOB-01] Given 답할 지원이 있는 공고와 없는 시급 공고, When 렌더, Then 앞 공고는 날짜별 자리와 답할 지원 수, 가장 빠른 기한이 보이고 뒤 공고는 줄로 보인다', async () => {
    const waiting = {
      ...JOB,
      pendingCount: 7,
      nextResponseDeadline: '2099-12-05',
      dateSlots: [
        { workDate: '2099-12-10', acceptedCount: 3, remaining: 2, pendingCount: 7 },
        { workDate: '2099-12-14', acceptedCount: 5, remaining: 0, pendingCount: 0 },
      ],
    } satisfies components['schemas']['JobSummary'];
    enter(myJobsApi({ jobs: [{ ...OTHER, hourlyWage: 12000, pendingCount: 0 }, waiting] }));
    const cells = within(await row());

    const open = cells.getByRole('link', {
      name: '12월 10일 목요일, 5명 중 3명 수락, 답할 지원 7건',
    });
    expect(open).toHaveAttribute('href', '/my/jobs/101/applicants?workDate=2099-12-10');
    expect(within(open).getByText('2명 더')).toBeVisible();
    expect(within(open).getByRole('img', { name: '5명 중 3명' })).toBeVisible();
    expect(
      within(cells.getByRole('link', { name: '12월 14일 월요일, 5명 중 5명 수락' })).getByText(
        '다 찼어요',
      ),
    ).toBeVisible();
    expect(cells.getByText('답할 지원 7건')).toBeVisible();
    expect(cells.getByText(/가장 빠른 기한은 12월 5일까지예요\./)).toBeVisible();
    const other = within(await row(OTHER.title));
    expect(other.queryByText(/답할 지원/)).toBeNull();
    expect(other.getByText('시급 12,000원')).toBeVisible();
  });

  it('[JOB-01] Given 내 공고, When 렌더, Then 제목 옆에 /jobs/new로 가는 [공고 등록]이 있다', async () => {
    enter(myJobsApi());
    await row();

    expect(
      within(screen.getByRole('main')).getByRole('link', { name: '공고 등록' }),
    ).toHaveAttribute('href', '/jobs/new');
  });

  it('[JOB-01] Given editable true와 false, When 렌더, Then true만 "더보기"에 [수정]이 있고 고르면 /jobs/:id/edit로 간다', async () => {
    const user = userEvent.setup();
    const { visited } = enter(myJobsApi({ jobs: [JOB, { ...OTHER, editable: false }] }));
    const cells = within(await row());
    const other = within(await row(OTHER.title));

    const otherMenu = await openMore(user, other);
    expect(within(otherMenu).queryByRole('menuitem', { name: '수정' })).not.toBeInTheDocument();
    await user.keyboard('{Escape}');
    await choose(user, cells, '수정');

    await waitFor(() => expect(visited).toContain('/jobs/101/edit'));
  });

  it('(ID 없음) Given editable·deletable이 true인 OPEN 공고 행, When "더보기"를 누름, Then 수정, 삭제, 취소가 이 순서로 있고 [지원자 관리]는 행의 버튼이다', async () => {
    const user = userEvent.setup();
    enter(myJobsApi({ jobs: [JOB_DELETABLE] }));
    const cells = within(await row());

    const menu = await openMore(user, cells);

    expect(
      within(menu)
        .getAllByRole('menuitem')
        .map((item) => item.textContent),
    ).toEqual(['수정', '삭제', '취소']);
    expect(cells.getByRole('link', { name: '지원자 관리' })).toBeVisible();
    expect(within(menu).queryByRole('menuitem', { name: '지원자 관리' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 수정·삭제·취소가 모두 안 되는 공고 행, When 렌더, Then "더보기"가 없다', async () => {
    enter(
      myJobsApi({ jobs: [{ ...JOB, status: 'COMPLETED', editable: false, deletable: false }] }),
    );
    const cells = within(await row());

    expect(cells.queryByRole('button', { name: '더보기' })).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 두 줄로 쓴 내린 사유, When 내 공고 목록, Then 줄마다 나뉘어 보인다', async () => {
    enter(
      myJobsApi({
        jobs: [{ ...JOB, status: 'HIDDEN', hiddenReason: '허위예요.\n다시 올려 주세요.' }],
      }),
    );

    expect(await screen.findByText('관리자가 내린 공고예요. 사유: 허위예요.')).toBeVisible();
    expect(screen.getByText('다시 올려 주세요.')).toBeVisible();
  });

  it('[JOB-03] Given 내 공고 목록의 HIDDEN 행, When 열기, Then 배지 "내림", [지원자 관리], "관리자가 내린 공고예요. 사유: …"가 보이고 [수정] [삭제] [취소] 메뉴가 없다', async () => {
    enter(
      myJobsApi({
        jobs: [
          {
            ...JOB,
            status: 'HIDDEN',
            editable: false,
            deletable: false,
            hiddenReason: '부적절한 내용입니다.',
          },
        ],
      }),
    );
    const cells = within(await row());

    expect(cells.getByText('내림')).toBeVisible();
    expect(cells.getByRole('link', { name: '지원자 관리' })).toBeVisible();
    expect(screen.getByText('관리자가 내린 공고예요. 사유: 부적절한 내용입니다.')).toBeVisible();
    expect(cells.queryByRole('button', { name: '더보기' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 내 공고, When "내림" 칩을 누름, Then URL이 status=HIDDEN이고 page가 지워지며 그 칩이 눌린 상태다', async () => {
    const user = userEvent.setup();
    const { visited } = enter(myJobsApi(), '/my/jobs?page=2');
    await row();
    const filter = within(screen.getByRole('group', { name: '상태' }));
    expect(filter.getByRole('button', { name: '전체', pressed: true })).toBeVisible();

    await user.click(filter.getByRole('button', { name: '내림' }));

    await waitFor(() => expect(visited.at(-1)).toBe('/my/jobs?status=HIDDEN'));
    expect(filter.getByRole('button', { name: '내림', pressed: true })).toBeVisible();
    expect(filter.getByRole('button', { name: '전체', pressed: false })).toBeVisible();
  });

  it('[JOB-01] Given 0건, When 렌더, Then "등록한 공고가 없어요."와 /jobs/new 링크다', async () => {
    enter(myJobsApi({ jobs: [] }));

    expect(await screen.findByText('등록한 공고가 없어요.')).toBeVisible();
    expect(screen.getByRole('link', { name: '공고 등록하기' })).toHaveAttribute(
      'href',
      '/jobs/new',
    );
  });

  it('[JOB-01] Given URL status=COMPLETED이고 0건, When 렌더, Then "조건에 맞는 공고가 없어요."이고 /jobs/new 링크가 없다', async () => {
    enter(myJobsApi({ jobs: [] }), '/my/jobs?status=COMPLETED');

    expect(await screen.findByText('조건에 맞는 공고가 없어요.')).toBeVisible();
    expect(screen.queryByText('등록한 공고가 없어요.')).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: '공고 등록하기' })).not.toBeInTheDocument();
  });

  it('[JOB-01] Given URL status=OPEN&page=2, When 렌더, Then GET /api/jobs/mine에 status=OPEN, page=1이다', async () => {
    const sent: Sent[] = [];
    enter(myJobsApi({ sent }), '/my/jobs?status=OPEN&page=2');
    await row();

    const query = new URLSearchParams(sent[0]?.url.split('?')[1]);
    expect(query.get('status')).toBe('OPEN');
    expect(query.get('page')).toBe('1');
  });
});

describe('내 공고 /my/jobs 삭제·취소', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-01] Given deletable true, When [삭제] 클릭과 단순 확인, Then DELETE /api/jobs/{id} 뒤 토스트와 목록 새로고침이다. false면 [삭제]가 없다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      myJobsApi({
        jobs: [JOB_DELETABLE, { ...OTHER, deletable: false }],
      }),
    );
    const cells = within(await row());
    const other = within(await row(OTHER.title));
    const otherMenu = await openMore(user, other);
    expect(within(otherMenu).queryByRole('menuitem', { name: '삭제' })).not.toBeInTheDocument();
    await user.keyboard('{Escape}');

    await choose(user, cells, '삭제');
    const dialog = within(screen.getByRole('alertdialog', { name: '공고를 삭제할까요?' }));
    await user.click(dialog.getByRole('button', { name: '삭제' }));

    expect(await screen.findByText('공고를 삭제했어요')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('DELETE /api/jobs/101');
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
  });

  it('(ID 없음) Given 삭제 확인 창, When 렌더, Then 설명 "삭제한 공고는 되돌릴 수 없어요."가 보인다', async () => {
    const user = userEvent.setup();
    enter(myJobsApi({ jobs: [JOB_DELETABLE] }));

    await choose(user, within(await row()), '삭제');

    expect(
      screen.getByRole('alertdialog', { name: '공고를 삭제할까요?' }),
    ).toHaveAccessibleDescription('삭제한 공고는 되돌릴 수 없어요.');
  });

  it('[JOB-05] Given [취소], When 사유 없이 확인, Then 요청하지 않고 필수 문구다. 사유가 PRD 6절 처리 사유 길이 밖이면 5절 reason 문구다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(myJobsApi());
    const cells = within(await row());

    await choose(user, cells, '취소');
    const dialog = within(screen.getByRole('dialog', { name: '공고를 취소할까요?' }));
    await user.click(dialog.getByRole('button', { name: '공고 취소' }));

    expect(dialog.getByText(REQUIRED)).toBeVisible();

    await user.type(dialog.getByLabelText('취소 사유'), '가');
    await user.click(dialog.getByRole('button', { name: '공고 취소' }));

    expect(dialog.getByText(REASON_MESSAGE)).toBeVisible();
    expect(requestsOf(fetchMock)).not.toContain('POST /api/jobs/101/cancel');
  });

  it('[JOB-05] Given 모든 요청이 네트워크 오류, When 사유를 넣고 확인, Then 목록이 [다시 시도]로 바뀌어도 모달과 입력한 사유가 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = myJobsApi();
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    const cells = within(await row());

    await choose(user, cells, '취소');
    const dialog = within(screen.getByRole('dialog', { name: '공고를 취소할까요?' }));
    await user.type(dialog.getByLabelText('취소 사유'), '일정이 바뀌었어요');
    offline = true;
    await user.click(dialog.getByRole('button', { name: '공고 취소' }));

    expect(
      await screen.findByRole('button', { name: '다시 시도' }, { timeout: 4000 }),
    ).toBeVisible();
    expect(screen.getByRole('dialog', { name: '공고를 취소할까요?' })).toBeVisible();
    expect(screen.getByLabelText('취소 사유')).toHaveValue('일정이 바뀌었어요');
  });

  it('[JOB-05] Given [취소] 모달, When 렌더, Then 지원 건과 남은 근무가 함께 취소된다는 안내가 보인다', async () => {
    const user = userEvent.setup();
    enter(myJobsApi());
    const cells = within(await row());

    await choose(user, cells, '취소');

    const dialog = screen.getByRole('dialog', { name: '공고를 취소할까요?' });
    expect(
      within(dialog).getByText('공고를 취소하면 지원 건과 남은 근무가 함께 취소돼요.'),
    ).toBeVisible();
    expect(dialog).toHaveAccessibleDescription(
      '공고를 취소하면 지원 건과 남은 근무가 함께 취소돼요.',
    );
  });

  it('[JOB-05] Given 사유를 넣고 확인, When 성공, Then POST /api/jobs/{id}/cancel 본문에 reason이 있고 토스트 뒤 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(myJobsApi({ sent }));
    const cells = within(await row());

    await choose(user, cells, '취소');
    const dialog = within(screen.getByRole('dialog', { name: '공고를 취소할까요?' }));
    await user.type(dialog.getByLabelText('취소 사유'), '기상 악화로 취소합니다.');
    await user.click(dialog.getByRole('button', { name: '공고 취소' }));

    expect(await screen.findByText('공고를 취소했어요')).toBeVisible();
    expect(sent.find((request) => request.method === 'POST')?.body).toEqual({
      reason: '기상 악화로 취소합니다.',
    });
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
  });

  it.each([
    ['삭제', '공고를 삭제할까요?', '삭제'],
    ['취소', '공고를 취소할까요?', '공고 취소'],
  ])(
    '[JOB-05] Given %s가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 [jobs, mine]이 무효화된다',
    async (button, title, confirm) => {
      const user = userEvent.setup();
      const { fetchMock } = enter(
        myJobsApi({
          jobs: [JOB_DELETABLE],
          remove: failure(409, 'INVALID_STATE'),
          cancel: failure(409, 'INVALID_STATE'),
        }),
      );
      const cells = within(await row());

      await choose(user, cells, button);
      const dialog = within(
        screen.getByRole(button === '취소' ? 'dialog' : 'alertdialog', { name: title }),
      );
      if (button === '취소') {
        await user.type(dialog.getByLabelText('취소 사유'), '기상 악화로 취소합니다.');
      }
      await user.click(dialog.getByRole('button', { name: confirm }));

      expect(await screen.findByText(INVALID_STATE)).toBeVisible();
      await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    },
  );

  async function submitCancel(answer: Answer): Promise<{
    dialog: HTMLElement;
    fetchMock: Parameters<typeof requestsOf>[0];
  }> {
    const user = userEvent.setup();
    const { fetchMock } = enter(myJobsApi({ cancel: answer }));
    const cells = within(await row());
    await choose(user, cells, '취소');
    const dialog = screen.getByRole('dialog', { name: '공고를 취소할까요?' });
    await user.type(within(dialog).getByLabelText('취소 사유'), '기상 악화로 취소합니다.');
    await user.click(within(dialog).getByRole('button', { name: '공고 취소' }));
    return { dialog, fetchMock };
  }

  it('[JOB-05] Given [취소] 모달에서 확인, When 400 INVALID_INPUT(fieldErrors field reason), Then 모달이 열린 채 입력한 사유가 남고 사유 입력 아래에 서버 fieldErrors[].message가 보인다', async () => {
    const { dialog, fetchMock } = await submitCancel(
      failure(400, 'INVALID_INPUT', [{ field: 'reason', message: SERVER_REASON }]),
    );

    const reason = within(dialog).getByLabelText('취소 사유');
    await waitFor(() => expect(reason).toHaveAccessibleDescription(SERVER_REASON));
    expect(dialog).toBeInTheDocument();
    expect(reason).toHaveValue('기상 악화로 취소합니다.');
    expect(reason).toHaveFocus();
    expect(screen.queryByText(INVALID_INPUT)).not.toBeInTheDocument();
    expect(listRequests(fetchMock)).toBe(1);
  });

  it('[JOB-05] Given [취소] 모달에서 확인, When 400 INVALID_INPUT이고 fieldErrors가 비었음, Then 모달이 열린 채 상단 오류 박스에 "입력값을 확인해 주세요."가 보인다', async () => {
    const { dialog } = await submitCancel(failure(400, 'INVALID_INPUT'));

    expect(await within(dialog).findByRole('alert')).toHaveTextContent(INVALID_INPUT);
    expect(dialog).toBeInTheDocument();
    expect(within(dialog).getByLabelText('취소 사유')).toHaveValue('기상 악화로 취소합니다.');
    expect(screen.getAllByText(INVALID_INPUT)).toHaveLength(1);
  });
  it('(ID 없음) Given 내 공고 목록, When 상태 칩으로 다시 받는 중, Then 이전 행이 남고 aria-busy와 "불러오는 중이에요."가 보이며 도착하면 새 행으로 바뀐다', async () => {
    const user = userEvent.setup();
    let release: () => void = vi.fn();
    const base = myJobsApi();
    let calls = 0;
    enter((request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/jobs/mine')) {
        calls += 1;
        if (calls > 1) {
          return new Promise((resolve) => {
            release = () => resolve(json(200, page([OTHER])));
          });
        }
      }
      return base(request);
    });
    await row();

    await user.click(screen.getByRole('button', { name: '내림' }));

    expect(await screen.findByText('불러오는 중이에요.')).toBeVisible();
    expect(
      screen.getByRole('link', { name: JOB.title }).closest('[aria-busy="true"]'),
    ).not.toBeNull();
    release();
    expect(await screen.findByRole('link', { name: OTHER.title })).toBeVisible();
    expect(screen.queryByRole('link', { name: JOB.title })).not.toBeInTheDocument();
    expect(screen.queryByText('불러오는 중이에요.')).not.toBeInTheDocument();
  });
});

describe('내 공고 /my/jobs 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function item(title: string): Promise<HTMLElement> {
    const link = await screen.findByRole('link', { name: title });
    const li = link.closest('li');
    if (li === null) {
      throw new Error(`${title} 항목이 없습니다.`);
    }
    return li;
  }

  it('[JOB-01] Given 좁은 화면, When 내 공고를 그림, Then 표가 없고 "내 공고" 목록 항목에 값이 보인다', async () => {
    stubScreen(true);
    enter(myJobsApi());
    await screen.findByRole('list', { name: '내 공고' });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const cells = within(await item(JOB.title));
    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByText('모집중')).toBeVisible();
    expect(cells.getByText('일당 120,000원')).toBeVisible();
    expect(cells.getByText('12월 10일 ~ 12월 14일')).toBeVisible();
    expect(cells.getByText('남은 자리 2')).toBeVisible();
  });

  it('[JOB-03] Given 좁은 화면 HIDDEN 공고, When 항목을 그림, Then 내림 안내가 항목 아래에 보인다', async () => {
    stubScreen(true);
    enter(
      myJobsApi({
        jobs: [
          {
            ...JOB,
            status: 'HIDDEN',
            editable: false,
            deletable: false,
            hiddenReason: '부적절한 내용입니다.',
          },
        ],
      }),
    );
    await screen.findByRole('list', { name: '내 공고' });

    expect(within(await item(JOB.title)).getByText('내림')).toBeVisible();
    expect(screen.getByText('관리자가 내린 공고예요. 사유: 부적절한 내용입니다.')).toBeVisible();
  });

  it('[JOB-01] Given 좁은 화면 편집 가능한 공고, When 더보기 메뉴에서 [수정]을 고름, Then 편집 화면으로 이동한다', async () => {
    stubScreen(true);
    const user = userEvent.setup();
    const { visited } = enter(myJobsApi());
    await screen.findByRole('list', { name: '내 공고' });
    const cells = within(await item(JOB.title));

    const more = cells.getByRole('button', { name: '더보기' });
    await user.click(more);
    const menu = document.getElementById(more.getAttribute('aria-controls') ?? '');
    if (menu === null) {
      throw new Error('더보기 메뉴가 없습니다.');
    }
    await user.click(within(menu).getByRole('menuitem', { name: '수정' }));

    await waitFor(() => expect(visited).toContain('/jobs/101/edit'));
  });

  it('[JOB-01] Given 좁은 화면 처리할 수 없는 완료 공고, When 항목을 그림, Then 버튼이 없다', async () => {
    stubScreen(true);
    enter(
      myJobsApi({
        jobs: [{ ...JOB, status: 'COMPLETED', editable: false, deletable: false }],
      }),
    );
    await screen.findByRole('list', { name: '내 공고' });

    expect(within(await item(JOB.title)).queryByRole('button')).not.toBeInTheDocument();
  });

  it('[JOB-01] Given 넓은 화면, When 내 공고를 그림, Then 좁은 화면과 같은 목록이다', async () => {
    stubScreen(false);
    enter(myJobsApi());
    await row();

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.getByRole('list', { name: '내 공고' })).toBeVisible();
  });
});

describe('내 공고 /my/jobs 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-01] Given 받은 공고 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(myJobsApi());
    await row();

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row()).toBeVisible();
  });
});
