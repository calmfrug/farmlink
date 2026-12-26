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
import type { ErrorCode, FieldError } from '../../api/apiError';
import type { components } from '../../api/schema';
import { jobDetailOf } from '../../testing/fixtures';

const REPORTER = {
  id: 5,
  name: '이영희',
  status: 'ACTIVE',
  gradeCode: 'GOOD',
} satisfies components['schemas']['ReportPartySummary'];
const TARGET = {
  id: 9,
  name: '최민수',
  status: 'ACTIVE',
  gradeCode: 'NORMAL',
} satisfies components['schemas']['ReportPartySummary'];

const DETAIL = {
  id: 31,
  reporter: REPORTER,
  target: TARGET,
  reasonType: 'R1',
  reasonName: '노쇼',
  content: '약속한 날 나오지 않았고 연락이 없었습니다.',
  jobPostId: 101,
  jobTitle: '사과 수확 일손 구합니다',
  applicationId: null,
  seekerPostId: null,
  seekerPostTitle: null,
  postStatus: 'OPEN',
  postHiddenReason: null,
  postLastWorkDate: '2099-12-31',
  postOwnedByTarget: true,
  status: 'RECEIVED',
  adminComment: null,
  admin: null,
  blockId: null,
  createdAt: '2026-12-05T10:00:00+09:00',
  processedAt: null,
  dealings: [
    {
      applicationId: 11,
      jobPostId: 101,
      jobTitle: '사과 수확 일손 구합니다',
      reporterRole: 'POSTER',
      status: 'NO_SHOW',
      appliedAt: '2026-12-08T09:00:00+09:00',
      noShowDays: 3,
    },
    {
      applicationId: 12,
      jobPostId: 102,
      jobTitle: '배 포장 도우미',
      reporterRole: 'WORKER',
      status: 'COMPLETED',
      appliedAt: '2026-11-20T09:00:00+09:00',
      noShowDays: 0,
    },
  ],
  pastReports: [],
} satisfies components['schemas']['ReportAdminDetail'];

function SEEKER_DETAIL(postStatus: string) {
  return {
    ...DETAIL,
    jobPostId: null,
    jobTitle: null,
    seekerPostId: 5,
    seekerPostTitle: '주말 사과 수확 가능해요',
    postStatus,
    postLastWorkDate: null,
  };
}

const PAST = {
  id: 20,
  direction: 'TARGET_TO_REPORTER',
  reasonType: 'R2',
  reasonName: '욕설',
  status: 'DISMISSED',
  createdAt: '2026-10-01T09:00:00+09:00',
} satisfies components['schemas']['PastReport'];

const PROCESSED = {
  ...DETAIL,
  status: 'ACCEPTED',
  adminComment: '노쇼가 확인되었습니다.',
  admin: { id: 1, name: '관리자' },
  processedAt: '2026-12-06T11:00:00+09:00',
  blockId: 7,
} satisfies components['schemas']['ReportAdminDetail'];

type Sent = { method: string; url: string; body: unknown };
type Answer = () => Response;

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []): Answer {
  return () => json(status, { code, message: '', fieldErrors });
}

function detailApi({
  detail = () => json(200, DETAIL),
  accept = () => json(200, PROCESSED),
  dismiss = () => json(200, { ...PROCESSED, status: 'DISMISSED', blockId: null }),
  hide = () => json(200, jobDetailOf({ status: 'HIDDEN' })),
  sent = [],
}: {
  detail?: Answer;
  accept?: Answer;
  dismiss?: Answer;
  hide?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/admin/reports/31') {
      return Promise.resolve(detail());
    }
    if (method === 'POST' && url === '/api/admin/reports/31/accept') {
      sent.push(request);
      return Promise.resolve(accept());
    }
    if (method === 'POST' && url === '/api/admin/reports/31/dismiss') {
      sent.push(request);
      return Promise.resolve(dismiss());
    }
    if (
      method === 'POST' &&
      (url === '/api/admin/jobs/101/hide' ||
        url === '/api/admin/seeker-posts/5/hide' ||
        url === '/api/admin/jobs/101/unblind' ||
        url === '/api/admin/seeker-posts/5/unblind')
    ) {
      sent.push(request);
      return Promise.resolve(hide());
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/reports')) {
      return Promise.resolve(json(200, { content: [], totalElements: 0, totalPages: 0 }));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = detailApi(), path = '/admin/reports/31') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function detailRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line === 'GET /api/admin/reports/31');
}

const ACCEPT_NOTICE = '두 회원이 서로 차단돼요. 둘 사이에 신청 중인 지원은 취소돼요.';
const WITHDRAWN_NOTICE = '탈퇴한 회원이 있으면 승인해도 차단하지 않아요.';
const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';

describe('관리자 신고 상세 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-04] Given ReportAdminDetail, When 렌더, Then reporter, target(status 포함), reasonName, content, createdAt, jobTitle이 보이고 jobPostId가 있으면 jobTitle이 /admin/jobs/:id 링크다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, target: { ...TARGET, status: 'SUSPENDED' } }),
      }),
    );

    expect(await screen.findByRole('heading', { name: /신고 #31/ })).toBeVisible();
    const parties = within(screen.getByRole('region', { name: '신고 내용' }));
    expect(parties.getByText('이영희')).toBeVisible();
    expect(parties.getByText('우수')).toBeVisible();
    expect(parties.getByText('정상')).toBeVisible();
    expect(parties.getByText('최민수')).toBeVisible();
    expect(parties.getByText('일반')).toBeVisible();
    expect(parties.getByText('정지')).toBeVisible();
    expect(parties.getByText('노쇼')).toBeVisible();
    expect(parties.getByText('약속한 날 나오지 않았고 연락이 없었습니다.')).toBeVisible();
    expect(parties.getByText(/^2026-12-05 \d{2}:\d{2}에 접수$/)).toBeVisible();
  });

  it('[RPT-04] Given jobPostId 없음, When 렌더, Then jobTitle 링크가 없다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...DETAIL, jobPostId: undefined, jobTitle: undefined }),
      }),
    );
    await screen.findByRole('heading', { name: /신고 #31/ });

    expect(screen.queryByRole('region', { name: '신고한 글' })).toBeNull();
    expect(screen.queryByRole('link', { name: '사과 수확 일손 구합니다' })).toBeNull();
  });

  it('[RPT-04] Given dealings 2건, When 렌더, Then 행마다 jobTitle, reporterRole 라벨(구인자/작업자), appliedAt, status 배지, noShowDays가 보인다', async () => {
    enter();
    await screen.findByRole('heading', { name: /신고 #31/ });

    const apple = within(screen.getByRole('row', { name: /사과 수확 일손 구합니다/ }));
    expect(apple.getByText('구인자')).toBeVisible();
    expect(apple.getByText('2026-12-08')).toBeVisible();
    expect(apple.getByText('노쇼')).toBeVisible();
    expect(apple.getByText('3')).toBeVisible();
    const pear = within(screen.getByRole('row', { name: /배 포장 도우미/ }));
    expect(pear.getByText('작업자')).toBeVisible();
    expect(pear.getByText('2026-11-20')).toBeVisible();
    expect(pear.getByText('근무완료')).toBeVisible();
    expect(pear.getByText('0')).toBeVisible();
  });

  it('[RPT-04] Given pastReports 1건, When 렌더, Then direction 라벨(신고자→피신고자 또는 피신고자→신고자), reasonName, status 배지, createdAt이 보인다', async () => {
    enter(detailApi({ detail: () => json(200, { ...DETAIL, pastReports: [PAST] }) }));
    await screen.findByRole('heading', { name: /신고 #31/ });

    const row = within(screen.getByRole('row', { name: /피신고자→신고자/ }));
    expect(row.getByText('욕설')).toBeVisible();
    expect(row.getByText('기각')).toBeVisible();
    expect(row.getByText('2026-10-01')).toBeVisible();
    expect(screen.queryByText('서로에 대한 과거 신고: 없음')).toBeNull();
  });

  it('[RPT-04] Given 두 줄로 쓴 신고 내용과 처리 사유, When 렌더, Then 줄마다 나뉘어 보인다', async () => {
    enter(
      detailApi({
        detail: () =>
          json(200, {
            ...PROCESSED,
            content: '나오지 않았습니다.\n연락도 없었습니다.',
            adminComment: '기록을 확인했습니다.\n노쇼가 맞습니다.',
          }),
      }),
    );

    expect(await screen.findByText('나오지 않았습니다.')).toBeVisible();
    expect(screen.getByText('연락도 없었습니다.')).toBeVisible();
    expect(screen.getByText('기록을 확인했습니다.')).toBeVisible();
    expect(screen.getByText('노쇼가 맞습니다.')).toBeVisible();
  });

  it('[RPT-04] Given pastReports 0건, When 렌더, Then "서로에 대한 과거 신고: 없음"이다', async () => {
    enter();

    expect(await screen.findByText('서로에 대한 과거 신고: 없음')).toBeVisible();
  });

  it('[RPT-04] Given status RECEIVED, When 렌더, Then 처리 사유 입력란, [기각], [승인]이 보인다', async () => {
    enter();

    expect(await screen.findByLabelText('처리 사유')).toBeVisible();
    expect(screen.getByRole('button', { name: '기각' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(screen.getByRole('button', { name: '승인' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it.each(['ACCEPTED', 'DISMISSED'] as const)(
    '[RPT-04] Given status %s, When 렌더, Then 입력란과 버튼이 없고 adminComment, admin, processedAt, blockId가 보인다',
    async (status) => {
      enter(detailApi({ detail: () => json(200, { ...PROCESSED, status }) }));

      const result = within(await screen.findByRole('region', { name: '처리 결과' }));
      expect(result.getByText('노쇼가 확인되었습니다.')).toBeVisible();
      expect(result.getByText('관리자')).toBeVisible();
      expect(result.getByText('2026-12-06')).toBeVisible();
      expect(result.getByText('7')).toBeVisible();
      expect(screen.queryByLabelText('처리 사유')).toBeNull();
      expect(screen.queryByRole('button', { name: '기각' })).toBeNull();
      expect(screen.queryByRole('button', { name: '승인' })).toBeNull();
    },
  );

  it.each([
    ['reporter', REPORTER],
    ['target', TARGET],
  ] as const)(
    '[RPT-04] (E-12) Given %s의 status가 WITHDRAWN, When 렌더, Then 버튼 위에 탈퇴 안내가 보인다',
    async (side, party) => {
      enter(
        detailApi({
          detail: () => json(200, { ...DETAIL, [side]: { ...party, status: 'WITHDRAWN' } }),
        }),
      );
      expect(await screen.findByText(WITHDRAWN_NOTICE)).toBeVisible();
    },
  );

  it('[RPT-04] Given 글이 없는 신고(회원만 신고), When 상세를 엶, Then "신고한 글" 카드와 [글 내리기]가 없다', async () => {
    enter(
      detailApi({
        detail: () =>
          json(200, {
            ...DETAIL,
            jobPostId: null,
            jobTitle: null,
            postStatus: null,
            postLastWorkDate: null,
          }),
      }),
    );

    await screen.findByRole('heading', { name: /신고 #31/ });
    expect(screen.queryByRole('region', { name: '신고한 글' })).toBeNull();
    expect(screen.queryByRole('button', { name: '글 내리기' })).toBeNull();
  });

  it('[RPT-04] Given 공고 신고 상세에서 공고가 OPEN이고 마지막 작업일 전, When 열기, Then "신고한 글" 카드에 제목 링크(/admin/jobs/:id)와 상태 배지, [글 내리기]가 보인다', async () => {
    enter();

    const card = within(await screen.findByRole('region', { name: '신고한 글' }));
    expect(card.getByRole('link', { name: '사과 수확 일손 구합니다' })).toHaveAttribute(
      'href',
      '/admin/jobs/101',
    );
    expect(card.getByText('모집중')).toBeVisible();
    expect(card.getByRole('button', { name: '글 내리기' })).toBeVisible();
  });

  it.each(['OPEN', 'CLOSED'])(
    '[RPT-04] Given 구직 글 신고 상세(%s), When 열기, Then 카드의 제목 링크는 /seekers/:id이고 [글 내리기]가 보인다',
    async (postStatus) => {
      enter(detailApi({ detail: () => json(200, SEEKER_DETAIL(postStatus)) }));

      const card = within(await screen.findByRole('region', { name: '신고한 글' }));
      expect(card.getByRole('link', { name: '주말 사과 수확 가능해요' })).toHaveAttribute(
        'href',
        '/seekers/5',
      );
      expect(card.getByRole('button', { name: '글 내리기' })).toBeVisible();
    },
  );

  it('[RPT-04] Given 공고 신고 상세에서 공고가 CLOSED이고 마지막 작업일 전, When 열기, Then [글 내리기]가 보인다', async () => {
    enter(detailApi({ detail: () => json(200, { ...DETAIL, postStatus: 'CLOSED' }) }));

    const card = within(await screen.findByRole('region', { name: '신고한 글' }));
    expect(card.getByRole('button', { name: '글 내리기' })).toBeVisible();
  });

  it('[RPT-04] Given postOwnedByTarget이 false인 거래 신고(공고 OPEN), When 상세를 엶, Then "신고한 글" 카드는 보이고 [글 내리기]는 없다', async () => {
    enter(detailApi({ detail: () => json(200, { ...DETAIL, postOwnedByTarget: false }) }));

    const card = within(await screen.findByRole('region', { name: '신고한 글' }));
    expect(card.getByRole('link', { name: '사과 수확 일손 구합니다' })).toBeVisible();
    expect(screen.queryByRole('button', { name: '글 내리기' })).toBeNull();
  });

  it.each([
    ['공고 HIDDEN', { postStatus: 'HIDDEN' }],
    ['공고 COMPLETED', { postStatus: 'COMPLETED' }],
    ['공고 CANCELED', { postStatus: 'CANCELED' }],
    ['공고의 마지막 작업일이 지남', { postLastWorkDate: '2000-01-01' }],
  ])('[RPT-04] Given %s, When 신고 상세를 엶, Then [글 내리기]가 없다', async (_label, patch) => {
    enter(detailApi({ detail: () => json(200, { ...DETAIL, ...patch }) }));

    await screen.findByRole('region', { name: '신고한 글' });
    expect(screen.queryByRole('button', { name: '글 내리기' })).toBeNull();
  });

  it('[RPT-04] Given 구직 글이 HIDDEN, When 신고 상세를 엶, Then [글 내리기]가 없고 "내린 사유: …"가 보인다', async () => {
    enter(
      detailApi({
        detail: () =>
          json(200, {
            ...SEEKER_DETAIL('HIDDEN'),
            postHiddenReason: '허위 내용이 확인되었습니다.',
          }),
      }),
    );

    expect(await screen.findByText('내린 사유: 허위 내용이 확인되었습니다.')).toBeVisible();
    expect(screen.queryByRole('button', { name: '글 내리기' })).toBeNull();
  });

  it('[RPT-04] Given 두 줄로 쓴 내린 사유, When 신고 상세를 엶, Then 줄마다 나뉘어 보인다', async () => {
    enter(
      detailApi({
        detail: () =>
          json(200, {
            ...SEEKER_DETAIL('HIDDEN'),
            postHiddenReason: '허위예요.\n다시 올려 주세요.',
          }),
      }),
    );

    expect(await screen.findByText('내린 사유: 허위예요.')).toBeVisible();
    expect(screen.getByText('다시 올려 주세요.')).toBeVisible();
  });

  it('[RPT-04] Given 공고 신고 상세에서 [글 내리기], When 사유를 적고 "내리기", Then 모달 제목 "공고를 내릴까요?"로 POST /api/admin/jobs/{id}/hide를 보내고 토스트 뒤 상세를 새로고침하며 신고 status와 [승인]·[기각]은 그대로다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(detailApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '글 내리기' }));
    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByText('공고를 내릴까요?')).toBeVisible();
    await user.type(dialog.getByRole('textbox', { name: '내린 사유' }), '부적절한 내용입니다.');
    await user.click(dialog.getByRole('button', { name: '내리기' }));

    expect(await screen.findByText('공고를 내렸어요')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({
        method: 'POST',
        url: '/api/admin/jobs/101/hide',
        body: { reason: '부적절한 내용입니다.' },
      }),
    ]);
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    expect(screen.getByRole('heading', { name: /신고 #31/ })).toBeVisible();
    expect(screen.getByRole('button', { name: '승인' })).toBeVisible();
    expect(screen.getByRole('button', { name: '기각' })).toBeVisible();
  });

  it('[RPT-04] Given 구직 글 신고 상세에서 [글 내리기], When 사유를 적고 "내리기", Then 모달 제목 "구직 글을 내릴까요?"로 POST /api/admin/seeker-posts/{id}/hide를 보내고 토스트 "구직 글을 내렸어요"가 뜬다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(
      detailApi({ detail: () => json(200, SEEKER_DETAIL('OPEN')), sent }),
    );

    await user.click(await screen.findByRole('button', { name: '글 내리기' }));
    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByText('구직 글을 내릴까요?')).toBeVisible();
    await user.type(dialog.getByRole('textbox', { name: '내리는 사유' }), '허위 내용입니다.');
    await user.click(dialog.getByRole('button', { name: '내리기' }));

    expect(await screen.findByText('구직 글을 내렸어요')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({
        method: 'POST',
        url: '/api/admin/seeker-posts/5/hide',
        body: { reason: '허위 내용입니다.' },
      }),
    ]);
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
  });

  it('[RPT-04] Given 구직 글 [글 내리기]가 409 INVALID_STATE, When 확인, Then 모달이 닫히고 3절 토스트 뒤 상세를 새로고침한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      detailApi({
        detail: () => json(200, SEEKER_DETAIL('OPEN')),
        hide: () =>
          json(409, {
            code: 'INVALID_STATE',
            message: '이미 내려간 구직 글이에요.',
            fieldErrors: [],
          }),
      }),
    );

    await user.click(await screen.findByRole('button', { name: '글 내리기' }));
    const dialog = within(await screen.findByRole('dialog'));
    await user.type(dialog.getByRole('textbox', { name: '내리는 사유' }), '허위 내용입니다.');
    await user.click(dialog.getByRole('button', { name: '내리기' }));

    expect(
      await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
  });

  it('[RPT-04] (E-12) Given reporter와 target이 모두 ACTIVE, When 렌더, Then 탈퇴 안내가 없다', async () => {
    enter();
    await screen.findByLabelText('처리 사유');

    expect(screen.queryByText(WITHDRAWN_NOTICE)).toBeNull();
  });

  it('[RPT-04] Given 상세 404, When 렌더, Then 3절 NOT_FOUND 빈 상태와 /admin/reports 링크다', async () => {
    enter(detailApi({ detail: failure(404, 'NOT_FOUND') }));

    expect(
      await screen.findByRole('heading', { name: '요청한 내용을 찾을 수 없어요' }),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute(
      'href',
      '/admin/reports',
    );
  });
});

describe('관리자 신고 처리', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function comment(user: ReturnType<typeof userEvent.setup>, text: string) {
    await user.type(await screen.findByLabelText('처리 사유'), text);
  }

  it('[RPT-04] Given comment 비어 있음, When [기각] 또는 [승인], Then 요청하지 않고 입력란 아래 필수 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await screen.findByLabelText('처리 사유');

    await user.click(screen.getByRole('button', { name: '기각' }));
    expect(await screen.findByText(REQUIRED)).toBeVisible();
    await user.click(screen.getByRole('button', { name: '승인' }));

    expect(queryAnyDialog()).toBeNull();
    expect(sent).toHaveLength(0);
  });

  it('[RPT-04] Given comment 길이가 PRD 6절 처리 사유 밖, When [기각], Then 요청하지 않고 5절 사유 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await comment(user, '가');

    await user.click(screen.getByRole('button', { name: '기각' }));

    expect(await screen.findByText('사유는 2~500자로 입력하세요.')).toBeVisible();
    expect(sent).toHaveLength(0);
  });

  it('[RPT-04] Given comment 입력, When [기각], Then 모달 없이 POST dismiss 본문에 comment가 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await comment(user, '근거가 부족합니다.');

    await user.click(screen.getByRole('button', { name: '기각' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(queryAnyDialog()).toBeNull();
    expect(sent[0]).toMatchObject({
      url: '/api/admin/reports/31/dismiss',
      body: { comment: '근거가 부족합니다.' },
    });
  });

  it('[RPT-05] Given comment 입력, When [승인], Then 확인 모달이 뜨고 확인해야 POST accept를 보낸다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await comment(user, '노쇼가 확인되었습니다.');

    await user.click(screen.getByRole('button', { name: '승인' }));
    const modal = within(await screen.findByRole('alertdialog'));
    expect(modal.getByText(ACCEPT_NOTICE)).toBeVisible();
    expect(sent).toHaveLength(0);

    await user.click(modal.getByRole('button', { name: '승인' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]).toMatchObject({
      url: '/api/admin/reports/31/accept',
      body: { comment: '노쇼가 확인되었습니다.' },
    });
  });

  it('[RPT-05] Given 확인 모달, When 취소, Then 요청하지 않고 입력한 처리 사유가 남는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    await comment(user, '노쇼가 확인되었습니다.');
    await user.click(screen.getByRole('button', { name: '승인' }));

    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '취소' }),
    );

    expect(queryAnyDialog()).toBeNull();
    expect(sent).toHaveLength(0);
    expect(screen.getByLabelText('처리 사유')).toHaveValue('노쇼가 확인되었습니다.');
  });

  it('[RPT-04] Given 기각 성공, When 처리, Then 토스트 뒤 상세가 새로고침되고 목록, 상세, 차단 키가 무효화된다', async () => {
    const user = userEvent.setup();
    let processed = false;
    const base = detailApi({
      detail: () => json(200, processed ? { ...PROCESSED, status: 'DISMISSED' } : DETAIL),
      dismiss: () => {
        processed = true;
        return json(200, { ...PROCESSED, status: 'DISMISSED' });
      },
    });
    const { client, fetchMock } = enter(base);
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await comment(user, '근거가 부족합니다.');

    await user.click(screen.getByRole('button', { name: '기각' }));

    expect(await screen.findByText('기각했어요')).toBeVisible();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'reports'] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'report', 31] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'blocks'] });
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    expect(await screen.findByRole('region', { name: '처리 결과' })).toBeVisible();
    expect(screen.queryByLabelText('처리 사유')).toBeNull();
  });

  it('[RPT-04] Given 승인 성공, When 처리, Then 토스트 뒤 상세가 새로고침되고 모달이 닫힌다', async () => {
    const user = userEvent.setup();
    let processed = false;
    const base = detailApi({
      detail: () => json(200, processed ? PROCESSED : DETAIL),
      accept: () => {
        processed = true;
        return json(200, PROCESSED);
      },
    });
    const { client, fetchMock } = enter(base);
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await comment(user, '노쇼가 확인되었습니다.');
    await user.click(screen.getByRole('button', { name: '승인' }));

    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '승인' }),
    );

    expect(await screen.findByText('승인했어요')).toBeVisible();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'blocks'] });
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    expect(await screen.findByRole('region', { name: '처리 결과' })).toBeVisible();
    expect(queryAnyDialog()).toBeNull();
  });

  it('[RPT-04] Given 처리가 409 INVALID_STATE, When 처리, Then 3절 토스트 뒤 상세가 새로고침된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(detailApi({ dismiss: failure(409, 'INVALID_STATE') }));
    await comment(user, '근거가 부족합니다.');

    await user.click(screen.getByRole('button', { name: '기각' }));

    expect(
      await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
  });

  it('[RPT-04] Given 처리가 400 INVALID_INPUT이고 fieldErrors에 comment, When 처리, Then 입력란 아래 서버 문구다', async () => {
    const user = userEvent.setup();
    enter(
      detailApi({
        accept: failure(400, 'INVALID_INPUT', [
          { field: 'comment', message: '서버가 거절한 처리 사유입니다.' },
        ]),
      }),
    );
    await comment(user, '노쇼가 확인되었습니다.');
    await user.click(screen.getByRole('button', { name: '승인' }));

    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '승인' }),
    );

    expect(await screen.findByText('서버가 거절한 처리 사유입니다.')).toBeVisible();
    expect(queryAnyDialog()).toBeNull();
    expect(screen.getByLabelText('처리 사유')).toHaveValue('노쇼가 확인되었습니다.');
  });
});

describe('관리자 신고 상세 다시 보이기', () => {
  const BLINDED_AT = '2026-12-06T11:00:00+09:00';

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-09] Given postBlindedAt이 있는 글 신고 상세, When 렌더, Then 신고한 글 카드에 "검토 중" 배지와 [다시 보이기], [글 내리기]가 함께 보인다', async () => {
    enter(detailApi({ detail: () => json(200, { ...DETAIL, postBlindedAt: BLINDED_AT }) }));

    const card = within(await screen.findByRole('region', { name: '신고한 글' }));
    expect(card.getByText('검토 중')).toBeVisible();
    expect(card.getByText('2026-12-06 11:00부터 가려짐')).toBeVisible();
    expect(card.getByRole('button', { name: '다시 보이기' })).toBeVisible();
    expect(card.getByRole('button', { name: '글 내리기' })).toBeVisible();
  });

  it('[RPT-09] Given postBlindedAt이 없는 글 신고 상세, When 렌더, Then [다시 보이기]가 없다', async () => {
    enter();

    const card = within(await screen.findByRole('region', { name: '신고한 글' }));
    expect(card.getByRole('button', { name: '글 내리기' })).toBeVisible();
    expect(card.queryByRole('button', { name: '다시 보이기' })).toBeNull();
  });

  it.each([
    ['공고', { ...DETAIL, postBlindedAt: BLINDED_AT }, '/api/admin/jobs/101/unblind'],
    [
      '구직 글',
      { ...SEEKER_DETAIL('OPEN'), postBlindedAt: BLINDED_AT },
      '/api/admin/seeker-posts/5/unblind',
    ],
  ])(
    '[RPT-09] Given %s 신고의 [다시 보이기], When 모달에서 확인, Then %s unblind API를 부르고 토스트 뒤 신고 상세를 다시 조회한다',
    async (_kind, detail, url) => {
      const user = userEvent.setup();
      const sent: Sent[] = [];
      const { fetchMock } = enter(detailApi({ detail: () => json(200, detail), sent }));

      await user.click(await screen.findByRole('button', { name: '다시 보이기' }));
      await user.click(
        within(screen.getByRole('alertdialog')).getByRole('button', { name: '다시 보이기' }),
      );

      expect(await screen.findByText('다시 보이게 했어요')).toBeVisible();
      expect(sent).toEqual([expect.objectContaining({ method: 'POST', url })]);
      await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
    },
  );
});

describe('관리자 신고 상세 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-04] Given 받은 신고, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByRole('heading', { name: /신고 #31/ });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByRole('heading', { name: /신고 #31/ })).toBeVisible();
  });
});
