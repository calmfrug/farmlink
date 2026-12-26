import { focusManager, onlineManager } from '@tanstack/react-query';
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { addDays, todayKst } from '../../lib/date';
import { choose } from './selector';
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
import type { FieldError } from '../../api/apiError';
import { codeItem } from '../../testing/codes';

const ACTIVITY = {
  postedCount: 3,
  openPostCount: 1,
  closedPostCount: 2,
  acceptedAsPosterCount: 8,
  completedAsPoster: 2,
  unpaidSettlementAsPosterCount: 1,
  unpaidSettlementAsPosterAmount: 120000,
  appliedCount: 9,
  acceptedWorkCount: 4,
  completedAsWorker: 5,
  unpaidSettlementAsWorkerCount: 0,
  unpaidSettlementAsWorkerAmount: 0,
  noShowDays90d: 1,
  avgRating: 4.5,
  reviewCount: 6,
  reportsReceivedCount: 0,
  reportsFiledCount: 7,
  activeBlockCount: 0,
} satisfies components['schemas']['MemberActivity'];

const KIM = {
  id: 12,
  email: 'kim@example.com',
  name: '김농부',
  phone: '010-1234-5678',
  regionCode: '47',
  regionName: '경북',
  memberType: 'USER',
  status: 'ACTIVE',
  gradeCode: 'GOOD',
  gradeName: '우수',
  gradeLockedUntil: null,
  createdAt: '2026-11-03T09:00:00+09:00',
  withdrawnAt: null,
  termsAgreedAt: '2026-11-03T09:05:00+09:00',
  privacyAgreedAt: '2026-11-03T09:06:00+09:00',
  loginFailCount: 2,
  loginLockedUntil: null,
  otpFailCount: 0,
  otpLockedUntil: null,
  activity: ACTIVITY,
} satisfies components['schemas']['MemberAdminDetail'];

const HISTORY = [
  {
    id: 6,
    adminId: 1,
    adminName: '운영자',
    action: 'GRADE',
    changes: {
      gradeCode: { before: 'NORMAL', after: 'GOOD' },
      lockedUntil: { before: null, after: '2027-01-31' },
    },
    reason: '우수 활동 확인',
    createdAt: '2026-12-06T15:00:00+09:00',
  },
  {
    id: 5,
    adminId: 1,
    adminName: '운영자',
    action: 'WITHDRAW',
    changes: { status: { before: 'ACTIVE', after: 'WITHDRAWN' } },
    reason: '본인 요청 탈퇴',
    createdAt: '2026-12-05T14:00:00+09:00',
  },
  {
    id: 4,
    adminId: 1,
    adminName: '운영자',
    action: 'RESUME',
    changes: { status: { before: 'SUSPENDED', after: 'ACTIVE' }, reason: '소명 확인' },
    reason: '소명 확인',
    createdAt: '2026-12-04T13:00:00+09:00',
  },
  {
    id: 3,
    adminId: 1,
    adminName: '운영자',
    action: 'SUSPEND',
    changes: { status: { before: 'ACTIVE', after: 'SUSPENDED' }, reason: '신고 누적' },
    reason: '신고 누적',
    createdAt: '2026-12-03T12:00:00+09:00',
  },
  {
    id: 2,
    adminId: 1,
    adminName: '운영자',
    action: 'UPDATE',
    changes: { name: { before: '김농', after: '김농부' } },
    reason: '이름 정정',
    createdAt: '2026-12-02T11:00:00+09:00',
  },
  {
    id: 1,
    adminId: 1,
    adminName: '운영자',
    action: 'CREATE',
    changes: { email: { after: 'kim@example.com' }, regionCode: { after: null } },
    reason: '현장 등록',
    createdAt: '2026-12-01T10:00:00+09:00',
  },
] satisfies components['schemas']['MemberHistoryItem'][];

const MESSAGES = {
  INVALID_STATE: '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.',
  CONFLICT_RETRY: '다른 요청과 겹쳐 처리하지 못했어요. 잠시 후 다시 시도해 주세요.',
  WITHDRAW_BLOCKED:
    '진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없어요. 아래 화면에서 먼저 정리해 주세요.',
} as const;

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const TEMPORARY_NOTICE =
  '창을 닫으면 다시 볼 수 없어요. 회원에게 전달하고 로그인한 뒤 바꾸라고 알려 주세요.';
const TEMPORARY_PASSWORD = 'Tmp4x9Kq2mZa';
const COPY_FAILED = '복사하지 못했어요. 임시 비밀번호를 직접 선택해 복사해 주세요.';

type Answer = () => Response;
type Sent = { method: string; url: string; body: unknown };
type ActionPath = 'suspend' | 'resume' | 'withdraw' | 'reset-password';

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 2,
  };
}

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []): Answer {
  return () => json(status, { code, message: '', fieldErrors });
}

function detailApi({
  detail = () => json(200, KIM),
  history = HISTORY,
  actions = {},
  update = () => json(200, KIM),
  grade = () => json(200, KIM),
  dismiss = () => new Response(null, { status: 204 }),
  sent = [],
}: {
  detail?: Answer;
  history?: readonly components['schemas']['MemberHistoryItem'][];
  actions?: Partial<Record<ActionPath, Answer>>;
  update?: Answer;
  grade?: Answer;
  dismiss?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'DELETE' && url === '/api/admin/members/12/password-reset-request') {
      sent.push(request);
      return Promise.resolve(dismiss());
    }
    if (method === 'GET' && url === '/api/admin/members/12') {
      return Promise.resolve(detail());
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/members/12/history')) {
      sent.push(request);
      return Promise.resolve(json(200, page(history)));
    }
    if (method === 'GET' && url === '/api/codes/REGION') {
      return Promise.resolve(json(200, [codeItem('REGION', '47', '경북')]));
    }
    if (method === 'PATCH' && url === '/api/admin/members/12') {
      sent.push(request);
      return Promise.resolve(update());
    }
    if (method === 'PUT' && url === '/api/admin/members/12/grade') {
      sent.push(request);
      return Promise.resolve(grade());
    }
    const action = /^\/api\/admin\/members\/12\/(suspend|resume|withdraw|reset-password)$/.exec(
      url,
    );
    if (method === 'POST' && action !== null) {
      sent.push(request);
      const path = action[1];
      if (
        path === 'suspend' ||
        path === 'resume' ||
        path === 'withdraw' ||
        path === 'reset-password'
      ) {
        const answer = actions[path];
        if (answer !== undefined) {
          return Promise.resolve(answer());
        }
        if (path === 'reset-password') {
          return Promise.resolve(json(200, { temporaryPassword: TEMPORARY_PASSWORD }));
        }
        return Promise.resolve(json(200, KIM));
      }
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/admin/members/12') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

type FetchMock = Parameters<typeof requestsOf>[0];

function count(fetchMock: FetchMock, matches: (request: string) => boolean): number {
  return requestsOf(fetchMock).filter(matches).length;
}

function detailRequests(fetchMock: FetchMock): number {
  return count(fetchMock, (request) => request === 'GET /api/admin/members/12');
}

function historyRequests(fetchMock: FetchMock): number {
  return count(fetchMock, (request) => request.startsWith('GET /api/admin/members/12/history?'));
}

function posts(sent: readonly Sent[], method = 'POST'): Sent[] {
  return sent.filter((request) => request.method === method);
}

async function loaded(): Promise<void> {
  await screen.findByRole('heading', { name: '김농부' });
}

function fieldValue(label: string): string | null {
  const term = screen.getByText(label, { selector: 'dt' });
  return term.nextElementSibling?.textContent ?? null;
}

async function chooseFromMenu(user: ReturnType<typeof userEvent.setup>, item: string) {
  const more = screen.getByRole('button', { name: '더보기' });
  await user.click(more);
  expect(more).toHaveAttribute('aria-expanded', 'true');
  const menu = screen
    .getAllByRole('menu')
    .find((candidate) => candidate.id === more.getAttribute('aria-controls'));
  if (!menu) throw new Error('더보기가 여는 메뉴가 없다');
  await user.click(within(menu).getByRole('menuitem', { name: item }));
}

async function openMenuItems(user: ReturnType<typeof userEvent.setup>): Promise<string[]> {
  const more = screen.getByRole('button', { name: '더보기' });
  await user.click(more);
  expect(more).toHaveAttribute('aria-expanded', 'true');
  const menu = screen
    .getAllByRole('menu')
    .find((candidate) => candidate.id === more.getAttribute('aria-controls'));
  if (!menu) throw new Error('더보기가 여는 메뉴가 없다');
  return within(menu)
    .getAllByRole('menuitem')
    .map((item) => item.textContent ?? '');
}

async function openModal(button: string) {
  const user = userEvent.setup();
  await loaded();
  if (button === '수정') {
    await user.click(screen.getByRole('button', { name: button }));
  } else {
    await chooseFromMenu(user, button);
  }
  const dialog = within(await screen.findByRole('dialog'));
  return { user, dialog };
}

async function confirmReason(button: string, label: string, confirm: string, reason = '신고 누적') {
  const { user, dialog } = await openModal(button);
  await user.type(dialog.getByLabelText(label), reason);
  await user.click(dialog.getByRole('button', { name: confirm }));
  return { user, dialog };
}

describe('회원 상세 /admin/members/:id 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-06] Given MemberAdminDetail(activity 포함), When 렌더, Then 기본 필드와 activity 값이 보이고 비밀번호 칸은 없다', async () => {
    enter(detailApi());
    await loaded();

    expect(fieldValue('ID')).toBe('12');
    expect(fieldValue('이메일')).toBe('kim@example.com');
    expect(fieldValue('연락처')).toBe('010-1234-5678');
    expect(fieldValue('지역')).toBe('경북');
    expect(fieldValue('회원 유형')).toBe('일반회원');
    expect(fieldValue('상태')).toBe('정상');
    expect(fieldValue('등급')).toBe('우수');
    expect(fieldValue('가입일')).toBe('2026-11-03 09:00');
    expect(fieldValue('로그인 실패 횟수')).toBe('2');
    expect(fieldValue('등록 공고')).toBe('3');
    expect(fieldValue('미지급 정산 금액')).toBe('120,000원');
    expect(fieldValue('지원')).toBe('9');
    expect(fieldValue('진행 중 근무')).toBe('4');
    expect(fieldValue('평균 평점')).toBe('4.5');
    expect(fieldValue('낸 신고')).toBe('7');
    expect(screen.queryByText(/비밀번호/, { selector: 'dt' })).not.toBeInTheDocument();
  });

  it('[MEM-13] Given 인증번호가 잠긴 관리자, When 상세 렌더, Then 인증번호 실패 횟수와 잠금 만료가 보인다', async () => {
    const locked = {
      ...KIM,
      memberType: 'ADMIN',
      otpFailCount: 0,
      otpLockedUntil: '2026-12-07T09:10:00+09:00',
    } satisfies components['schemas']['MemberAdminDetail'];
    enter(detailApi({ detail: () => json(200, locked) }));
    await loaded();

    expect(fieldValue('인증번호 실패 횟수')).toBe('0');
    expect(fieldValue('인증번호 잠금 만료')).toBe('2026-12-07 09:10');
  });

  it('[MEM-13] Given 일반회원, When 상세 렌더, Then 인증번호 칸이 없다', async () => {
    enter(detailApi());
    await loaded();

    expect(screen.queryByText(/^인증번호/, { selector: 'dt' })).not.toBeInTheDocument();
  });

  it('[MEM-05] Given 마감 공고와 구인 쪽 ACCEPTED 지원이 있는 회원, When 상세 렌더, Then 활동의 모집 중 공고 다음에 "모집 마감 공고"와 "구인 진행 중 지원" 수가 보인다', async () => {
    enter(detailApi());
    await loaded();

    expect(fieldValue('모집 마감 공고')).toBe('2');
    expect(fieldValue('구인 진행 중 지원')).toBe('8');
    const labels = screen
      .getAllByText(/공고$|지원$/, { selector: 'dt' })
      .map((dt) => dt.textContent);
    expect(labels.slice(0, 4)).toEqual([
      '등록 공고',
      '모집 중 공고',
      '모집 마감 공고',
      '구인 진행 중 지원',
    ]);
  });

  it.each([
    ['동의 시각이 있음', KIM, '2026-11-03 09:05', '2026-11-03 09:06'],
    ['동의 시각이 null', { ...KIM, termsAgreedAt: null, privacyAgreedAt: null }, '-', '-'],
  ])(
    '[MEM-06] Given termsAgreedAt·privacyAgreedAt(%s), When 상세 렌더, Then 동의 시각이 보이고 null이면 "-"다',
    async (_case, detail, terms, privacy) => {
      enter(detailApi({ detail: () => json(200, detail) }));
      await loaded();

      expect(fieldValue('이용약관 동의')).toBe(terms);
      expect(fieldValue('개인정보 동의')).toBe(privacy);
    },
  );

  it('[MEM-06] Given 상세 404, When 렌더, Then 3절 NOT_FOUND 빈 상태와 /admin/members 링크다', async () => {
    enter(detailApi({ detail: failure(404, 'NOT_FOUND') }));

    expect(
      await screen.findByRole('heading', { name: '요청한 내용을 찾을 수 없어요' }),
    ).toBeVisible();
    expect(
      within(screen.getByRole('main')).getByRole('link', { name: '회원 목록' }),
    ).toHaveAttribute('href', '/admin/members');
  });

  it.each([
    ['현장 등록', '2026-12-01 10:00', '등록', ['email: kim@example.com', 'regionCode: -']],
    ['이름 정정', '2026-12-02 11:00', '수정', ['name: 김농 → 김농부']],
    ['신고 누적', '2026-12-03 12:00', '정지', ['status: ACTIVE → SUSPENDED', 'reason: 신고 누적']],
    ['소명 확인', '2026-12-04 13:00', '해제', ['status: SUSPENDED → ACTIVE']],
    ['본인 요청 탈퇴', '2026-12-05 14:00', '탈퇴 처리', ['status: ACTIVE → WITHDRAWN']],
    [
      '우수 활동 확인',
      '2026-12-06 15:00',
      '등급 지정',
      ['gradeCode: NORMAL → GOOD', 'lockedUntil: - → 2027-01-31'],
    ],
  ])(
    '[MEM-06] Given 변경 이력(사유 %s), When 렌더, Then createdAt, adminName, 5절 "관리자 처리" 라벨, changes, reason이 보인다',
    async (reason, createdAt, label, changes) => {
      enter(detailApi());
      const history = within(await screen.findByRole('region', { name: '변경 이력' }));
      const reasonCell = await history.findByText(reason);
      const tableRow = reasonCell.closest('tr');
      if (tableRow === null) {
        throw new Error(`${reason} 행이 없습니다.`);
      }
      const cells = within(tableRow);

      expect(cells.getByText(createdAt)).toBeVisible();
      expect(cells.getByText('운영자')).toBeVisible();
      expect(cells.getByText(label)).toBeVisible();
      for (const change of changes) {
        expect(cells.getByText(change)).toBeVisible();
      }
    },
  );

  it('[MEM-06] Given 변경 이력 0건, When 렌더, Then "변경 이력이 없어요."다', async () => {
    enter(detailApi({ history: [] }));

    expect(await screen.findByText('변경 이력이 없어요.')).toBeVisible();
  });

  it('[MEM-06] Given URL page=2, When 렌더, Then GET /api/admin/members/{id}/history에 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(detailApi({ sent }), '/admin/members/12?page=2');

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(new URL(sent[0]?.url ?? '', 'http://localhost').searchParams.get('page')).toBe('1');
  });

  it('[PRV-03] Given 회원 상세, When 렌더, Then "이 화면을 열면 열람 기록이 남아요."가 연락처 위에 보인다', async () => {
    enter(detailApi());
    await loaded();

    const notice = screen.getByText('이 화면을 열면 열람 기록이 남아요.');
    const contact = screen.getByText('연락처', { selector: 'dt' });
    const title = screen.getByRole('heading', { name: '김농부', level: 1 });
    expect(notice).toBeVisible();
    expect(notice.compareDocumentPosition(contact) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(notice.compareDocumentPosition(title) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('[PRV-03] Given 회원 상세가 열려 있음, When 1분 뒤 창 포커스가 돌아옴, Then GET /api/admin/members/{id}를 다시 부르지 않는다', async () => {
    const { fetchMock } = enter(detailApi());
    await loaded();
    await waitFor(() => expect(historyRequests(fetchMock)).toBe(1));

    try {
      vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 60_000 });
      act(() => {
        focusManager.setFocused(false);
        focusManager.setFocused(true);
      });
      await waitFor(() => expect(historyRequests(fetchMock)).toBe(2));
      expect(detailRequests(fetchMock)).toBe(1);
    } finally {
      vi.useRealTimers();
      focusManager.setFocused(undefined);
    }
  });

  it('[PRV-03] Given 회원 상세가 열려 있음, When 네트워크가 다시 붙음, Then 이력만 다시 받고 GET /api/admin/members/{id}는 다시 부르지 않는다', async () => {
    const { fetchMock } = enter(detailApi());
    await loaded();
    await waitFor(() => expect(historyRequests(fetchMock)).toBe(1));

    try {
      act(() => {
        onlineManager.setOnline(false);
        onlineManager.setOnline(true);
      });
      await waitFor(() => expect(historyRequests(fetchMock)).toBe(2));
      expect(detailRequests(fetchMock)).toBe(1);
    } finally {
      onlineManager.setOnline(true);
    }
  });
});

describe('회원 상세 /admin/members/:id 처리', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given ACTIVE USER 회원 상세, When "더보기"를 누름, Then 정지, 등급 지정, 임시 비밀번호 발급, 탈퇴 처리가 이 순서로 있고 [수정]은 머리의 버튼이다', async () => {
    const user = userEvent.setup();
    enter(detailApi());
    await loaded();

    expect(await openMenuItems(user)).toEqual([
      '정지',
      '등급 지정',
      '임시 비밀번호 발급',
      '탈퇴 처리',
    ]);
    expect(screen.getByRole('button', { name: '수정' })).toBeVisible();
    expect(screen.queryByRole('button', { name: '정지' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given SUSPENDED USER 회원 상세, When "더보기"를 누름, Then 정지 대신 해제가 있다', async () => {
    const user = userEvent.setup();
    enter(detailApi({ detail: () => json(200, { ...KIM, status: 'SUSPENDED' }) }));
    await loaded();

    const items = await openMenuItems(user);

    expect(items).toContain('해제');
    expect(items).not.toContain('정지');
  });

  it('(ID 없음) Given WITHDRAWN 회원 상세, When 렌더, Then [수정]과 "더보기"가 없다', async () => {
    enter(detailApi({ detail: () => json(200, { ...KIM, status: 'WITHDRAWN' }) }));
    await loaded();

    expect(screen.queryByRole('button', { name: '수정' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '더보기' })).not.toBeInTheDocument();
  });

  it('[MEM-06] Given [수정]의 이름, 연락처, 지역, 수정 사유 중 필수는 이름과 수정 사유(연락처는 비우면 null이라 선택), When 모달 렌더, Then 이름과 수정 사유에만 *가 붙고 "선택"은 없다', async () => {
    enter(detailApi());
    const { dialog } = await openModal('수정');

    expect(dialog.getByLabelText(/^이름/)).toBeRequired();
    expect(dialog.getByLabelText(/^수정 사유/)).toBeRequired();
    expect(dialog.getByLabelText(/^연락처/)).not.toBeRequired();
    expect(dialog.getAllByText('필수')).toHaveLength(2);
    expect(dialog.queryByText('선택')).not.toBeInTheDocument();
  });

  it('[MEM-06] Given [수정], When name만 바꾸고 reason을 넣어 저장, Then PATCH /api/admin/members/{id} 본문에 name과 reason만 있다. reason이 없으면 요청하지 않는다', async () => {
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    const { user, dialog } = await openModal('수정');
    await user.clear(dialog.getByLabelText(/^이름/));
    await user.type(dialog.getByLabelText(/^이름/), '김농장');

    await user.click(dialog.getByRole('button', { name: '저장' }));

    expect(dialog.getByLabelText(/^수정 사유/)).toHaveAccessibleDescription(REQUIRED);
    expect(posts(sent, 'PATCH')).toHaveLength(0);

    await user.type(dialog.getByLabelText(/^수정 사유/), '이름 정정');
    await user.click(dialog.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(posts(sent, 'PATCH')).toHaveLength(1));
    expect(posts(sent, 'PATCH')[0]?.body).toEqual({ name: '김농장', reason: '이름 정정' });
  });

  it('[MEM-06] Given [정지], When 사유 모달에서 사유 없이 확인, Then 요청하지 않는다. 사유를 넣으면 POST /api/admin/members/{id}/suspend 본문에 reason이 있다', async () => {
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    const { user, dialog } = await openModal('정지');

    await user.click(dialog.getByRole('button', { name: '정지' }));

    expect(dialog.getByLabelText('정지 사유')).toHaveAccessibleDescription(REQUIRED);
    expect(posts(sent)).toHaveLength(0);

    await user.type(dialog.getByLabelText('정지 사유'), '신고 누적');
    await user.click(dialog.getByRole('button', { name: '정지' }));

    await waitFor(() => expect(posts(sent)).toHaveLength(1));
    expect(posts(sent)[0]).toMatchObject({
      url: '/api/admin/members/12/suspend',
      body: { reason: '신고 누적' },
    });
  });

  it.each<[string, string, components['schemas']['MemberAdminDetail'], boolean]>([
    ['정지', '정지', KIM, true],
    ['탈퇴 처리', '탈퇴 처리', KIM, true],
    ['해제', '해제', { ...KIM, status: 'SUSPENDED' }, false],
  ])(
    '[MEM-06] Given [%s] 모달, When 렌더, Then [%s] 버튼의 danger 색 여부는 %s다 (5절 확인 모달)',
    async (button, confirm, member, danger) => {
      enter(detailApi({ detail: () => json(200, member) }));
      const { dialog } = await openModal(button);

      const confirmButton = dialog.getByRole('button', { name: confirm });
      expect(confirmButton.getAttribute('data-variant') === 'destructive').toBe(danger);
    },
  );

  it('[MEM-11] Given 임시 비밀번호 발급 모달, When 렌더, Then 확인 버튼이 danger 색이 아니다', async () => {
    enter(detailApi());
    const { dialog } = await openModal('임시 비밀번호 발급');

    expect(dialog.getByRole('button', { name: '발급' })).not.toHaveAttribute(
      'data-variant',
      'destructive',
    );
  });

  it.each<[string, components['schemas']['MemberAdminDetail'], () => Promise<void>]>([
    [
      '정지',
      KIM,
      async () => {
        await confirmReason('정지', '정지 사유', '정지');
      },
    ],
    [
      '해제',
      { ...KIM, status: 'SUSPENDED' },
      async () => {
        await confirmReason('해제', '해제 사유', '해제', '소명 확인');
      },
    ],
    [
      '탈퇴 처리',
      KIM,
      async () => {
        await confirmReason('탈퇴 처리', '탈퇴 처리 사유', '탈퇴 처리', '본인 요청');
      },
    ],
    [
      '수정',
      KIM,
      async () => {
        const { user, dialog } = await openModal('수정');
        await user.type(dialog.getByLabelText(/^수정 사유/), '연락처 확인');
        await user.click(dialog.getByRole('button', { name: '저장' }));
      },
    ],
  ])(
    '[MEM-06] Given %s 성공, When 확인, Then 토스트 "처리했어요" 뒤 상세와 이력이 새로고침된다',
    async (_action, detail, act) => {
      const { fetchMock } = enter(detailApi({ detail: () => json(200, detail) }));

      await act();

      expect(await screen.findByText('처리했어요')).toBeVisible();
      await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
      await waitFor(() => expect(historyRequests(fetchMock)).toBe(2));
      await waitFor(() => expect(queryAnyDialog()).not.toBeInTheDocument());
    },
  );

  it('[PRV-02] Given 상세 응답의 phone이 전체 값이고 처리 응답의 phone이 `***-****-5678`, When [수정] 모달을 열고 제출, Then 입력 칸의 미리 채움은 상세의 전체 값이다. 가린 값이 요청 본문에 실리지 않는다', async () => {
    const sent: Sent[] = [];
    const masked = {
      ...KIM,
      phone: '***-****-5678',
    } satisfies components['schemas']['MemberAdminDetail'];
    const { fetchMock } = enter(detailApi({ sent, actions: { suspend: () => json(200, masked) } }));
    await loaded();

    await confirmReason('정지', '정지 사유', '정지', '신고 누적');
    expect(await screen.findByText('처리했어요')).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    await waitFor(() => expect(historyRequests(fetchMock)).toBe(2));
    await waitFor(() => expect(queryAnyDialog()).not.toBeInTheDocument());

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: '수정' }));
    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByLabelText(/^연락처/)).toHaveValue('010-1234-5678');
    await user.clear(dialog.getByLabelText(/^이름/));
    await user.type(dialog.getByLabelText(/^이름/), '김농장');
    await user.type(dialog.getByLabelText(/^수정 사유/), '이름 정정');
    await user.click(dialog.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(posts(sent, 'PATCH')).toHaveLength(1));
    expect(posts(sent, 'PATCH')[0]?.body).toEqual({ name: '김농장', reason: '이름 정정' });
    expect(JSON.stringify(posts(sent, 'PATCH')[0]?.body)).not.toContain('***-****-5678');
  });

  it('[MEM-06] Given GET /api/codes/REGION이 500, When [수정] 모달에서 [다시 시도] 클릭, Then 지역 선택 영역에 3절 5xx 문구가 보이고 다시 조회해 코드가 보인다', async () => {
    let regionRequests = 0;
    const base = detailApi();
    enter((request) => {
      if (request.method === 'GET' && request.url === '/api/codes/REGION') {
        regionRequests += 1;
        if (regionRequests <= 2) {
          return Promise.resolve(failure(500, 'INTERNAL_ERROR')());
        }
      }
      return base(request);
    });
    const { user, dialog } = await openModal('수정');

    const retry = await dialog.findByRole('button', { name: '다시 시도' }, { timeout: 3000 });
    expect(dialog.getByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    await user.click(retry);

    await user.click(dialog.getByRole('combobox', { name: /^지역(\(선택\))?$/ }));
    await screen.findByRole('option', { name: '경북' });
    expect(dialog.queryByRole('button', { name: '다시 시도' })).not.toBeInTheDocument();
  });

  it('[MEM-06] Given 정지가 500, When 사유를 넣고 확인, Then 토스트만 보이고 모달과 사유가 그대로다', async () => {
    enter(detailApi({ actions: { suspend: failure(500, 'INTERNAL_ERROR') } }));

    const { dialog } = await confirmReason('정지', '정지 사유', '정지', '신고 누적');

    expect(await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(dialog.getByLabelText('정지 사유')).toHaveValue('신고 누적');
  });

  it('[MEM-06] Given 수정이 500, When 사유를 넣고 [저장], Then 토스트만 보이고 모달과 사유가 그대로다', async () => {
    enter(detailApi({ update: failure(500, 'INTERNAL_ERROR') }));
    const { user, dialog } = await openModal('수정');

    await user.type(dialog.getByLabelText(/^수정 사유/), '연락처 확인');
    await user.click(dialog.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(dialog.getByLabelText(/^수정 사유/)).toHaveValue('연락처 확인');
  });

  it('[MEM-05] Given 받지 못한 일당 2건이 있는 회원, When [탈퇴 처리], Then 활동과 모달에 건수와 금액이 보이고 탈퇴 처리는 그대로 할 수 있다', async () => {
    const sent: Sent[] = [];
    const activity = {
      ...ACTIVITY,
      unpaidSettlementAsWorkerCount: 2,
      unpaidSettlementAsWorkerAmount: 240000,
    } satisfies components['schemas']['MemberActivity'];
    enter(detailApi({ detail: () => json(200, { ...KIM, activity }), sent }));
    await loaded();
    expect(fieldValue('받을 정산')).toBe('2');
    expect(fieldValue('받을 정산 금액')).toBe('240,000원');

    const { user, dialog } = await openModal('탈퇴 처리');

    expect(dialog.getByText(/받지 못한 일당이 2건, 240,000원 있어요\./)).toBeVisible();
    await user.type(dialog.getByLabelText('탈퇴 처리 사유'), '본인 요청');
    await user.click(dialog.getByRole('button', { name: '탈퇴 처리' }));
    await waitFor(() => expect(posts(sent)).toHaveLength(1));
  });

  it('[MEM-05] Given 받지 못한 일당이 없는 회원, When [탈퇴 처리], Then 모달에 일당 안내가 없다', async () => {
    enter(detailApi());

    const { dialog } = await openModal('탈퇴 처리');

    expect(dialog.getByText(/되돌릴 수 없어요\./)).toBeVisible();
    expect(dialog.queryByText(/받지 못한 일당/)).not.toBeInTheDocument();
  });

  it('[MEM-06] Given 탈퇴 처리가 409 WITHDRAW_BLOCKED, When 확인, Then 모달 안에 3절 문구가 보이고 /my/... 링크는 없다', async () => {
    enter(detailApi({ actions: { withdraw: failure(409, 'WITHDRAW_BLOCKED') } }));

    const { dialog } = await confirmReason('탈퇴 처리', '탈퇴 처리 사유', '탈퇴 처리', '본인 요청');

    expect(await dialog.findByText(MESSAGES.WITHDRAW_BLOCKED)).toBeVisible();
    expect(dialog.queryAllByRole('link')).toEqual([]);
  });

  it('[MEM-06] Given 탈퇴 처리가 409 WITHDRAW_BLOCKED, When 확인, Then 모달 안 안내가 남고 6절대로 상세와 이력이 새로고침된다', async () => {
    const { fetchMock } = enter(
      detailApi({ actions: { withdraw: failure(409, 'WITHDRAW_BLOCKED') } }),
    );

    const { dialog } = await confirmReason('탈퇴 처리', '탈퇴 처리 사유', '탈퇴 처리', '본인 요청');

    expect(await dialog.findByText(MESSAGES.WITHDRAW_BLOCKED)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    await waitFor(() => expect(historyRequests(fetchMock)).toBe(2));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('[MEM-06] Given 처리 요청이 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 상세가 새로고침된다', async () => {
    const { fetchMock } = enter(detailApi({ actions: { suspend: failure(409, 'INVALID_STATE') } }));

    await confirmReason('정지', '정지 사유', '정지');

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
  });

  it('[MEM-06] Given 처리 요청이 409 CONFLICT_RETRY, When 확인, Then 3절 토스트 뒤 새로고침되고 요청은 1회다', async () => {
    const sent: Sent[] = [];
    const { fetchMock } = enter(
      detailApi({ sent, actions: { suspend: failure(409, 'CONFLICT_RETRY') } }),
    );

    await confirmReason('정지', '정지 사유', '정지');

    expect(await screen.findByText(MESSAGES.CONFLICT_RETRY)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    expect(posts(sent)).toHaveLength(1);
  });
});

describe('회원 상세 /admin/members/:id 등급 지정', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function fillGrade(lockedUntil: string) {
    const { user, dialog } = await openModal('등급 지정');
    await choose(user, dialog.getByRole('combobox', { name: '등급' }), '최우수');
    fireEvent.change(dialog.getByLabelText('만료일'), { target: { value: lockedUntil } });
    await user.type(dialog.getByLabelText('지정 사유'), '우수 활동 확인');
    return { user, dialog };
  }

  it('[GRD-03] Given USER ACTIVE, When [등급 지정] 모달 열기, Then gradeCode, lockedUntil, reason 입력이 있다', async () => {
    enter(detailApi());
    const { dialog } = await openModal('등급 지정');

    expect(dialog.getByRole('combobox', { name: '등급' })).toBeVisible();
    expect(screen.getByRole('dialog').querySelector('[name="gradeCode"]')).not.toBeNull();
    expect(dialog.getByLabelText('만료일')).toHaveProperty('name', 'lockedUntil');
    expect(dialog.getByLabelText('지정 사유')).toHaveProperty('name', 'reason');
  });

  it('[GRD-03] Given lockedUntil이 todayKst()와 같음, When 제출, Then 요청하지 않고 "만료일은 오늘 다음 날 이후로 고르세요."다. 다음 날이면 통과한다 (PRD 10절 D5)', async () => {
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    const { user, dialog } = await fillGrade(todayKst());

    await user.click(dialog.getByRole('button', { name: '지정' }));

    expect(dialog.getByLabelText('만료일')).toHaveAccessibleDescription(
      '만료일은 오늘 다음 날 이후로 고르세요.',
    );
    expect(posts(sent, 'PUT')).toHaveLength(0);

    fireEvent.change(dialog.getByLabelText('만료일'), {
      target: { value: addDays(todayKst(), 1) },
    });
    await user.click(dialog.getByRole('button', { name: '지정' }));

    await waitFor(() => expect(posts(sent, 'PUT')).toHaveLength(1));
  });

  it("[GRD-03] Given 유효한 입력, When 제출, Then PUT /api/admin/members/{id}/grade 본문에 gradeCode, lockedUntil, reason이 있고 성공 뒤 토스트와 함께 ['admin', 'member', id]와 ['admin', 'memberHistory', id]가 무효화된다", async () => {
    const sent: Sent[] = [];
    const { client } = enter(detailApi({ sent }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const lockedUntil = addDays(todayKst(), 30);
    const { user, dialog } = await fillGrade(lockedUntil);

    await user.click(dialog.getByRole('button', { name: '지정' }));

    expect(await screen.findByText('처리했어요')).toBeVisible();
    expect(posts(sent, 'PUT')[0]?.body).toEqual({
      gradeCode: 'BEST',
      lockedUntil,
      reason: '우수 활동 확인',
    });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'member', 12] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'memberHistory', 12] });
  });

  it.each([
    ['gradeCode', '등급', '선택할 수 없는 값입니다. 목록에서 다시 고르세요.'],
    ['lockedUntil', '만료일', '선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.'],
  ])(
    '[GRD-03] Given 등급 지정이 400 INVALID_INPUT이고 fieldErrors에 %s, When 제출, Then 모달 안 그 입력 아래 서버 문구다',
    async (field, label, message) => {
      enter(detailApi({ grade: failure(400, 'INVALID_INPUT', [{ field, message }]) }));
      const { user, dialog } = await fillGrade(addDays(todayKst(), 30));

      await user.click(dialog.getByRole('button', { name: '지정' }));

      await waitFor(() =>
        expect(
          label === '등급'
            ? dialog.getByRole('combobox', { name: label })
            : dialog.getByLabelText(label),
        ).toHaveAccessibleDescription(message),
      );
    },
  );
});

describe('회원 상세 /admin/members/:id 임시 비밀번호 발급', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-11] Given [임시 비밀번호 발급], When 사유 없이 확인, Then 요청하지 않고 필수 문구다', async () => {
    const sent: Sent[] = [];
    enter(detailApi({ sent }));
    const { user, dialog } = await openModal('임시 비밀번호 발급');

    await user.click(dialog.getByRole('button', { name: '발급' }));

    expect(dialog.getByLabelText('발급 사유')).toHaveAccessibleDescription(REQUIRED);
    expect(posts(sent)).toHaveLength(0);
  });

  it('[MEM-11] Given 사유를 넣고 확인, When 성공, Then POST /api/admin/members/{id}/reset-password 본문에 reason이 있고 모달에 temporaryPassword, [복사], 4.21의 안내 문구가 보인다', async () => {
    const sent: Sent[] = [];
    enter(detailApi({ sent }));

    await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');

    expect(await screen.findByText(TEMPORARY_PASSWORD)).toBeVisible();
    const result = within(screen.getByRole('dialog'));
    expect(result.getByRole('button', { name: '복사' })).toBeVisible();
    expect(result.getByText(TEMPORARY_NOTICE)).toBeVisible();
    expect(posts(sent)[0]).toMatchObject({
      url: '/api/admin/members/12/reset-password',
      body: { reason: '비밀번호 분실 문의' },
    });
  });

  it('[MEM-11] Given 결과 모달, When 닫고 다시 엶, Then 임시 비밀번호가 보이지 않고 사유 입력부터다', async () => {
    const user = userEvent.setup();
    enter(detailApi());
    await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');
    await screen.findByText(TEMPORARY_PASSWORD);

    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '닫기' }));
    await chooseFromMenu(user, '임시 비밀번호 발급');

    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByLabelText('발급 사유')).toHaveValue('');
    expect(screen.queryByText(TEMPORARY_PASSWORD)).not.toBeInTheDocument();
  });

  it('[MEM-11] Given 발급이 409 INVALID_STATE, When 응답, Then 3절 문구 토스트 뒤 상세가 새로고침된다', async () => {
    const { fetchMock } = enter(
      detailApi({ actions: { 'reset-password': failure(409, 'INVALID_STATE') } }),
    );

    await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
  });

  it("[MEM-11] Given 발급 성공, When 응답, Then 토스트가 뜨지 않고 ['admin', 'member', id]와 ['admin', 'memberHistory', id]가 무효화된다", async () => {
    const { client, fetchMock } = enter(detailApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');

    await screen.findByText(TEMPORARY_PASSWORD);
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'member', 12] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'memberHistory', 12] });
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    expect(screen.queryByRole('region', { name: '알림' })).not.toBeInTheDocument();
  });

  it('[MEM-11] Given 발급 성공, When 결과 화면이 보이는 동안, Then mutation 캐시 어디에도 임시 비밀번호가 없다', async () => {
    const { client } = enter(detailApi());

    await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');

    expect(await screen.findByText(TEMPORARY_PASSWORD)).toBeVisible();
    const states = client
      .getMutationCache()
      .getAll()
      .map((mutation) => JSON.stringify(mutation.state));
    expect(states.filter((state) => state.includes(TEMPORARY_PASSWORD))).toEqual([]);
  });

  it.each<[string, () => void]>([
    [
      'navigator.clipboard가 없음(비보안 컨텍스트)',
      () => {
        Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true });
      },
    ],
    [
      'writeText가 거절',
      () => {
        Object.defineProperty(navigator, 'clipboard', {
          value: { writeText: () => Promise.reject(new Error('denied')) },
          configurable: true,
        });
      },
    ],
  ])(
    '[MEM-11] Given 결과 모달에서 %s, When [복사], Then "복사하지 못했어요. 임시 비밀번호를 직접 선택해 복사해 주세요." 토스트다',
    async (_case, breakClipboard) => {
      const user = userEvent.setup();
      enter(detailApi());
      await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');
      await screen.findByText(TEMPORARY_PASSWORD);
      breakClipboard();

      await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '복사' }));

      expect(await screen.findByText(COPY_FAILED)).toBeVisible();
    },
  );
});

describe('회원 상세 /admin/members/:id 재설정 요청', () => {
  const REQUESTED = {
    ...KIM,
    passwordResetRequestedAt: '2026-12-06T15:30:00+09:00',
  } satisfies components['schemas']['MemberAdminDetail'];
  const BANNER =
    '2026-12-06 15:30에 비밀번호 재설정을 요청했어요. 가입한 연락처로 본인인지 확인한 뒤 처리해 주세요.';
  const DISMISS_NOTICE = '무시하면 요청 표시가 사라져요. 회원이 다시 요청할 수 있어요.';

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  function requested(sent: Sent[] = []) {
    return detailApi({ detail: () => json(200, REQUESTED), sent });
  }

  async function openDismiss() {
    const user = userEvent.setup();
    await loaded();
    await user.click(screen.getByRole('button', { name: '요청 무시' }));
    const dialog = within(await screen.findByRole('dialog'));
    return { user, dialog };
  }

  async function dismissWith(reason: string) {
    const { user, dialog } = await openDismiss();
    await user.type(dialog.getByLabelText('무시 사유'), reason);
    await user.click(dialog.getByRole('button', { name: '무시' }));
  }

  it('[MEM-12] Given passwordResetRequestedAt이 있는 회원 상세, When 렌더, Then 배너와 [임시 비밀번호 발급], [요청 무시]가 보인다', async () => {
    enter(requested());
    await loaded();

    expect(screen.getByText(BANNER)).toBeVisible();
    expect(screen.getByRole('button', { name: '임시 비밀번호 발급' })).toBeVisible();
    expect(screen.getByRole('button', { name: '요청 무시' })).toBeVisible();
  });

  it('[MEM-12] Given passwordResetRequestedAt이 null인 회원 상세, When 렌더, Then 배너와 [요청 무시]가 없다', async () => {
    enter(detailApi({ detail: () => json(200, { ...KIM, passwordResetRequestedAt: null }) }));
    await loaded();

    expect(screen.queryByText(/비밀번호 재설정을 요청했어요/)).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '요청 무시' })).not.toBeInTheDocument();
  });

  it('[MEM-12] Given 요청이 있는 SUSPENDED 회원 상세, When 렌더, Then 정지 배너가 먼저, 재설정 요청 배너가 그 아래에 있다', async () => {
    enter(
      detailApi({
        detail: () => json(200, { ...REQUESTED, status: 'SUSPENDED' }),
      }),
    );
    await loaded();

    const suspended = screen.getByText(/정지된 회원이에요/);
    const reset = screen.getByText(BANNER);
    expect(
      suspended.compareDocumentPosition(reset) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('[MEM-12] Given 배너의 [임시 비밀번호 발급], When 누름, Then 4.21의 기존 발급 모달이 열리고 사유 없이 확인하면 요청하지 않고 필수 문구다', async () => {
    const sent: Sent[] = [];
    enter(requested(sent));
    const user = userEvent.setup();
    await loaded();

    await user.click(screen.getByRole('button', { name: '임시 비밀번호 발급' }));
    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByText('임시 비밀번호를 발급할까요?')).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '발급' }));

    expect(dialog.getByLabelText('발급 사유')).toHaveAccessibleDescription(REQUIRED);
    expect(posts(sent)).toHaveLength(0);
  });

  it('[MEM-12] Given [요청 무시], When 사유 없이 확인, Then 요청하지 않고 필수 문구다', async () => {
    const sent: Sent[] = [];
    enter(requested(sent));
    const { user, dialog } = await openDismiss();

    await user.click(dialog.getByRole('button', { name: '무시' }));

    expect(dialog.getByLabelText('무시 사유')).toHaveAccessibleDescription(REQUIRED);
    expect(posts(sent, 'DELETE')).toHaveLength(0);
  });

  it('[MEM-12] Given 사유를 넣고 확인, When 성공, Then DELETE /api/admin/members/{id}/password-reset-request 본문에 reason이 있고 토스트 "처리했어요"가 뜬다', async () => {
    const sent: Sent[] = [];
    enter(requested(sent));

    await dismissWith('본인 확인 실패');

    expect(await screen.findByText('처리했어요')).toBeVisible();
    expect(posts(sent, 'DELETE')[0]).toMatchObject({
      url: '/api/admin/members/12/password-reset-request',
      body: { reason: '본인 확인 실패' },
    });
  });

  it('[MEM-12] Given [요청 무시] 모달, When 렌더, Then 제목, 안내, 사유 라벨, 버튼 [무시]가 보인다', async () => {
    enter(requested());
    const { dialog } = await openDismiss();

    expect(dialog.getByText('재설정 요청을 무시할까요?')).toBeVisible();
    expect(dialog.getByText(DISMISS_NOTICE)).toBeVisible();
    expect(dialog.getByLabelText('무시 사유')).toBeVisible();
    expect(dialog.getByRole('button', { name: '무시' })).toBeVisible();
    expect(dialog.getByRole('button', { name: '무시' })).not.toHaveAttribute(
      'data-variant',
      'destructive',
    );
  });

  it('[MEM-12] Given 요청 무시가 409 INVALID_STATE, When 응답, Then 3절 문구 토스트 뒤 상세가 새로고침된다', async () => {
    const { fetchMock } = enter(
      detailApi({
        detail: () => json(200, REQUESTED),
        dismiss: failure(409, 'INVALID_STATE'),
      }),
    );

    await dismissWith('본인 확인 실패');

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
  });

  it("[MEM-12] Given 요청 무시 성공, When 응답, Then ['admin', 'members'], ['admin', 'member', id], ['admin', 'memberHistory', id]가 무효화된다", async () => {
    const { client } = enter(requested());
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await dismissWith('본인 확인 실패');

    expect(await screen.findByText('처리했어요')).toBeVisible();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'members'] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'member', 12] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'memberHistory', 12] });
  });

  it("[MEM-12] Given 임시 비밀번호 발급 성공, When 응답, Then ['admin', 'members']도 무효화된다", async () => {
    const { client } = enter(detailApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await confirmReason('임시 비밀번호 발급', '발급 사유', '발급', '비밀번호 분실 문의');

    await screen.findByText(TEMPORARY_PASSWORD);
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'members'] });
  });

  it('[MEM-12] Given 회원 상세, When 렌더, Then 기본 정보에 "재설정 요청" 라벨이 있고 값이 없으면 "-"다', async () => {
    enter(detailApi());
    await loaded();

    expect(fieldValue('재설정 요청')).toBe('-');
  });

  it('[MEM-12] Given passwordResetRequestedAt이 있는 회원, When 렌더, Then 기본 정보의 "재설정 요청"이 YYYY-MM-DD HH:mm이다', async () => {
    enter(requested());
    await loaded();

    expect(fieldValue('재설정 요청')).toBe('2026-12-06 15:30');
  });
});

describe('회원 상세 /admin/members/:id 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-06] Given 받은 회원 정보, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(detailApi());
    await loaded();

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByRole('heading', { name: '김농부' })).toBeVisible();
  });
});
