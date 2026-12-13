import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { REPORT_CONTENT, withReportApi, type SentReport } from '../../testing/reports';
import { json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';

const MY_ID = 1;

const DETAIL = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'APPLE',
  cropName: '사과',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  workDayCount: 3,
  dailyWage: 120000,
  headcount: 5,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: MY_ID,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: null,
  createdAt: '2099-12-01T09:40:00+09:00',
  editable: null,
  deletable: null,
  address: '경북 영주시 풍기읍 사과로 1',
  startTime: '08:00',
  endTime: '17:00',
  description: null,
  workDates: ['2099-12-10', '2099-12-12', '2099-12-14'],
  files: [],
  poster: { id: MY_ID, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  rejectReason: null,
  cancelReason: null,
  myApplication: null,
  hasActiveApplications: true,
};

const JOB_REF = {
  id: 101,
  title: DETAIL.title,
  status: 'OPEN',
  firstWorkDate: DETAIL.firstWorkDate,
  lastWorkDate: DETAIL.lastWorkDate,
  dailyWage: DETAIL.dailyWage,
};

const APPLIED = {
  id: 30,
  status: 'APPLIED',
  canceledBy: null,
  appliedAt: '2099-12-02T10:15:00+09:00',
  job: JOB_REF,
  poster: null,
  applicant: {
    id: 21,
    name: '이영희',
    phone: null,
    gradeCode: 'GOOD',
    avgRating: 4.7,
    completedCount: 15,
    noShowCount90d: 0,
  },
  reviewable: false,
  myReviewWritten: false,
};

const ACCEPTED = {
  ...APPLIED,
  id: 31,
  status: 'ACCEPTED',
  appliedAt: '2099-12-03T08:05:00+09:00',
  applicant: {
    id: 22,
    name: '최민수',
    phone: '010-0000-0005',
    gradeCode: 'NORMAL',
    avgRating: null,
    completedCount: 5,
    noShowCount90d: 1,
  },
};

const MESSAGES = {
  HEADCOUNT_FULL: '모집 인원이 마감되었습니다.',
  SCHEDULE_CONFLICT: '이미 수락된 다른 근무와 날짜가 겹칩니다.',
  INVALID_STATE: '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.',
  CONFLICT_RETRY: '다른 요청과 겹쳐 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.',
  NOT_FOUND: '요청하신 내용을 찾을 수 없습니다.',
} as const;

const REASON_MESSAGE = '사유는 2~500자로 입력하세요.';
const SERVER_REASON = '서버가 거절한 사유입니다.';
const INVALID_INPUT = '입력값을 확인해 주세요.';
const CONTACT_NOTICE = '수락한 작업자의 연락처는 정산이 끝날 때까지 보입니다.';

type Answer = () => Response;
type Sent = { method: string; url: string; body: unknown };

function page(content: readonly unknown[]) {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function failure(status: number, code: string, fieldErrors: readonly unknown[] = []): Answer {
  return () => json(status, { code, message: '', fieldErrors });
}

function applicantsApi({
  detail = DETAIL,
  applicants = [APPLIED, ACCEPTED],
  accept = () => json(200, { ...APPLIED, status: 'ACCEPTED' }),
  reject = () => json(200, { ...APPLIED, status: 'REJECTED' }),
  cancel = () => json(200, { ...ACCEPTED, status: 'CANCELED' }),
  sent = [],
}: {
  detail?: unknown;
  applicants?: readonly unknown[];
  accept?: Answer;
  reject?: Answer;
  cancel?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(json(200, detail));
    }
    if (method === 'GET' && url.startsWith('/api/jobs/101/applications?')) {
      sent.push(request);
      return Promise.resolve(json(200, page(applicants)));
    }
    if (method === 'POST' && url === '/api/applications/30/accept') {
      sent.push(request);
      return Promise.resolve(accept());
    }
    if (method === 'POST' && url === '/api/applications/30/reject') {
      sent.push(request);
      return Promise.resolve(reject());
    }
    if (method === 'POST' && url === '/api/applications/31/cancel') {
      sent.push(request);
      return Promise.resolve(cancel());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/jobs/101/applicants') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

type FetchMock = Parameters<typeof requestsOf>[0];

function count(fetchMock: FetchMock, matches: (request: string) => boolean): number {
  return requestsOf(fetchMock).filter(matches).length;
}

function listRequests(fetchMock: FetchMock): number {
  return count(fetchMock, (request) => request.startsWith('GET /api/jobs/101/applications?'));
}

function detailRequests(fetchMock: FetchMock): number {
  return count(fetchMock, (request) => request === 'GET /api/jobs/101');
}

async function row(name: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name });
  const tableRow = link.closest('tr');
  if (tableRow === null) {
    throw new Error(`${name} 행이 없습니다.`);
  }
  return tableRow;
}

async function confirmAccept(): Promise<void> {
  const user = userEvent.setup();
  const cells = within(await row('이영희'));
  await user.click(cells.getByRole('button', { name: '수락' }));
  const dialog = within(screen.getByRole('alertdialog'));
  await user.click(dialog.getByRole('button', { name: '수락' }));
}

describe('지원자 관리 /my/jobs/:id/applicants 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-02] Given JobDetail, When 렌더, Then 상단에 title, status 배지, "수락 {headcount - remainingHeadcount} / 모집 {headcount}명"이 보인다', async () => {
    enter(applicantsApi());

    const heading = await screen.findByRole('heading', { name: DETAIL.title });
    const top = within(screen.getByRole('region', { name: '공고 요약' }));

    expect(heading).toBeVisible();
    expect(top.getByText('모집중')).toBeVisible();
    expect(top.getByText('수락 3 / 모집 5명')).toBeVisible();
  });

  it('[APP-02] Given poster.id가 내 id가 아님, When 렌더, Then 권한 없음 화면이다', async () => {
    const { fetchMock } = enter(
      applicantsApi({ detail: { ...DETAIL, posterId: 12, poster: { ...DETAIL.poster, id: 12 } } }),
    );

    expect(await screen.findByRole('heading', { name: '접근 권한이 없습니다.' })).toBeVisible();
    expect(listRequests(fetchMock)).toBe(0);
  });

  it('[GRD-07] Given ApplicationItem 목록, When 렌더, Then 행에 applicant.name(/members/:id 링크), gradeCode 배지, avgRating, completedCount, noShowCount90d, status 배지, appliedAt이 보인다', async () => {
    enter(applicantsApi());
    const cells = within(await row('이영희'));

    expect(cells.getByRole('link', { name: '이영희' })).toHaveAttribute('href', '/members/21');
    expect(cells.getByText('우수')).toBeVisible();
    expect(cells.getByText('4.7')).toBeVisible();
    expect(cells.getByText('15')).toBeVisible();
    expect(cells.getByText('0')).toBeVisible();
    expect(cells.getByText('신청')).toBeVisible();
    expect(cells.getByText('2099-12-02 10:15')).toBeVisible();
  });

  it('[GRD-07] Given applicant.avgRating null, When 렌더, Then 평점 칸이 "-"다', async () => {
    enter(applicantsApi());
    const cells = within(await row('최민수'));
    const rating = cells.getAllByRole('cell')[2];

    expect(rating).toHaveTextContent(/^-$/);
  });

  it('[APP-02] Given status ACCEPTED 행, When 렌더, Then [출근 체크]는 /my/applications/:id/attendance 링크다', async () => {
    enter(applicantsApi());
    const cells = within(await row('최민수'));

    expect(cells.getByRole('link', { name: '출근 체크' })).toHaveAttribute(
      'href',
      '/my/applications/31/attendance',
    );
  });

  it('[APP-02] Given reviewable true, When 렌더, Then [평가] 링크다. myReviewWritten true면 "평가 완료" 글자다', async () => {
    enter(
      applicantsApi({
        applicants: [
          { ...ACCEPTED, status: 'COMPLETED', reviewable: true },
          {
            ...APPLIED,
            id: 32,
            status: 'COMPLETED',
            applicant: { ...APPLIED.applicant, id: 23, name: '정수진' },
            myReviewWritten: true,
          },
        ],
      }),
    );
    const reviewable = within(await row('최민수'));
    const written = within(await row('정수진'));

    expect(reviewable.getByRole('link', { name: '평가' })).toHaveAttribute(
      'href',
      '/applications/31/review',
    );
    expect(written.getByText('평가 완료')).toBeVisible();
    expect(written.queryByRole('link', { name: '평가' })).not.toBeInTheDocument();
  });

  it('[APP-02] Given 지원자 0명, When 렌더, Then "아직 지원자가 없습니다."다', async () => {
    enter(applicantsApi({ applicants: [] }));

    expect(await screen.findByText('아직 지원자가 없습니다.')).toBeVisible();
  });

  it('[APP-02] Given URL status=REJECTED이고 0명, When 렌더, Then "조건에 맞는 지원자가 없습니다."다', async () => {
    enter(applicantsApi({ applicants: [] }), '/my/jobs/101/applicants?status=REJECTED');

    expect(await screen.findByText('조건에 맞는 지원자가 없습니다.')).toBeVisible();
    expect(screen.queryByText('아직 지원자가 없습니다.')).not.toBeInTheDocument();
  });

  it('[APP-02] Given URL status=APPLIED, When 렌더, Then GET /api/jobs/{id}/applications에 status=APPLIED를 보낸다', async () => {
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }), '/my/jobs/101/applicants?status=APPLIED');
    await row('이영희');

    const query = new URLSearchParams(sent[0]?.url.split('?')[1]);
    expect(query.get('status')).toBe('APPLIED');
    expect(query.get('page')).toBe('0');
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 연락처', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-06] Given applicant.phone이 있는 행, When 렌더, Then 연락처 칸에 그 번호가 tel: 링크로 보인다', async () => {
    enter(applicantsApi());
    const cells = within(await row('최민수'));

    expect(cells.getByRole('link', { name: '010-0000-0005' })).toHaveAttribute(
      'href',
      'tel:010-0000-0005',
    );
  });

  it('[APP-06] Given 지원자 목록, When 렌더, Then 표 아래에 4.9의 연락처 안내 문구가 보인다', async () => {
    enter(applicantsApi());
    await row('이영희');

    expect(screen.getByText(CONTACT_NOTICE)).toBeVisible();
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 수락', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-02] Given [수락], When 클릭, Then 확인 모달에 "{applicant.name}님을 수락합니다. {workDates} 근무가 확정됩니다."가 보이고 확인해야 POST /api/applications/{id}/accept를 보낸다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(applicantsApi());
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '수락' }));
    const dialog = screen.getByRole('alertdialog');

    expect(dialog).toHaveAccessibleDescription(
      '이영희님을 수락합니다. 2099-12-10, 2099-12-12, 2099-12-14 근무가 확정됩니다.',
    );
    expect(requestsOf(fetchMock)).not.toContain('POST /api/applications/30/accept');

    await user.click(within(dialog).getByRole('button', { name: '수락' }));

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('POST /api/applications/30/accept'),
    );
  });

  it('[APP-02] Given 수락 성공, When 확인, Then 토스트 "수락했습니다." 뒤 지원자 목록과 상단 JobDetail이 새로고침된다', async () => {
    const { fetchMock } = enter(applicantsApi());

    await confirmAccept();

    expect(await screen.findByText('수락했습니다.')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBe(2);
  });

  it.each(['HEADCOUNT_FULL', 'INVALID_STATE'] as const)(
    '[APP-02] Given 수락이 409 %s, When 확인, Then 3절 문구 토스트 뒤 목록과 상단이 새로고침된다',
    async (code) => {
      const { fetchMock } = enter(applicantsApi({ accept: failure(409, code) }));

      await confirmAccept();

      expect(await screen.findByText(MESSAGES[code])).toBeVisible();
      await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
      expect(detailRequests(fetchMock)).toBe(2);
    },
  );

  it('[APP-03] Given 수락이 409 SCHEDULE_CONFLICT, When 확인, Then 3절 SCHEDULE_CONFLICT 문구 토스트가 그 작업자의 일정 중복으로 보인다', async () => {
    enter(applicantsApi({ accept: failure(409, 'SCHEDULE_CONFLICT') }));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.SCHEDULE_CONFLICT)).toBeVisible();
  });

  it('[APP-02] Given 수락이 409 CONFLICT_RETRY, When 확인, Then 3절 CONFLICT_RETRY 문구 토스트 뒤 새로고침되고 자동으로 다시 보내지 않는다 (accept 요청 1회)', async () => {
    const { fetchMock } = enter(applicantsApi({ accept: failure(409, 'CONFLICT_RETRY') }));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.CONFLICT_RETRY)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(count(fetchMock, (request) => request === 'POST /api/applications/30/accept')).toBe(1);
  });

  it('[APP-02] Given 수락이 404 NOT_FOUND, When 확인, Then 3절 토스트 뒤 목록이 새로고침된다', async () => {
    const { fetchMock } = enter(applicantsApi({ accept: failure(404, 'NOT_FOUND') }));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.NOT_FOUND)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 거절·취소', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function openReject(): Promise<HTMLElement> {
    const user = userEvent.setup();
    const cells = within(await row('이영희'));
    await user.click(cells.getByRole('button', { name: '거절' }));
    return screen.getByRole('dialog', { name: '지원을 거절할까요?' });
  }

  it('[APP-02] Given [거절], When 사유 없이 확인, Then POST /api/applications/{id}/reject 본문에 reason이 없다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }));
    const dialog = within(await openReject());

    await user.click(dialog.getByRole('button', { name: '거절' }));

    await screen.findByText('거절했습니다.');
    const reject = sent.find((request) => request.url.endsWith('/reject'));
    expect(reject?.body).toBeUndefined();
  });

  it('[APP-02] Given [거절], When 사유를 넣고 확인, Then 본문에 reason이 담기고 길이가 PRD 6절 밖이면 요청하지 않고 5절 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }));
    const dialog = within(await openReject());
    const reason = dialog.getByLabelText('거절 사유 (선택)');

    await user.type(reason, '가');
    await user.click(dialog.getByRole('button', { name: '거절' }));

    expect(dialog.getByText(REASON_MESSAGE)).toBeVisible();
    expect(sent.some((request) => request.url.endsWith('/reject'))).toBe(false);

    await user.type(reason, '나다');
    await user.click(dialog.getByRole('button', { name: '거절' }));

    await screen.findByText('거절했습니다.');
    const reject = sent.find((request) => request.url.endsWith('/reject'));
    expect(reject?.body).toEqual({ reason: '가나다' });
  });

  it('[APP-02] Given 거절 성공, When 확인, Then 토스트 "거절했습니다." 뒤 목록과 상단 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(applicantsApi());
    const dialog = within(await openReject());

    await user.click(dialog.getByRole('button', { name: '거절' }));

    expect(await screen.findByText('거절했습니다.')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBe(2);
  });

  it('[APP-02] Given ACCEPTED [취소], When 사유 선택 모달에서 확인, Then POST /api/applications/{id}/cancel 뒤 토스트와 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(applicantsApi());
    const cells = within(await row('최민수'));

    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = within(screen.getByRole('dialog', { name: '수락을 취소할까요?' }));
    expect(dialog.getByLabelText('취소 사유 (선택)')).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '수락 취소' }));

    expect(await screen.findByText('지원을 취소했습니다.')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('POST /api/applications/31/cancel');
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBe(2);
  });

  it('[APP-02] Given [거절] 모달에서 사유를 넣고 확인, When 400 INVALID_INPUT(fieldErrors field reason), Then 모달이 열린 채 사유가 남고 입력 아래에 서버 메시지가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      applicantsApi({
        reject: failure(400, 'INVALID_INPUT', [{ field: 'reason', message: SERVER_REASON }]),
      }),
    );
    const dialog = await openReject();
    const reason = within(dialog).getByLabelText('거절 사유 (선택)');

    await user.type(reason, '일정이 맞지 않습니다.');
    await user.click(within(dialog).getByRole('button', { name: '거절' }));

    await waitFor(() => expect(reason).toHaveAccessibleDescription(SERVER_REASON));
    expect(dialog).toBeInTheDocument();
    expect(reason).toHaveValue('일정이 맞지 않습니다.');
    expect(reason).toHaveFocus();
    expect(screen.queryByText(INVALID_INPUT)).not.toBeInTheDocument();
    expect(listRequests(fetchMock)).toBe(1);
  });

  it('[APP-02] Given ACCEPTED [취소] 모달에서 사유를 넣고 확인, When 400 INVALID_INPUT이고 fieldErrors가 비었음, Then 모달이 열린 채 상단 오류 박스에 "입력값을 확인해 주세요."가 보인다', async () => {
    const user = userEvent.setup();
    enter(applicantsApi({ cancel: failure(400, 'INVALID_INPUT') }));
    const cells = within(await row('최민수'));
    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = screen.getByRole('dialog', { name: '수락을 취소할까요?' });
    const reason = within(dialog).getByLabelText('취소 사유 (선택)');

    await user.type(reason, '작업자가 요청했습니다.');
    await user.click(within(dialog).getByRole('button', { name: '수락 취소' }));

    expect(await within(dialog).findByRole('alert')).toHaveTextContent(INVALID_INPUT);
    expect(dialog).toBeInTheDocument();
    expect(reason).toHaveValue('작업자가 요청했습니다.');
    expect(screen.getAllByText(INVALID_INPUT)).toHaveLength(1);
  });
});

function stubLayout(layout: {
  innerHeight: number;
  trigger: { top: number; bottom: number };
  menuHeight: number;
}) {
  vi.stubGlobal('innerHeight', layout.innerHeight);
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement,
  ) {
    const box =
      this.getAttribute('role') === 'menu'
        ? { top: 0, bottom: layout.menuHeight, height: layout.menuHeight }
        : { ...layout.trigger, height: layout.trigger.bottom - layout.trigger.top };
    return { x: 0, y: box.top, left: 0, right: 100, width: 100, toJSON: () => ({}), ...box };
  });
}

describe('지원자 관리 /my/jobs/:id/applicants 신고', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('[RPT-01] Given 지원자 관리 행 메뉴, When 제출, Then 본문에 targetId=applicant.id, applicationId=지원 id, jobPostId=job.id가 있다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(withReportApi(applicantsApi(), sent));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));
    await user.click(screen.getByRole('menuitem', { name: '신고하기' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.selectOptions(await dialog.findByRole('combobox', { name: '사유 유형' }), 'NO_SHOW');
    await user.type(dialog.getByLabelText('신고 내용'), REPORT_CONTENT);
    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      targetId: 21,
      applicationId: 30,
      jobPostId: 101,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });

  it('[RPT-01] Given 행의 [더보기], When 확인, Then aria-haspopup="menu"이고 열기 전에는 메뉴와 [신고하기]가 없다', async () => {
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    expect(cells.getByRole('button', { name: '더보기' })).toHaveAttribute('aria-haspopup', 'menu');
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(screen.queryByRole('menuitem', { name: '신고하기' })).not.toBeInTheDocument();
  });

  it('[RPT-01] Given 행 메뉴가 열림, When [신고하기] 항목 선택, Then 메뉴가 닫히고 신고 모달이 열린다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));
    expect(screen.getByRole('menu')).toBeVisible();
    await user.click(screen.getByRole('menuitem', { name: '신고하기' }));

    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(screen.getByRole('dialog')).toBeVisible();
  });

  it('[RPT-01] Given 행 메뉴가 열림, When Esc, Then 메뉴가 닫히고 트리거에 포커스가 돌아온다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));
    const trigger = cells.getByRole('button', { name: '더보기' });

    await user.click(trigger);
    await user.keyboard('{Escape}');

    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(trigger).toHaveFocus();
  });

  it('[RPT-01] Given 행 메뉴가 열림, When 포커스가 body에 있을 때 Esc, Then 메뉴가 닫힌다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));
    screen.getByRole('menuitem', { name: '신고하기' }).blur();
    expect(document.body).toHaveFocus();
    await user.keyboard('{Escape}');

    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  });

  it('[RPT-01] Given 행 메뉴가 열림, When 메뉴 밖을 클릭, Then 메뉴가 닫힌다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));
    await user.click(document.body);

    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  });

  it('[RPT-01] Given 트리거 아래 창 공간이 메뉴 높이 + 8px보다 작음, When 행 메뉴를 열면, Then 메뉴가 트리거 위 8px(bottom)에 잡힌다', async () => {
    const user = userEvent.setup();
    stubLayout({ innerHeight: 900, trigger: { top: 856, bottom: 896 }, menuHeight: 44 });
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));

    const menu = screen.getByRole('menu');
    expect(menu.style.bottom).toBe('52px');
    expect(menu.style.top).toBe('');
  });

  it('[RPT-01] Given 트리거 아래 창 공간이 메뉴 높이 + 8px 이상, When 행 메뉴를 열면, Then 메뉴가 트리거 아래 8px(top)에 잡힌다', async () => {
    const user = userEvent.setup();
    stubLayout({ innerHeight: 900, trigger: { top: 100, bottom: 140 }, menuHeight: 44 });
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));

    const menu = screen.getByRole('menu');
    expect(menu.style.top).toBe('148px');
    expect(menu.style.bottom).toBe('');
  });

  it('[RPT-01] Given 행 메뉴가 열림, When 다른 행의 [더보기]를 클릭, Then 이전 메뉴는 닫히고 메뉴는 하나다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const first = within(await row('이영희')).getByRole('button', { name: '더보기' });
    const second = within(await row('최민수')).getByRole('button', { name: '더보기' });

    await user.click(first);
    await user.click(second);

    expect(screen.getAllByRole('menu')).toHaveLength(1);
    expect(first).toHaveAttribute('aria-expanded', 'false');
    expect(second).toHaveAttribute('aria-expanded', 'true');
  });

  it('[RPT-01] Given 행 메뉴가 열림, When 확인, Then 첫 항목에 포커스가 있고 aria-controls가 메뉴를 가리키며 메뉴는 표 밖에 그려진다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));
    const trigger = cells.getByRole('button', { name: '더보기' });

    await user.click(trigger);
    const menu = screen.getByRole('menu');

    expect(screen.getByRole('menuitem', { name: '신고하기' })).toHaveFocus();
    expect(trigger).toHaveAttribute('aria-controls', menu.id);
    expect(menu.closest('table')).toBeNull();
  });

  it('[RPT-01] Given 행 메뉴가 열림, When 스크롤이나 창 크기 변경, Then 메뉴가 닫힌다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '더보기' }));
    fireEvent.scroll(window);
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();

    await user.click(cells.getByRole('button', { name: '더보기' }));
    fireEvent(window, new Event('resize'));
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  });
});
