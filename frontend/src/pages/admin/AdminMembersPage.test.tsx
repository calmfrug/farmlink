import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { choose } from './selector';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  currentLocation,
  flushQueryNotifications,
  GoBackButton,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import { codeItem } from '../../testing/codes';

const KIM = {
  id: 12,
  email: 'kim@example.com',
  name: '김농부',
  phone: '010-1234-5678',
  regionCode: '47',
  regionName: '경북',
  memberType: 'USER',
  status: 'SUSPENDED',
  gradeCode: 'GOOD',
  gradeName: '우수',
  gradeLockedUntil: null,
  createdAt: '2026-11-03T09:00:00+09:00',
  withdrawnAt: null,
  termsAgreedAt: '2026-11-03T09:00:00+09:00',
  privacyAgreedAt: '2026-11-03T09:00:00+09:00',
  loginFailCount: 0,
  loginLockedUntil: null,
  otpFailCount: 0,
  otpLockedUntil: null,
  activity: null,
} satisfies components['schemas']['MemberAdminDetail'];

const OPERATOR = {
  ...KIM,
  id: 2,
  email: 'operator@example.com',
  name: '운영자',
  phone: null,
  regionCode: null,
  regionName: null,
  memberType: 'ADMIN',
  status: 'ACTIVE',
  gradeCode: null,
  gradeName: null,
  createdAt: '2026-10-01T10:00:00+09:00',
  termsAgreedAt: null,
  privacyAgreedAt: null,
} satisfies components['schemas']['MemberAdminDetail'];

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const EMAIL_MESSAGE = '이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.';
const EMPTY_MESSAGE = '조건에 맞는 회원이 없어요.';
const DUPLICATE_EMAIL = '이미 가입된 이메일입니다.';
const GENERIC_MESSAGE = '잠시 문제가 생겼어요. 다시 시도해 주세요.';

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

function membersApi({
  members = [KIM, OPERATOR],
  create = () => json(201, { ...KIM, id: 7, status: 'ACTIVE', gradeCode: 'SPROUT' }),
  sent = [],
}: {
  members?: readonly components['schemas']['MemberAdminDetail'][];
  create?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/admin/members')) {
      sent.push(request);
      return Promise.resolve(json(200, page(members)));
    }
    if (method === 'POST' && url === '/api/admin/members') {
      sent.push(request);
      return Promise.resolve(create());
    }
    if (method === 'GET' && url === '/api/admin/members/7') {
      return Promise.resolve(json(200, { ...KIM, id: 7 }));
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/members/7/history')) {
      return Promise.resolve(json(200, page([])));
    }
    if (method === 'GET' && url === '/api/codes/REGION') {
      return Promise.resolve(json(200, [codeItem('REGION', '47', '경북')]));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/admin/members', session: Session = 'ADMIN') {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

function listParams(sent: readonly Sent[]): Record<string, string>[] {
  return sent
    .filter((request) => request.method === 'GET')
    .map((request) => Object.fromEntries(new URL(request.url, 'http://localhost').searchParams));
}

async function row(name: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name });
  const tableRow = link.closest('tr');
  if (tableRow === null) {
    throw new Error(`${name} 행이 없습니다.`);
  }
  return tableRow;
}

async function openCreate() {
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: '회원 등록' }));
  const dialog = within(await screen.findByRole('dialog'));
  return { user, dialog };
}

type CreateInput = { region?: string };

async function fillCreate({ region }: CreateInput = {}) {
  const { user, dialog } = await openCreate();
  await user.type(dialog.getByLabelText('이메일'), 'new@example.com');
  await user.type(dialog.getByLabelText('비밀번호'), 'farm1234!');
  await user.type(dialog.getByLabelText('이름'), '박새싹');
  await user.type(dialog.getByLabelText('연락처'), '010-2222-3333');
  await choose(user, dialog.getByRole('combobox', { name: '회원 유형' }), '일반회원');
  await user.type(dialog.getByLabelText('등록 사유'), '현장 등록 요청');
  if (region !== undefined) {
    await choose(user, dialog.getByRole('combobox', { name: /^지역(\(선택\))?$/ }), region);
  }
  return { user, dialog };
}

describe('회원 목록 /admin/members', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-06] Given MemberAdminDetail 목록, When 렌더, Then 행에 id, email, name(/admin/members/:id 링크), memberType 라벨, status 배지, gradeCode 배지, createdAt이 보인다', async () => {
    enter(membersApi());
    const cells = within(await row('김농부'));

    expect(cells.getByText('12')).toBeVisible();
    expect(cells.getByText('kim@example.com')).toBeVisible();
    expect(cells.getByRole('link', { name: '김농부' })).toHaveAttribute(
      'href',
      '/admin/members/12',
    );
    expect(cells.getByText('일반회원')).toBeVisible();
    expect(cells.getByText('정지')).toBeVisible();
    expect(cells.getByText('우수')).toBeVisible();
    expect(cells.getByText('2026-11-03')).toBeVisible();
  });

  it('[MEM-06] Given gradeCode null(관리자), When 렌더, Then 등급 칸이 "-"다', async () => {
    enter(membersApi());
    const cells = within(await row('운영자'));
    const header = screen.getAllByRole('columnheader').map((cell) => cell.textContent);

    expect(cells.getByText('관리자')).toBeVisible();
    expect(cells.getAllByRole('cell')[header.indexOf('등급')]).toHaveTextContent(/^-$/);
  });

  it('[MEM-06] Given URL keyword=kim&status=SUSPENDED&gradeCode=GOOD&memberType=USER&page=2, When 렌더, Then GET /api/admin/members에 같은 키와 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(
      membersApi({ sent }),
      '/admin/members?keyword=kim&status=SUSPENDED&gradeCode=GOOD&memberType=USER&page=2',
    );

    await row('김농부');

    expect(listParams(sent)).toEqual([
      { keyword: 'kim', status: 'SUSPENDED', gradeCode: 'GOOD', memberType: 'USER', page: '1' },
    ]);
  });

  it('[MEM-06] Given 필터 변경, When 적용, Then page가 1이 된다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(membersApi({ sent }), '/admin/members?page=3');
    await row('김농부');
    const filters = within(screen.getByRole('form', { name: '회원 검색' }));

    await choose(user, filters.getByRole('combobox', { name: '상태' }), '정상');
    await user.type(filters.getByLabelText('검색어'), 'kim');
    await user.click(filters.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(currentLocation()).toBe('/admin/members?keyword=kim&status=ACTIVE'));
    await waitFor(() =>
      expect(listParams(sent).at(-1)).toEqual({ keyword: 'kim', status: 'ACTIVE', page: '0' }),
    );
    expect(listParams(sent)[0]).toEqual({ page: '2' });
  });

  it('[MEM-12] Given 관리자 회원 목록, When "재설정 요청만 보기"를 체크하고 [검색], Then URL에 resetRequested=true이고 요청이 resetRequested=true를 보낸다. 해제하면 키가 빠진다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(membersApi({ sent }));
    await row('김농부');
    const filters = within(screen.getByRole('form', { name: '회원 검색' }));

    await user.click(filters.getByLabelText('재설정 요청만 보기'));
    await user.click(filters.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(currentLocation()).toBe('/admin/members?resetRequested=true'));
    await waitFor(() =>
      expect(listParams(sent).at(-1)).toEqual({ resetRequested: 'true', page: '0' }),
    );
    const checked = screen.getByLabelText('재설정 요청만 보기');
    expect(checked).toBeChecked();

    await user.click(checked);
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(currentLocation()).toBe('/admin/members'));
    await waitFor(() => expect(listParams(sent).at(-1)).toEqual({ page: '0' }));
  });

  it('[MEM-12] Given passwordResetRequestedAt이 있는 행과 null인 행, When 렌더, Then 앞의 행은 "요청" 배지와 YYYY-MM-DD HH:mm, 뒤의 행은 "-"다', async () => {
    enter(
      membersApi({
        members: [
          { ...KIM, passwordResetRequestedAt: '2026-12-06T15:30:00+09:00' },
          { ...OPERATOR, passwordResetRequestedAt: null },
        ],
      }),
    );

    const requested = within(await row('김농부'));
    const none = within(await row('운영자'));

    expect(screen.getByRole('columnheader', { name: '재설정 요청' })).toBeVisible();
    expect(requested.getByText('요청')).toBeVisible();
    expect(requested.getByText('2026-12-06 15:30')).toBeVisible();
    expect(none.queryByText('요청')).not.toBeInTheDocument();
    expect(none.getAllByText('-').length).toBeGreaterThan(0);
    const cells = none.getAllByRole('cell');
    expect(cells.at(-1)).toHaveTextContent('-');
  });

  it('[MEM-06] Given 0건, When 렌더, Then "조건에 맞는 회원이 없어요."다', async () => {
    enter(membersApi({ members: [] }));

    expect(await screen.findByText(EMPTY_MESSAGE)).toBeVisible();
  });

  it('[MEM-06] Given USER, When /admin/members 진입, Then 권한 없음 화면이다', async () => {
    const { fetchMock } = enter(membersApi(), '/admin/members', 'USER');

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(requestsOf(fetchMock).some((request) => request.includes('/api/admin/'))).toBe(false);
  });
});

describe('관리자 사이드바 /admin/members', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given ADMIN, When /admin/members 렌더, Then 관리자 메뉴에서 "회원 목록"이 현재 쪽이다', async () => {
    enter(membersApi());

    const sidebar = await screen.findByRole('navigation', { name: '관리자 메뉴' });

    expect(within(sidebar).getByRole('link', { name: '회원 목록' })).toHaveAttribute(
      'aria-current',
      'page',
    );
  });
});

describe('회원 등록 모달 /admin/members', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it.each<[string, CreateInput, Record<string, string>]>([
    ['지역을 고르지 않음', {}, {}],
    ['지역을 고름', { region: '경북' }, { regionCode: '47' }],
  ])(
    '[MEM-07] Given [회원 등록] 모달(%s), When email, password, name, phone, memberType, reason을 채워 제출, Then POST /api/admin/members 본문에 그 값이 있고 regionCode는 고른 경우에만 있다',
    async (_case, input, region) => {
      const sent: Sent[] = [];
      enter(membersApi({ sent }));
      const { user, dialog } = await fillCreate(input);

      await user.click(dialog.getByRole('button', { name: '등록' }));

      await waitFor(() =>
        expect(sent.filter((request) => request.method === 'POST')).toHaveLength(1),
      );
      expect(sent.find((request) => request.method === 'POST')?.body).toEqual({
        email: 'new@example.com',
        password: 'farm1234!',
        name: '박새싹',
        phone: '010-2222-3333',
        memberType: 'USER',
        reason: '현장 등록 요청',
        ...region,
      });
    },
  );

  it('[MEM-07] Given memberType이나 reason이 비어 있음, When 제출, Then 요청하지 않고 필수 문구다', async () => {
    const sent: Sent[] = [];
    enter(membersApi({ sent }));
    const { user, dialog } = await openCreate();
    await user.type(dialog.getByLabelText('이메일'), 'new@example.com');
    await user.type(dialog.getByLabelText('비밀번호'), 'farm1234!');
    await user.type(dialog.getByLabelText('이름'), '박새싹');
    await user.type(dialog.getByLabelText('연락처'), '010-2222-3333');

    await user.click(dialog.getByRole('button', { name: '등록' }));

    expect(dialog.getByRole('combobox', { name: '회원 유형' })).toHaveAccessibleDescription(
      REQUIRED,
    );
    expect(dialog.getByLabelText('등록 사유')).toHaveAccessibleDescription(REQUIRED);
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
  });

  it('[MEM-07] Given 회원 등록 모달, When 열림, Then 비밀번호 입력에 처음 로그인할 때 바꿔야 한다는 안내가 있다', async () => {
    enter(membersApi());
    const { dialog } = await openCreate();

    expect(dialog.getByLabelText('비밀번호')).toHaveAccessibleDescription(
      '회원이 처음 로그인하면 새 비밀번호로 바꿔야 해요.',
    );
  });

  it('[MEM-07] Given email 형식 위반, When blur, Then 5절 email 문구다', async () => {
    enter(membersApi());
    const { user, dialog } = await openCreate();

    await user.type(dialog.getByLabelText('이메일'), 'kim@');
    await user.tab();

    expect(dialog.getByLabelText('이메일')).toHaveAccessibleDescription(EMAIL_MESSAGE);
  });

  it("[MEM-07] Given 등록 성공(응답 id 7), When 제출, Then 모달이 닫히고 토스트 \"회원을 등록했어요\" 뒤 /admin/members/7로 이동하고 ['admin', 'members']가 무효화된다", async () => {
    const { client } = enter(membersApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const { user, dialog } = await fillCreate();

    await user.click(dialog.getByRole('button', { name: '등록' }));

    expect(await screen.findByText('회원을 등록했어요')).toBeVisible();
    await waitFor(() => expect(currentLocation()).toBe('/admin/members/7'));
    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'members'] });
  });

  it('[MEM-07] Given 등록이 409 DUPLICATE이고 fieldErrors에 email, When 제출, Then 모달 안 email 아래 서버 문구이고 입력값이 유지된다', async () => {
    enter(
      membersApi({
        create: () =>
          json(409, {
            code: 'DUPLICATE',
            message: '',
            fieldErrors: [{ field: 'email', message: DUPLICATE_EMAIL }],
          }),
      }),
    );
    const { user, dialog } = await fillCreate();

    await user.click(dialog.getByRole('button', { name: '등록' }));

    await waitFor(() =>
      expect(dialog.getByLabelText('이메일')).toHaveAccessibleDescription(DUPLICATE_EMAIL),
    );
    expect(dialog.getByLabelText('이메일')).toHaveValue('new@example.com');
    expect(dialog.getByLabelText('등록 사유')).toHaveValue('현장 등록 요청');
    expect(currentLocation()).toBe('/admin/members');
  });

  it('[MEM-07] Given 등록이 409 DUPLICATE이고 fieldErrors에 email, When 제출, Then 요청이 끝난 뒤 email 입력에 포커스가 있다', async () => {
    enter(
      membersApi({
        create: () =>
          json(409, {
            code: 'DUPLICATE',
            message: '',
            fieldErrors: [{ field: 'email', message: DUPLICATE_EMAIL }],
          }),
      }),
    );
    const { user, dialog } = await fillCreate();

    await user.click(dialog.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(dialog.getByLabelText('이메일')).toHaveFocus());
  });

  it('[MEM-07] Given 등록이 500, When 제출, Then 3절 오류 토스트가 1개만 뜬다', async () => {
    enter(
      membersApi({
        create: () => json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      }),
    );
    const { user, dialog } = await fillCreate();

    await user.click(dialog.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(screen.getAllByRole('alert')[0]).toHaveTextContent(GENERIC_MESSAGE));
    await flushQueryNotifications();
    const alerts = screen.getAllByRole('alert');
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toHaveTextContent(GENERIC_MESSAGE);
  });

  it('[MEM-07] Given GET /api/codes/REGION이 500, When 등록 모달을 열고 [다시 시도] 클릭, Then 지역 선택 영역에 3절 5xx 문구가 보이고 다시 조회해 코드가 보인다', async () => {
    let regionRequests = 0;
    const base = membersApi();
    enter((request) => {
      if (request.method === 'GET' && request.url === '/api/codes/REGION') {
        regionRequests += 1;
        if (regionRequests <= 2) {
          return Promise.resolve(
            json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
          );
        }
      }
      return base(request);
    });
    const { user, dialog } = await openCreate();

    const retry = await dialog.findByRole('button', { name: '다시 시도' }, { timeout: 3000 });
    expect(dialog.getByText(GENERIC_MESSAGE)).toBeVisible();
    await user.click(retry);

    await user.click(dialog.getByRole('combobox', { name: /^지역(\(선택\))?$/ }));
    await screen.findByRole('option', { name: '경북' });
    expect(dialog.queryByRole('button', { name: '다시 시도' })).not.toBeInTheDocument();
  });
});

describe('관리자 회원 엑셀', () => {
  const saved: string[] = [];

  function withExcel(excel: () => Response): ApiHandler {
    const base = membersApi();
    return (request) => {
      if (request.method === 'GET' && request.url.startsWith('/api/admin/members/excel')) {
        return Promise.resolve(excel());
      }
      return base(request);
    };
  }

  function okExcel(): Response {
    return new Response('xlsx-bytes', {
      status: 200,
      headers: { 'Content-Disposition': 'attachment; filename="farmlink-members-20261212.xlsx"' },
    });
  }

  beforeEach(() => {
    saved.length = 0;
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:x');
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      saved.push(this.download);
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('[ADM-03] Given /admin/members URL keyword=kim&status=ACTIVE, When [엑셀], Then 같은 조건으로 GET /api/admin/members/excel을 부르고 page는 보내지 않는다', async () => {
    const { fetchMock } = enter(
      withExcel(okExcel),
      '/admin/members?keyword=kim&status=ACTIVE&page=3',
    );
    const user = userEvent.setup();

    await user.click(await screen.findByRole('button', { name: '엑셀' }));

    await waitFor(() => expect(saved).toEqual(['farmlink-members-20261212.xlsx']));
    const line = requestsOf(fetchMock).find((request) => request.includes('/members/excel'));
    expect(line?.startsWith('GET /api/admin/members/excel?')).toBe(true);
    expect(Object.fromEntries(new URLSearchParams(line?.split('?')[1] ?? ''))).toEqual({
      keyword: 'kim',
      status: 'ACTIVE',
    });
  });

  it('[MEM-12] Given resetRequested=true인 URL, When 엑셀 링크 확인, Then 같은 resetRequested=true가 쿼리에 있다', async () => {
    const { fetchMock } = enter(withExcel(okExcel), '/admin/members?resetRequested=true');
    const user = userEvent.setup();

    await user.click(await screen.findByRole('button', { name: '엑셀' }));

    await waitFor(() => expect(saved).toHaveLength(1));
    const line = requestsOf(fetchMock).find((request) => request.includes('/members/excel'));
    expect(Object.fromEntries(new URLSearchParams(line?.split('?')[1] ?? ''))).toEqual({
      resetRequested: 'true',
    });
  });

  it('[ADM-03] Given 회원 엑셀이 409 TOO_MANY_ROWS, When [엑셀], Then TOO_MANY_ROWS 토스트와 필터 영역 강조다', async () => {
    enter(
      withExcel(() => json(409, { code: 'TOO_MANY_ROWS', message: '', fieldErrors: [] })),
      '/admin/members?keyword=kim',
    );
    const user = userEvent.setup();
    const filters = await screen.findByRole('form', { name: '회원 검색' });

    await user.click(await screen.findByRole('button', { name: '엑셀' }));

    expect(
      await screen.findByText('엑셀로 받을 수 있는 행 수를 넘었어요. 조건을 좁혀 주세요.'),
    ).toBeVisible();
    expect(filters).toHaveAttribute('data-highlighted', 'true');
    expect(saved).toEqual([]);
  });

  it('[ADM-03] Given TOO_MANY_ROWS 강조 중, When 검색 제출 없이 URL 검색 조건이 바뀜, Then 강조가 풀린다', async () => {
    renderAt({
      path: '/admin/members?keyword=kim',
      session: 'ADMIN',
      routes: (
        <>
          <AppRoutes />
          <GoBackButton to="/admin/members?keyword=lee" />
        </>
      ),
      handle: withExcel(() => json(409, { code: 'TOO_MANY_ROWS', message: '', fieldErrors: [] })),
    });
    const user = userEvent.setup();
    const filters = await screen.findByRole('form', { name: '회원 검색' });
    await user.click(await screen.findByRole('button', { name: '엑셀' }));
    await waitFor(() => expect(filters).toHaveAttribute('data-highlighted', 'true'));

    await user.click(screen.getByRole('button', { name: '주소 이동' }));

    await waitFor(() =>
      expect(screen.getByRole('form', { name: '회원 검색' })).not.toHaveAttribute(
        'data-highlighted',
      ),
    );
  });
  it('(ID 없음) Given 회원 목록, When 2쪽을 받는 중, Then 이전 행이 남고 aria-busy와 "불러오는 중이에요."가 보이며 도착하면 새 행으로 바뀐다', async () => {
    const user = userEvent.setup();
    let release: () => void = vi.fn();
    const base = membersApi();
    let calls = 0;
    enter((request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/admin/members')) {
        calls += 1;
        if (calls === 1) {
          return Promise.resolve(json(200, { ...page([KIM]), totalElements: 41, totalPages: 3 }));
        }
        return new Promise((resolve) => {
          release = () =>
            resolve(json(200, { ...page([OPERATOR]), totalElements: 41, totalPages: 3 }));
        });
      }
      return base(request);
    });
    await row(KIM.name);

    await user.click(await screen.findByRole('button', { name: '2 페이지로 이동' }));

    expect(await screen.findByText('불러오는 중이에요.')).toBeVisible();
    expect(
      screen.getByRole('link', { name: KIM.name }).closest('[aria-busy="true"]'),
    ).not.toBeNull();
    release();
    expect(await screen.findByRole('link', { name: OPERATOR.name })).toBeVisible();
    expect(screen.queryByRole('link', { name: KIM.name })).not.toBeInTheDocument();
    expect(screen.queryByText('불러오는 중이에요.')).not.toBeInTheDocument();
  });
});

describe('회원 목록 /admin/members 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-06] Given 받은 회원 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(membersApi());
    await row('김농부');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row('김농부')).toBeVisible();
  });
});
