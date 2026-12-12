import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  dailyWage: 120000,
};

const APPLIED = {
  id: 30,
  status: 'APPLIED',
  canceledBy: null,
  appliedAt: '2099-12-02T10:15:00+09:00',
  job: JOB,
  poster: { id: 7, name: '김농부', phone: null },
  applicant: null,
  reviewable: false,
  myReviewWritten: false,
};

const ACCEPTED = {
  ...APPLIED,
  id: 31,
  status: 'ACCEPTED',
  job: { ...JOB, id: 102, title: '배 수확 일손' },
  poster: { id: 8, name: '박과수', phone: '010-0000-0008' },
};

const INVALID_STATE = '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.';

type Sent = { method: string; url: string; body: unknown };

const SCHEDULES = [
  {
    id: 501,
    applicationId: 31,
    workDate: '2099-12-10',
    attendance: 'ATTENDED',
    checkedBy: 'POSTER',
    checkedAt: '2099-12-10T18:00:00+09:00',
    noShowFrom: '2099-12-10T09:00:00+09:00',
  },
  {
    id: 502,
    applicationId: 31,
    workDate: '2099-12-12',
    attendance: 'NO_SHOW',
    checkedBy: 'SYSTEM',
    checkedAt: '2099-12-15T00:00:00+09:00',
    noShowFrom: '2099-12-12T09:00:00+09:00',
  },
  {
    id: 503,
    applicationId: 31,
    workDate: '2099-12-14',
    attendance: 'PENDING',
    checkedBy: null,
    checkedAt: null,
    noShowFrom: '2099-12-14T09:00:00+09:00',
  },
];

function page(content: readonly unknown[]) {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function myApi({
  items = [APPLIED, ACCEPTED],
  cancel = () => json(200, { ...APPLIED, status: 'CANCELED' }),
  listAfterCancel,
  sent = [],
}: {
  items?: readonly unknown[];
  cancel?: () => Response;
  listAfterCancel?: unknown;
  sent?: Sent[];
} = {}): ApiHandler {
  let canceled = false;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url.startsWith('/api/applications/mine?')) {
      sent.push(request);
      return Promise.resolve(
        json(200, canceled && listAfterCancel !== undefined ? listAfterCancel : page(items)),
      );
    }
    if (method === 'GET' && url === '/api/applications/31/schedules') {
      sent.push(request);
      return Promise.resolve(json(200, SCHEDULES));
    }
    if (method === 'POST' && url === '/api/applications/30/cancel') {
      sent.push(request);
      canceled = true;
      return Promise.resolve(cancel());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/applications') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

async function row(title: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  const tableRow = link.closest('tr');
  if (tableRow === null) {
    throw new Error(`${title} 행이 없습니다.`);
  }
  return tableRow;
}

function itemOf(cell: HTMLElement): HTMLElement {
  const item = cell.closest('li');
  if (item === null) {
    throw new Error(`${cell.textContent} 항목이 없습니다.`);
  }
  return item;
}

describe('내 지원 /my/applications 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given ApplicationItem 목록, When 렌더, Then 4.11 행 필드가 보인다', async () => {
    enter(myApi());
    const cells = within(await row(JOB.title));

    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByText('김농부')).toBeVisible();
    expect(cells.getByText('2099-12-10~2099-12-14')).toBeVisible();
    expect(cells.getByText('120,000원')).toBeVisible();
    expect(cells.getByText('신청')).toBeVisible();
    expect(cells.getByText('2099-12-02 10:15')).toBeVisible();
  });

  it('[APP-01] Given status REJECTED, When 렌더, Then rejectReason이 보인다', async () => {
    enter(myApi({ items: [{ ...APPLIED, status: 'REJECTED', rejectReason: '인원이 찼습니다.' }] }));
    const cells = within(await row(JOB.title));

    expect(cells.getByText('거절')).toBeVisible();
    expect(cells.getByText('인원이 찼습니다.')).toBeVisible();
  });

  it.each([
    ['APPLICANT', '본인'],
    ['POSTER', '구인자'],
    ['SYSTEM', '자동'],
  ])(
    '[APP-01] Given status CANCELED이고 canceledBy가 %s, When 렌더, Then "%s" 글자와 cancelReason이 보인다',
    async (canceledBy, label) => {
      enter(
        myApi({
          items: [
            { ...APPLIED, status: 'CANCELED', canceledBy, cancelReason: '일정이 바뀌었습니다.' },
          ],
        }),
      );
      const cells = within(await row(JOB.title));

      expect(cells.getByText(new RegExp(label))).toBeVisible();
      expect(cells.getByText(/일정이 바뀌었습니다\./)).toBeVisible();
    },
  );

  it('[APP-01] Given reviewable true, When 렌더, Then [평가] 링크다. myReviewWritten true면 "평가 완료"다', async () => {
    enter(
      myApi({
        items: [
          { ...ACCEPTED, status: 'COMPLETED', reviewable: true },
          { ...APPLIED, status: 'COMPLETED', myReviewWritten: true },
        ],
      }),
    );
    const reviewable = within(await row('배 수확 일손'));
    const written = within(await row(JOB.title));

    expect(reviewable.getByRole('link', { name: '평가' })).toHaveAttribute(
      'href',
      '/applications/31/review',
    );
    expect(written.getByText('평가 완료')).toBeVisible();
    expect(written.queryByRole('link', { name: '평가' })).not.toBeInTheDocument();
  });

  it('[APP-01] Given 0건, When 렌더, Then "지원한 공고가 없습니다. 공고를 찾아 지원해 보세요."와 /jobs 링크다', async () => {
    enter(myApi({ items: [] }));

    expect(
      await screen.findByText('지원한 공고가 없습니다. 공고를 찾아 지원해 보세요.'),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: '공고 찾기' })).toHaveAttribute('href', '/jobs');
  });

  it('[APP-01] Given 상태 필터를 건 0건, When 렌더, Then "조건에 맞는 지원이 없습니다."이고 링크가 없다', async () => {
    enter(myApi({ items: [] }), '/my/applications?status=ACCEPTED');

    expect(await screen.findByText('조건에 맞는 지원이 없습니다.')).toBeVisible();
    expect(screen.queryByRole('link', { name: '공고 찾기' })).not.toBeInTheDocument();
  });

  it('[APP-01] Given URL status=ACCEPTED&page=2, When 렌더, Then GET /api/applications/mine에 status=ACCEPTED, page=1이다', async () => {
    const sent: Sent[] = [];
    enter(myApi({ sent }), '/my/applications?status=ACCEPTED&page=2');
    await row(JOB.title);

    const query = new URLSearchParams(sent[0]?.url.split('?')[1]);
    expect(query.get('status')).toBe('ACCEPTED');
    expect(query.get('page')).toBe('1');
  });
});

describe('내 지원 /my/applications 구인자 연락처', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-06] Given poster.phone이 있는 행, When 렌더, Then poster.name 옆에 그 번호가 tel: 링크로 보인다', async () => {
    enter(myApi());
    const cells = within(await row('배 수확 일손'));

    expect(cells.getByRole('link', { name: '010-0000-0008' })).toHaveAttribute(
      'href',
      'tel:010-0000-0008',
    );
  });

  it('[APP-06] Given status ACCEPTED이고 poster.phone이 null, When 렌더, Then "연락처 미등록"이다', async () => {
    enter(myApi({ items: [{ ...ACCEPTED, poster: { id: 8, name: '박과수', phone: null } }] }));
    const cells = within(await row('배 수확 일손'));

    expect(cells.getByText('연락처 미등록')).toBeVisible();
  });

  it('[APP-06] Given status APPLIED, REJECTED이고 phone이 null, When 렌더, Then 연락처 자리에 아무것도 보이지 않는다', async () => {
    enter(
      myApi({
        items: [
          APPLIED,
          { ...APPLIED, id: 32, status: 'REJECTED', job: { ...JOB, title: '배 공고' } },
        ],
      }),
    );
    const first = within(await row(JOB.title));
    const second = within(await row('배 공고'));

    expect(first.queryByText(/연락처/)).not.toBeInTheDocument();
    expect(second.queryByText(/연락처/)).not.toBeInTheDocument();
    expect(first.queryByRole('link', { name: /^tel|\d{3}-/ })).not.toBeInTheDocument();
  });
});

describe('내 지원 /my/applications 취소', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given [취소], When 단순 확인 모달에서 확인, Then POST /api/applications/{id}/cancel 뒤 토스트 "지원을 취소했습니다."와 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(myApi({ sent }));
    const cells = within(await row(JOB.title));

    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = within(screen.getByRole('dialog'));
    expect(dialog.getByRole('heading', { name: '지원을 취소할까요?' })).toBeVisible();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
    await user.click(dialog.getByRole('button', { name: '지원 취소' }));

    expect(await screen.findByText('지원을 취소했습니다.')).toBeVisible();
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((request) =>
          request.startsWith('GET /api/applications/mine?'),
        ),
      ).toHaveLength(2),
    );
    expect(sent.find((request) => request.method === 'POST')?.url).toBe(
      '/api/applications/30/cancel',
    );
  });

  it('[APP-01] Given 마지막 페이지의 마지막 행, When 취소해 페이지가 비면(totalElements > 0), Then 표를 감추고 페이지 이동만 보인다', async () => {
    const user = userEvent.setup();
    enter(
      myApi({
        items: [APPLIED],
        listAfterCancel: { content: [], page: 1, size: 20, totalElements: 20, totalPages: 1 },
      }),
    );
    const cells = within(await row(JOB.title));

    await user.click(cells.getByRole('button', { name: '취소' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '지원 취소' }));

    expect(await screen.findByText('지원을 취소했습니다.')).toBeVisible();
    await waitFor(() => expect(screen.queryByRole('table')).not.toBeInTheDocument());
    expect(screen.getByRole('navigation')).toBeVisible();
  });

  it('[APP-01] Given status ACCEPTED 행의 [취소], When 클릭, Then 모달 안내에 "수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없습니다."가 보인다', async () => {
    const user = userEvent.setup();
    enter(myApi());
    const cells = within(await row('배 수확 일손'));

    await user.click(cells.getByRole('button', { name: '취소' }));

    expect(
      within(screen.getByRole('dialog')).getByText(
        /수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없습니다\./,
      ),
    ).toBeVisible();
  });

  it('[APP-01] Given 취소가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 목록을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      myApi({
        cancel: () => json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
      }),
    );
    const cells = within(await row(JOB.title));

    await user.click(cells.getByRole('button', { name: '취소' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '지원 취소' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((request) =>
          request.startsWith('GET /api/applications/mine?'),
        ),
      ).toHaveLength(2),
    );
  });
});

describe('내 지원 /my/applications 근무일 펼치기', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given status ACCEPTED 행, When 펼치기, Then GET /api/applications/{id}/schedules를 부르고 근무일과 attendance 배지와 "자동 처리"가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(myApi());
    const cells = within(await row('배 수확 일손'));
    expect(requestsOf(fetchMock)).not.toContain('GET /api/applications/31/schedules');

    await user.click(cells.getByRole('button', { name: '근무일' }));

    const list = within(await screen.findByRole('list', { name: '근무일' }));
    expect(requestsOf(fetchMock)).toContain('GET /api/applications/31/schedules');
    expect(list.getAllByRole('listitem')).toHaveLength(3);
    const attended = within(itemOf(list.getByText('2099-12-10')));
    const autoNoShow = within(itemOf(list.getByText('2099-12-12')));
    const pending = within(itemOf(list.getByText('2099-12-14')));
    expect(attended.getByText('출근')).toBeVisible();
    expect(autoNoShow.getByText('노쇼')).toBeVisible();
    expect(autoNoShow.getByText('자동 처리')).toBeVisible();
    expect(pending.getByText('미처리')).toBeVisible();
  });

  it.each(['APPLIED', 'REJECTED', 'CANCELED'])(
    '[APP-04] Given status %s 행, When 렌더, Then 펼치기가 없고 schedules를 부르지 않는다',
    async (status) => {
      const { fetchMock } = enter(myApi({ items: [{ ...APPLIED, status }] }));
      const cells = within(await row(JOB.title));

      expect(cells.queryByRole('button', { name: '근무일' })).not.toBeInTheDocument();
      expect(requestsOf(fetchMock).some((request) => request.includes('/schedules'))).toBe(false);
    },
  );
});
