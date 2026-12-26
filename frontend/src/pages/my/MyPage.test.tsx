import { act, cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, setNavigator } from '../../api/client';
import { meQueryKey } from '../../api/queryClient';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  type ResponseBody,
  currentLocation,
  expireSession,
  flushQueryNotifications,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';

const PASSWORD_MESSAGE =
  '비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.';
const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const MISMATCH = '비밀번호가 일치하지 않습니다.';
const PASSWORD_HINT = '8~64자, 영문과 숫자를 모두 넣어 주세요. 공백과 한글은 쓸 수 없어요.';
const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';
const WITHDRAW_BLOCKED =
  '진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없어요. 아래 화면에서 먼저 정리해 주세요.';
const WITHDRAW_NOTICE =
  '탈퇴하면 이메일, 이름, 연락처를 지워요. 되돌릴 수 없어요. 지원, 정산, 평가 이력은 남아요. 받지 못한 일당이 있으면 먼저 받아 두세요. 탈퇴하면 정산을 볼 수 없고 구인자가 연락할 수 없어요.';

const REGIONS = [
  { groupCode: 'REGION', code: '46', codeName: '전남', sortOrder: 1, useYn: 'Y' },
  { groupCode: 'REGION', code: '47', codeName: '경북', sortOrder: 2, useYn: 'Y' },
] satisfies components['schemas']['CodeItem'][];

const USER_ME = {
  id: 1,
  email: 'farmer@example.com',
  name: '김농부',
  phone: '010-1234-5678',
  regionCode: '46',
  regionName: '전남',
  memberType: 'USER',
  status: 'ACTIVE',
  gradeCode: 'GOOD',
  gradeName: '우수',
  gradeLockedUntil: null,
  createdAt: '2026-03-01T09:00:00+09:00',
  passwordChangeRequired: false,
  otpSetupRequired: false,
} satisfies components['schemas']['MemberMe'];

const ADMIN_ME = {
  id: 2,
  email: 'admin@example.com',
  name: '관리자',
  phone: null,
  regionCode: null,
  memberType: 'ADMIN',
  status: 'ACTIVE',
  gradeCode: null,
  gradeName: null,
  gradeLockedUntil: null,
  createdAt: '2026-03-01T09:00:00+09:00',
  passwordChangeRequired: false,
  otpSetupRequired: false,
} satisfies components['schemas']['MemberMe'];

const HISTORY = [
  {
    id: 7,
    beforeGrade: 'NORMAL',
    afterGrade: 'GOOD',
    changeType: 'AUTO',
    reason: null,
    lockedUntil: null,
    createdAt: '2026-05-01T00:30:00+09:00',
  },
  {
    id: 9,
    beforeGrade: 'GOOD',
    afterGrade: 'BEST',
    changeType: 'MANUAL',
    reason: '우수 활동 인정',
    lockedUntil: '2026-06-30',
    createdAt: '2026-05-10T14:05:00+09:00',
  },
] satisfies components['schemas']['GradeHistoryItem'][];

const PROGRESS = {
  gradeCode: 'NORMAL',
  gradeName: '일반',
  gradeLockedUntil: null,
  completedCount: 4,
  avgRating: 4.2,
  penalty: 1,
  current: {
    gradeCode: 'NORMAL',
    gradeName: '일반',
    minCompleted: 0,
    minRating: null,
    maxPenalty: null,
  },
  next: { gradeCode: 'GOOD', gradeName: '우수', minCompleted: 5, minRating: 4, maxPenalty: 2 },
  nextMet: { completed: false, rating: true, penalty: true },
} satisfies components['schemas']['GradeProgress'];

type Answer = () => Promise<Response>;

const ok =
  (status: number, body: ResponseBody): Answer =>
  () =>
    Promise.resolve(json(status, body));

const noContent: Answer = () => Promise.resolve(new Response(null, { status: 204 }));

function failure(
  status: number,
  code: ErrorCode,
  fieldErrors: { field: string; message: string }[] = [],
): Answer {
  return ok(status, { code, message: '', fieldErrors });
}

function historyPage(
  content: components['schemas']['GradeHistoryItem'][],
  totalPages = content.length === 0 ? 0 : 1,
) {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages };
}

function myPageApi({
  me = USER_ME,
  history = ok(200, historyPage([])),
  progress = ok(200, PROGRESS),
  update = ok(200, USER_ME),
  password = noContent,
  withdraw = noContent,
}: {
  me?: components['schemas']['MemberMe'];
  history?: Answer;
  progress?: Answer;
  update?: Answer;
  password?: Answer;
  withdraw?: Answer;
} = {}) {
  const bodies: Record<'update' | 'password' | 'withdraw', unknown[]> = {
    update: [],
    password: [],
    withdraw: [],
  };
  const handle: ApiHandler = ({ method, url, body }) => {
    if (method === 'GET' && url === '/api/members/me') {
      return ok(200, me)();
    }
    if (method === 'GET' && url === '/api/codes/REGION') {
      return ok(200, REGIONS)();
    }
    if (method === 'GET' && url.startsWith('/api/members/me/grade-history')) {
      return history();
    }
    if (method === 'GET' && url === '/api/members/me/grade-progress') {
      return progress();
    }
    if (method === 'PATCH' && url === '/api/members/me') {
      bodies.update.push(body);
      return update();
    }
    if (method === 'PATCH' && url === '/api/members/me/password') {
      bodies.password.push(body);
      return password();
    }
    if (method === 'DELETE' && url === '/api/members/me') {
      bodies.withdraw.push(body);
      return withdraw();
    }
    return undefined;
  };
  return { handle, bodies };
}

function enter(
  handle: ApiHandler,
  { path = '/my', session = 'USER' }: { path?: string; session?: Session } = {},
) {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

async function openHistory(user = userEvent.setup()): Promise<HTMLElement> {
  const grade = await region('등급');
  await user.click(within(grade).getByText('등급 이력'));
  return grade;
}

function region(name: string) {
  return screen.findByRole('region', { name });
}

describe('마이페이지 정보·비밀번호', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-03] Given USER me, When /my 렌더, Then email은 읽기 전용이고 name, phone, regionCode 입력에 현재 값이 채워져 있다', async () => {
    enter(myPageApi().handle);

    const info = await region('내 정보');

    const email = within(info).getByLabelText('이메일');
    expect(email).toHaveValue('farmer@example.com');
    expect(email).toHaveAttribute('readonly');
    expect(within(info).getByLabelText(/^이름/)).toHaveValue('김농부');
    expect(within(info).getByLabelText('연락처')).toHaveValue('010-1234-5678');
    await waitFor(() =>
      expect(within(info).getByRole('combobox', { name: '지역' })).toHaveTextContent('전남'),
    );
  });

  it('[MEM-03] Given 입력 가능한 이름, 연락처, 지역 중 필수는 이름 하나(연락처는 비우면 null이라 선택), When /my 렌더, Then 이름에만 *가 붙고 "선택"은 없다', async () => {
    enter(myPageApi().handle);

    const info = await region('내 정보');

    expect(within(info).getByLabelText(/^이름/)).toBeRequired();
    expect(within(info).getByLabelText('연락처')).not.toBeRequired();
    expect(within(info).getAllByText('필수')).toHaveLength(1);
    expect(within(info).queryByText('선택')).not.toBeInTheDocument();
  });

  it('[MEM-03] Given name만 바꿈, When [저장], Then PATCH /api/members/me 본문에 name만 있고 토스트 "저장했어요" 뒤 [\'me\']가 무효화된다', async () => {
    const { handle, bodies } = myPageApi();
    const { client } = enter(handle);
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const user = userEvent.setup();
    const info = await region('내 정보');
    await waitFor(() =>
      expect(within(info).getByRole('combobox', { name: '지역' })).toHaveTextContent('전남'),
    );

    await user.clear(within(info).getByLabelText(/^이름/));
    await user.type(within(info).getByLabelText(/^이름/), '박농부');
    await user.click(within(info).getByRole('button', { name: '저장' }));

    expect(await screen.findByText('저장했어요')).toBeVisible();
    expect(bodies.update).toEqual([{ name: '박농부' }]);
    expect(invalidate).toHaveBeenCalledWith({ queryKey: meQueryKey });
  });

  it('(ID 없음) Given 마이페이지에서 이름을 바꾼 상태, When 다른 메뉴로 이동, Then "수정을 그만할까요?" 창이 뜬다', async () => {
    const { handle } = myPageApi();
    enter(handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    await user.type(within(info).getByLabelText(/^이름/), '2');

    await user.click(screen.getByRole('link', { name: '일자리' }));

    const dialog = await screen.findByRole('alertdialog', { name: '수정을 그만할까요?' });
    expect(currentLocation()).toBe('/my');
    await user.click(within(dialog).getByRole('button', { name: '나가기' }));
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('(ID 없음) Given 이름과 비밀번호를 쓰는 중, When 401로 로그인 화면에 감, Then 브라우저 저장소에 아무것도 넣지 않는다', async () => {
    const page = enter(myPageApi().handle);
    const user = userEvent.setup();
    await user.type(within(await region('내 정보')).getByLabelText(/^이름/), '2');
    const section = within(await region('비밀번호 변경'));
    await user.type(section.getByLabelText('현재 비밀번호'), 'abc12345');

    await expireSession(page);

    expect(sessionStorage).toHaveLength(0);
  });

  it('(ID 없음) Given 새 비밀번호를 쓰는 중, When 다른 메뉴로 이동, Then "수정을 그만할까요?" 창이 뜬다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');
    await user.type(within(section).getByLabelText('현재 비밀번호'), 'abc12345');

    await user.click(screen.getByRole('link', { name: '일자리' }));

    expect(await screen.findByRole('alertdialog', { name: '수정을 그만할까요?' })).toBeVisible();
  });

  it.each([
    [
      '이름',
      async (info: HTMLElement) => userEvent.type(within(info).getByLabelText(/^이름/), '2'),
    ],
    [
      '비밀번호',
      async () =>
        userEvent.type(
          within(await region('비밀번호 변경')).getByLabelText('현재 비밀번호'),
          'abc12345',
        ),
    ],
  ])(
    '(ID 없음) Given %s를 바꾼 상태, When 로그아웃, Then 묻지 않고 /jobs로 이동한다',
    async (_label, edit) => {
      const base = myPageApi().handle;
      enter((request) =>
        request.method === 'POST' && request.url === '/api/auth/logout'
          ? noContent()
          : base(request),
      );
      const info = await region('내 정보');
      await edit(info);

      const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
      await userEvent.click(within(nav).getByRole('button', { name: '김농부' }));
      await userEvent.click(await screen.findByRole('menuitem', { name: '로그아웃' }));

      await waitFor(() => expect(currentLocation()).toBe('/jobs'));
      expect(screen.queryByRole('alertdialog')).toBeNull();
    },
  );

  it('(ID 없음) Given 등급 이력이 2쪽이고 이름을 바꾼 상태, When 이력 쪽을 바꿈, Then 묻지 않고 쪽이 바뀐다', async () => {
    const { fetchMock } = enter(
      myPageApi({
        history: ok(200, {
          content: HISTORY,
          page: 0,
          size: 20,
          totalElements: 40,
          totalPages: 2,
        }),
      }).handle,
    );
    const user = userEvent.setup();
    const info = await region('내 정보');
    await user.type(within(info).getByLabelText(/^이름/), '2');
    const grade = await region('등급');

    await user.click(await within(grade).findByRole('button', { name: '다음 페이지로 이동' }));

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('GET /api/members/me/grade-history?page=1'),
    );
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(currentLocation()).toBe('/my?page=2');
  });

  it('(ID 없음) Given 이름을 바꿔 저장함, When 다른 메뉴로 이동, Then 묻지 않고 이동한다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    await waitFor(() =>
      expect(within(info).getByRole('combobox', { name: '지역' })).toHaveTextContent('전남'),
    );
    await user.type(within(info).getByLabelText(/^이름/), '2');
    await user.click(within(info).getByRole('button', { name: '저장' }));
    await screen.findByText('저장했어요');

    await user.click(screen.getByRole('link', { name: '일자리' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.queryByRole('alertdialog')).toBeNull();
  });

  it('(ID 없음) Given 값을 바꾸지 않음, When 다른 메뉴로 이동, Then 묻지 않고 이동한다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    await region('내 정보');

    await user.click(screen.getByRole('link', { name: '일자리' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('[MEM-03] Given name을 PRD 6절 길이 밖으로 바꿈, When [저장], Then 요청하지 않고 name 아래 5절 name 문구다', async () => {
    const { handle, bodies } = myPageApi();
    enter(handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    const name = within(info).getByLabelText(/^이름/);

    await user.clear(name);
    await user.type(name, '가'.repeat(21));
    await user.click(within(info).getByRole('button', { name: '저장' }));

    expect(name).toHaveAccessibleDescription('이름은 2~20자로 입력하세요.');
    expect(bodies.update).toHaveLength(0);
  });

  it('[MEM-03] Given 정보 저장이 400 INVALID_INPUT이고 fieldErrors에 phone, When [저장], Then phone 아래 서버 문구가 보이고 입력값이 유지된다', async () => {
    enter(
      myPageApi({
        update: failure(400, 'INVALID_INPUT', [
          { field: 'phone', message: '서버가 거절한 연락처입니다.' },
        ]),
      }).handle,
    );
    const user = userEvent.setup();
    const info = await region('내 정보');
    const phone = within(info).getByLabelText('연락처');

    await user.clear(phone);
    await user.type(phone, '010-9999-8888');
    await user.click(within(info).getByRole('button', { name: '저장' }));

    await waitFor(() => expect(phone).toHaveAccessibleDescription('서버가 거절한 연락처입니다.'));
    expect(phone).toHaveValue('010-9999-8888');
  });

  it("[MEM-03] Given 정보 저장이 409 INVALID_STATE, When [저장], Then 3절 INVALID_STATE 문구 토스트 뒤 ['me']가 무효화된다", async () => {
    const { client } = enter(myPageApi({ update: failure(409, 'INVALID_STATE') }).handle);
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const user = userEvent.setup();
    const info = await region('내 정보');

    await user.clear(within(info).getByLabelText(/^이름/));
    await user.type(within(info).getByLabelText(/^이름/), '박농부');
    await user.click(within(info).getByRole('button', { name: '저장' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: meQueryKey });
  });

  it('[MEM-03] Given name을 A에서 B로 바꿔 저장 성공, When 다시 A로 바꿔 [저장], Then PATCH /api/members/me 본문에 name A가 있다', async () => {
    const { handle, bodies } = myPageApi();
    enter(handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    await waitFor(() =>
      expect(within(info).getByRole('combobox', { name: '지역' })).toHaveTextContent('전남'),
    );
    const name = within(info).getByLabelText(/^이름/);

    await user.clear(name);
    await user.type(name, '박농부');
    await user.click(within(info).getByRole('button', { name: '저장' }));
    expect(await screen.findByText('저장했어요')).toBeVisible();
    await user.clear(name);
    await user.type(name, '김농부');
    await user.click(within(info).getByRole('button', { name: '저장' }));

    await waitFor(() => expect(bodies.update).toHaveLength(2));
    expect(bodies.update).toEqual([{ name: '박농부' }, { name: '김농부' }]);
  });

  it('[MEM-03] Given name을 바꾼 저장이 500으로 실패, When 같은 값으로 다시 [저장], Then 두 번째 PATCH /api/members/me 본문에도 name이 있다', async () => {
    const answers = [failure(500, 'INTERNAL_ERROR'), ok(200, USER_ME)];
    const { handle, bodies } = myPageApi({ update: () => (answers.shift() ?? ok(200, USER_ME))() });
    enter(handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    const name = within(info).getByLabelText(/^이름/);

    await user.clear(name);
    await user.type(name, '박농부');
    await user.click(within(info).getByRole('button', { name: '저장' }));
    await waitFor(() => expect(bodies.update).toHaveLength(1));
    await waitFor(() =>
      expect(within(info).getByRole('button', { name: '저장' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    await user.click(screen.getByRole('button', { name: '알림 닫기' }));
    await user.click(within(info).getByRole('button', { name: '저장' }));

    expect(await screen.findByText('저장했어요')).toBeVisible();
    expect(bodies.update).toEqual([{ name: '박농부' }, { name: '박농부' }]);
  });

  it('[MEM-03] Given me.regionCode가 GET /api/codes/REGION 목록에 없음, When 렌더, Then 지역 선택에 me.regionName이 선택되어 보이고 그대로 [저장]하면 본문에 regionCode가 없다', async () => {
    const { handle, bodies } = myPageApi({
      me: { ...USER_ME, regionCode: '41', regionName: '경기' },
    });
    enter(handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    await waitFor(() =>
      expect(within(info).getByRole('combobox', { name: '지역' })).toHaveTextContent('경기'),
    );

    const regionSelect = within(info).getByRole('combobox', { name: '지역' });
    await user.click(regionSelect);
    const options = within(screen.getByRole('listbox')).getAllByRole('option');
    expect(options.map((option) => option.textContent)).toEqual([
      '선택하지 않음',
      '전남',
      '경북',
      '경기',
    ]);
    expect(
      within(screen.getByRole('listbox')).getByRole('option', { name: '경기' }),
    ).toHaveAttribute('aria-selected', 'true');
    await user.keyboard('{Escape}');
    expect(regionSelect).toHaveTextContent('경기');

    await user.click(within(info).getByRole('button', { name: '저장' }));

    await waitFor(() => expect(bodies.update).toHaveLength(1));
    expect(bodies.update[0]).not.toHaveProperty('regionCode');
  });

  it('[MEM-03] Given 비밀번호 영역, When currentPassword와 규칙에 맞는 newPassword로 [변경], Then PATCH /api/members/me/password 뒤 두 입력이 비고 토스트 "비밀번호를 바꿨어요"이며 화면에 머문다', async () => {
    const { handle, bodies } = myPageApi();
    enter(handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');
    const current = within(section).getByLabelText('현재 비밀번호');
    const next = within(section).getByLabelText('새 비밀번호');

    await user.type(current, 'farm1234');
    await user.type(next, 'farm5678');
    await user.type(within(section).getByLabelText('새 비밀번호 확인'), 'farm5678');
    await user.click(within(section).getByRole('button', { name: '변경' }));

    expect(await screen.findByText('비밀번호를 바꿨어요')).toBeVisible();
    expect(bodies.password).toEqual([{ currentPassword: 'farm1234', newPassword: 'farm5678' }]);
    expect(current).toHaveValue('');
    expect(next).toHaveValue('');
    expect(within(section).getByLabelText('새 비밀번호 확인')).toHaveValue('');
    expect(currentLocation()).toBe('/my');
  });

  it('[MEM-03] Given 비밀번호 영역, When 렌더, Then "새 비밀번호 확인" 입력칸이 새 비밀번호 바로 다음에 있다', async () => {
    enter(myPageApi().handle);
    const section = await region('비밀번호 변경');
    const next = within(section).getByLabelText('새 비밀번호');
    const confirm = within(section).getByLabelText('새 비밀번호 확인');
    const inputs = within(section).getAllByLabelText(/./, { selector: 'input' });

    expect(confirm).toHaveAttribute('type', 'password');
    expect(confirm).toHaveAttribute('autocomplete', 'new-password');
    expect(inputs.indexOf(confirm)).toBe(inputs.indexOf(next) + 1);
  });

  it('[MEM-03] Given 비밀번호 영역, When 렌더, Then 비밀번호 안내 문구가 보이고 새 비밀번호 입력의 aria-describedby가 그 문구를 가리킨다', async () => {
    enter(myPageApi().handle);
    const section = await region('비밀번호 변경');

    expect(within(section).getByText(PASSWORD_HINT)).toBeVisible();
    expect(within(section).getByLabelText('새 비밀번호')).toHaveAccessibleDescription(
      PASSWORD_HINT,
    );
  });

  it('[MEM-03] Given 새 비밀번호가 규칙 위반, When blur, Then 오류 문구가 보이고 안내 문구는 보이지 않는다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');

    await user.type(within(section).getByLabelText('새 비밀번호'), 'farmonly');
    await user.tab();

    expect(within(section).getByLabelText('새 비밀번호')).toHaveAccessibleDescription(
      PASSWORD_MESSAGE,
    );
    expect(within(section).queryByText(PASSWORD_HINT)).not.toBeInTheDocument();
  });

  it('[MEM-03] Given 새 비밀번호 확인이 비어 있음, When [변경], Then 확인 칸 아래 필수 문구가 보이고 요청하지 않는다', async () => {
    const { handle, bodies } = myPageApi();
    enter(handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');

    await user.type(within(section).getByLabelText('현재 비밀번호'), 'farm1234');
    await user.type(within(section).getByLabelText('새 비밀번호'), 'farm5678');
    await user.click(within(section).getByRole('button', { name: '변경' }));

    expect(within(section).getByLabelText('새 비밀번호 확인')).toHaveAccessibleDescription(
      REQUIRED,
    );
    expect(bodies.password).toHaveLength(0);
  });

  it('[MEM-03] Given 확인이 새 비밀번호와 다름, When [변경], Then "비밀번호가 일치하지 않습니다."가 보이고 요청하지 않는다', async () => {
    const { handle, bodies } = myPageApi();
    enter(handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');

    await user.type(within(section).getByLabelText('현재 비밀번호'), 'farm1234');
    await user.type(within(section).getByLabelText('새 비밀번호'), 'farm5678');
    await user.type(within(section).getByLabelText('새 비밀번호 확인'), 'farm5679');
    await user.click(within(section).getByRole('button', { name: '변경' }));

    expect(within(section).getByLabelText('새 비밀번호 확인')).toHaveAccessibleDescription(
      MISMATCH,
    );
    expect(bodies.password).toHaveLength(0);
  });

  it('[MEM-03] Given 확인 불일치 오류가 보이는 상태, When 새 비밀번호를 확인 값과 같게 고침, Then 확인 칸 오류가 사라진다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');
    await user.type(within(section).getByLabelText('새 비밀번호'), 'farm1234');
    const confirm = within(section).getByLabelText('새 비밀번호 확인');
    await user.type(confirm, 'farm12345');
    await user.tab();
    expect(confirm).toHaveAccessibleDescription(MISMATCH);

    await user.type(within(section).getByLabelText('새 비밀번호'), '5');

    expect(confirm).not.toHaveAccessibleDescription();
    expect(confirm).not.toHaveAttribute('aria-invalid');
  });

  it('[MEM-03] Given 비밀번호 변경이 423 PASSWORD_LOCKED, When [변경], Then 폼 상단 오류 박스에 잠금 문구가 보이고 입력값은 그대로다', async () => {
    enter(myPageApi({ password: failure(423, 'PASSWORD_LOCKED') }).handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');
    const current = within(section).getByLabelText('현재 비밀번호');

    await user.type(current, 'farm1234');
    await user.type(within(section).getByLabelText('새 비밀번호'), 'farm5678');
    await user.type(within(section).getByLabelText('새 비밀번호 확인'), 'farm5678');
    await user.click(within(section).getByRole('button', { name: '변경' }));

    expect(
      await within(section).findByText(
        '현재 비밀번호를 여러 번 틀려 잠겼어요. 10분 뒤 다시 시도해 주세요.',
      ),
    ).toBeVisible();
    expect(current).toHaveValue('farm1234');
  });

  it('[MEM-03] Given 비밀번호 변경이 400 INVALID_INPUT이고 fieldErrors에 currentPassword, When [변경], Then currentPassword 아래 서버 문구가 보인다', async () => {
    enter(
      myPageApi({
        password: failure(400, 'INVALID_INPUT', [
          { field: 'currentPassword', message: '현재 비밀번호가 맞지 않습니다.' },
        ]),
      }).handle,
    );
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');
    const current = within(section).getByLabelText('현재 비밀번호');

    await user.type(current, 'wrong1234');
    await user.type(within(section).getByLabelText('새 비밀번호'), 'farm5678');
    await user.type(within(section).getByLabelText('새 비밀번호 확인'), 'farm5678');
    await user.click(within(section).getByRole('button', { name: '변경' }));

    await waitFor(() =>
      expect(current).toHaveAccessibleDescription('현재 비밀번호가 맞지 않습니다.'),
    );
  });

  it('[MEM-03] Given newPassword가 5절 password 규칙 위반, When blur, Then newPassword 아래 5절 문구다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    const section = await region('비밀번호 변경');
    const next = within(section).getByLabelText('새 비밀번호');

    await user.type(next, 'farmonly');
    await user.tab();

    expect(next).toHaveAccessibleDescription(PASSWORD_MESSAGE);
  });

  it('[GRD-07] Given USER me, When /my 렌더, Then "내 프로필 보기"가 내 회원 프로필로 간다', async () => {
    enter(myPageApi().handle);

    expect(await screen.findByRole('link', { name: '내 프로필 보기' })).toHaveAttribute(
      'href',
      '/members/1',
    );
  });

  it('[MEM-03] Given ADMIN me, When /my 렌더, Then 정보와 비밀번호 영역만 보이고 등급·탈퇴 영역이 없다', async () => {
    const { fetchMock } = enter(myPageApi({ me: ADMIN_ME }).handle, { session: 'ADMIN' });

    const info = await region('내 정보');

    expect(within(info).getByLabelText('이메일')).toHaveValue('admin@example.com');
    expect(screen.getByRole('region', { name: '비밀번호 변경' })).toBeVisible();
    expect(screen.queryByRole('region', { name: '등급' })).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: '탈퇴' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '탈퇴' })).not.toBeInTheDocument();
    expect(requestsOf(fetchMock).some((r) => r.includes('grade-history'))).toBe(false);
  });

  it('[MEM-04] Given 비로그인, When /my 진입, Then /login?next=%2Fmy로 이동한다', async () => {
    enter(() => undefined, { session: 'guest' });

    await waitFor(() => expect(currentLocation()).toBe('/login?next=%2Fmy'));
  });
});

describe('마이페이지 등급 진행도', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[GRD-09] Given next가 GOOD이고 nextMet이 completed false, rating true, penalty true, When 마이페이지 렌더, Then "다음 등급 우수까지"와 기준 세 줄이 보이고 완료 줄은 "미충족", 나머지는 "충족"이다', async () => {
    enter(myPageApi().handle);

    const grade = await region('등급');

    expect(await within(grade).findByText('다음 등급 우수까지')).toBeVisible();
    const lines = within(grade).getAllByRole('listitem');
    expect(lines.map((line) => line.textContent)).toEqual([
      '최근 1년 완료 4 / 5건 미충족',
      '최근 1년 평점 4.2 / 4.0 이상 충족',
      '최근 90일 감점 1 / 2 이하 충족',
    ]);
    expect(
      within(grade).getByText(
        '등급은 매일 새벽에 다시 계산해요. 최근 1년 실적과 최근 90일 감점으로 정해요.',
      ),
    ).toBeVisible();
  });

  it('[GRD-09] Given 등급 진행도 응답, When 마이페이지 렌더, Then 완료를 함께 일한 회원 수로 세고 가입 7일이 안 된 회원과 한 일과 평가를 뺀다는 안내가 보인다', async () => {
    enter(myPageApi().handle);

    const grade = await region('등급');

    expect(
      await within(grade).findByText(
        '완료는 함께 일한 회원 수로 세요. 가입한 지 7일이 안 된 회원과 한 일과 그 회원이 남긴 평가는 빼요.',
      ),
    ).toBeVisible();
  });

  it('[GRD-09] Given next가 null인 응답, When 렌더, Then "가장 높은 등급이에요."가 보이고 기준 줄이 없다', async () => {
    enter(myPageApi({ progress: ok(200, { ...PROGRESS, next: null, nextMet: null }) }).handle);

    const grade = await region('등급');

    expect(await within(grade).findByText('가장 높은 등급이에요.')).toBeVisible();
    expect(within(grade).queryAllByRole('listitem')).toHaveLength(0);
  });

  it('[GRD-09] Given avgRating이 null인 응답, When 렌더, Then 평점 줄의 값 자리에 "평가 없음"이 보인다', async () => {
    enter(myPageApi({ progress: ok(200, { ...PROGRESS, avgRating: null }) }).handle);

    const grade = await region('등급');

    const value = await within(grade).findByText(/^평가 없음 \/ 4.0 이상/);
    expect(value.closest('li')).toHaveTextContent(/^최근 1년 평점 평가 없음 \/ 4.0 이상/);
  });

  it('[GRD-09] Given avgRating과 next.minRating이 정수인 응답, When 렌더, Then 평점 줄에 소수 첫째 자리까지 보인다', async () => {
    const next = {
      ...PROGRESS.next,
      minRating: 4,
    } satisfies components['schemas']['GradeCriteria'];
    enter(myPageApi({ progress: ok(200, { ...PROGRESS, avgRating: 4, next }) }).handle);

    const grade = await region('등급');

    const value = await within(grade).findByText('4.0 / 4.0 이상 충족');
    expect(value.closest('li')).toHaveTextContent(/^최근 1년 평점 4.0 \/ 4.0 이상 충족$/);
  });

  it('[GRD-09] Given next.minRating과 next.maxPenalty가 null인 응답, When 렌더, Then 완료 줄만 보인다', async () => {
    const next = {
      ...PROGRESS.next,
      minRating: null,
      maxPenalty: null,
    } satisfies components['schemas']['GradeCriteria'];
    enter(myPageApi({ progress: ok(200, { ...PROGRESS, next }) }).handle);

    const grade = await region('등급');

    await within(grade).findByText('다음 등급 우수까지');
    expect(
      within(grade)
        .getAllByRole('listitem')
        .map((line) => line.textContent),
    ).toEqual(['최근 1년 완료 4 / 5건 미충족']);
  });

  it('[GRD-09] Given gradeLockedUntil이 오늘 이후인 응답, When 렌더, Then "관리자가 지정한 등급이라 {날짜}까지 바뀌지 않아요."가 더 보인다', async () => {
    enter(myPageApi({ progress: ok(200, { ...PROGRESS, gradeLockedUntil: '2999-01-31' }) }).handle);

    const grade = await region('등급');

    expect(
      await within(grade).findByText('관리자가 지정한 등급이라 2999-01-31까지 바뀌지 않아요.'),
    ).toBeVisible();
    expect(within(grade).getAllByRole('listitem')).toHaveLength(3);
  });

  it('[GRD-09] Given 진행도 조회가 500, When 렌더, Then 진행도 자리에만 오류와 [다시 시도]가 보이고 등급 배지와 이력은 보인다. [다시 시도]를 누르면 다시 조회한다', async () => {
    const answers = [failure(500, 'INTERNAL_ERROR'), failure(500, 'INTERNAL_ERROR')];
    const { fetchMock } = enter(
      myPageApi({
        progress: () => (answers.shift() ?? ok(200, PROGRESS))(),
        history: ok(200, historyPage([])),
      }).handle,
    );
    const user = userEvent.setup();
    const grade = await openHistory(user);

    const retry = await within(grade).findByRole(
      'button',
      { name: '다시 시도' },
      { timeout: 3000 },
    );
    expect(within(grade).getByText('우수')).toBeVisible();
    expect(await within(grade).findByText('등급 변경 이력이 없어요.')).toBeVisible();
    expect(within(grade).queryByText('다음 등급 우수까지')).toBeNull();
    await user.click(retry);

    expect(await within(grade).findByText('다음 등급 우수까지')).toBeVisible();
    expect(
      requestsOf(fetchMock).filter((r) => r === 'GET /api/members/me/grade-progress'),
    ).toHaveLength(3);
  });

  it('[GRD-09] Given ADMIN me, When 마이페이지 렌더, Then 진행도 API를 호출하지 않는다', async () => {
    const { fetchMock } = enter(myPageApi({ me: ADMIN_ME }).handle, { session: 'ADMIN' });

    await region('내 정보');

    expect(requestsOf(fetchMock).some((r) => r.includes('grade-progress'))).toBe(false);
  });
});

describe('마이페이지 등급', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[GRD-04] Given USER me의 gradeCode, When 렌더, Then 등급 배지가 5절 등급 라벨로 보인다', async () => {
    enter(myPageApi().handle);

    const grade = await region('등급');

    expect(within(grade).getByText('우수')).toBeVisible();
  });

  it('[GRD-04] Given gradeLockedUntil이 todayKst()와 같음, When 렌더, Then "{날짜}까지 관리자 지정"이 보인다', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
    enter(myPageApi({ me: { ...USER_ME, gradeLockedUntil: '2026-12-12' } }).handle);

    const grade = await region('등급');

    expect(within(grade).getByText('2026-12-12까지 관리자 지정')).toBeVisible();
  });

  it.each([
    ['todayKst()보다 앞', '2026-12-11'],
    ['null', null],
  ])(
    '[GRD-04] Given gradeLockedUntil이 %s, When 렌더, Then 관리자 지정 문구가 없다',
    async (_name, lockedUntil) => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
      enter(myPageApi({ me: { ...USER_ME, gradeLockedUntil: lockedUntil } }).handle);

      const grade = await region('등급');

      expect(within(grade).getByText('우수')).toBeVisible();
      expect(within(grade).queryByText(/까지 관리자 지정/)).not.toBeInTheDocument();
    },
  );

  it('[GRD-04] Given 등급 이력 2건(AUTO, MANUAL), When 렌더, Then [등급 이력]을 펼친 목록에 createdAt, beforeGrade → afterGrade, changeType 라벨(자동/관리자 지정), reason이 보인다', async () => {
    enter(myPageApi({ history: ok(200, historyPage(HISTORY)) }).handle);

    const grade = await openHistory();
    await within(grade).findByText('우수 활동 인정');

    const [auto, manual] = within(grade).getAllByRole('listitem').slice(-2);
    expect(auto).toHaveTextContent('2026-05-01 00:30');
    expect(auto).toHaveTextContent('일반 → 우수');
    expect(auto).toHaveTextContent('자동');
    expect(manual).toHaveTextContent('2026-05-10 14:05');
    expect(manual).toHaveTextContent('우수 → 최우수');
    expect(manual).toHaveTextContent('관리자 지정');
    expect(manual).toHaveTextContent('우수 활동 인정');
  });

  it('[GRD-04] Given 이력이 한 쪽뿐인데 page=2(content 빈 배열, totalElements 2), When 렌더, Then 빈 상태 문구 대신 페이지 이동이 보인다 (5절 목록 URL)', async () => {
    enter(
      myPageApi({
        history: ok(200, { content: [], page: 1, size: 20, totalElements: 2, totalPages: 1 }),
      }).handle,
      { path: '/my?page=2' },
    );

    const grade = await region('등급');

    expect(await within(grade).findByRole('navigation', { name: '페이지' })).toBeVisible();
    expect(within(grade).queryByText('등급 변경 이력이 없어요.')).not.toBeInTheDocument();
  });

  it('[GRD-04] Given 등급 이력 응답에 totalElements가 없고 content 2건, When 렌더, Then 빈 상태 문구 대신 목록이 보인다', async () => {
    const withoutTotal = { content: HISTORY, page: 0, size: 20, totalPages: 1 };
    enter(
      myPageApi({ history: () => Promise.resolve(new Response(JSON.stringify(withoutTotal))) })
        .handle,
    );
    const section = await openHistory();

    expect(await within(section).findByText('우수 활동 인정')).toBeVisible();
    expect(within(section).queryByText('등급 변경 이력이 없어요.')).toBeNull();
  });

  it('[GRD-04] Given 쪽을 고르지 않은 주소, When 렌더, Then 등급 이력은 접혀 있고 page가 있는 주소에서는 펼쳐져 있다', async () => {
    const { handle } = myPageApi({ history: ok(200, historyPage(HISTORY)) });
    enter(handle);
    expect(await within(await region('등급')).findByText('우수 활동 인정')).not.toBeVisible();
    cleanup();

    enter(handle, { path: '/my?page=1' });
    expect(await within(await region('등급')).findByText('우수 활동 인정')).toBeVisible();
  });

  it('[GRD-04] Given 등급 이력 0건, When 렌더, Then "등급 변경 이력이 없어요."가 보인다', async () => {
    enter(myPageApi().handle);

    const grade = await openHistory();

    expect(await within(grade).findByText('등급 변경 이력이 없어요.')).toBeVisible();
  });

  it('[GRD-04] Given URL page=2, When 렌더, Then GET /api/members/me/grade-history에 page=1로 요청한다', async () => {
    const { fetchMock } = enter(myPageApi().handle, { path: '/my?page=2' });

    await region('등급');

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('GET /api/members/me/grade-history?page=1'),
    );
  });
});

describe('마이페이지 탈퇴', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function openWithdraw(handle: ApiHandler) {
    const rendered = enter(handle);
    const user = userEvent.setup();
    const section = await region('탈퇴');
    await user.click(within(section).getByRole('button', { name: '탈퇴' }));
    const dialog = screen.getByRole('dialog', { name: '탈퇴할까요?' });
    return { ...rendered, user, dialog };
  }

  it('[MEM-04] Given USER, When [탈퇴] 클릭, Then 비밀번호 입력과 비식별 처리 안내가 있는 모달이 열리고 기본 포커스가 입력이 아닌 제목이다', async () => {
    const { dialog } = await openWithdraw(myPageApi().handle);

    expect(within(dialog).getByLabelText('비밀번호')).toBeVisible();
    expect(within(dialog).getByText(WITHDRAW_NOTICE)).toBeVisible();
    expect(within(dialog).getByRole('heading', { name: '탈퇴할까요?' })).toHaveFocus();
  });

  it('(ID 없음) Given 탈퇴 창, When 바깥을 누름, Then 창이 그대로다', async () => {
    const { user } = await openWithdraw(myPageApi().handle);

    const dialog = screen.getByRole('dialog', { name: '탈퇴할까요?' });
    await user.pointer({ keys: '[MouseLeft]', target: dialog });

    expect(dialog).toBeVisible();
  });

  it('[MEM-04] Given 탈퇴 모달, When 비밀번호를 넣고 확인, Then DELETE /api/members/me 뒤 캐시가 비고 GET /api/auth/csrf를 부르고 /jobs로 이동하며 토스트 "탈퇴했어요"가 보인다', async () => {
    const { handle, bodies } = myPageApi({ history: ok(200, historyPage(HISTORY)) });
    const { client, fetchMock, user, dialog } = await openWithdraw(handle);
    await waitFor(() =>
      expect(client.getQueryCache().findAll({ queryKey: ['gradeHistory'] })).toHaveLength(1),
    );

    await user.type(within(dialog).getByLabelText('비밀번호'), 'farm1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));

    expect(await screen.findByText('탈퇴했어요')).toBeVisible();
    expect(bodies.withdraw).toEqual([{ password: 'farm1234' }]);
    expect(currentLocation()).toBe('/jobs');
    expect(client.getQueryData(meQueryKey)).toBeNull();
    expect(client.getQueryCache().findAll({ queryKey: ['gradeHistory'] })).toHaveLength(0);
    const requests = requestsOf(fetchMock);
    expect(requests.lastIndexOf('GET /api/auth/csrf')).toBeGreaterThan(
      requests.indexOf('DELETE /api/members/me'),
    );
  });

  it('(ID 없음) Given 이름을 바꾼 상태, When 탈퇴 확인, Then 묻지 않고 /jobs로 이동한다', async () => {
    enter(myPageApi().handle);
    const user = userEvent.setup();
    const info = await region('내 정보');
    await user.type(within(info).getByLabelText(/^이름/), '2');
    await user.click(within(await region('탈퇴')).getByRole('button', { name: '탈퇴' }));
    const dialog = screen.getByRole('dialog', { name: '탈퇴할까요?' });
    await user.type(within(dialog).getByLabelText('비밀번호'), 'farm1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.queryByRole('alertdialog')).toBeNull();
  });

  it('[MEM-04] Given 등급 이력 조회가 진행 중, When 탈퇴가 끝난 뒤 그 조회가 401, Then /login?next=로 이동하지 않고 /jobs에 비로그인 상태다 (6절 라우트 가드)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    let answerHistory: (response: Response) => void = () => undefined;
    const pendingHistory: Answer = () =>
      new Promise<Response>((resolve) => {
        answerHistory = resolve;
      });
    const { handle } = myPageApi({ history: pendingHistory });
    const { fetchMock, visited, user, dialog } = await openWithdraw(handle);
    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('GET /api/members/me/grade-history?page=0'),
    );

    await user.type(within(dialog).getByLabelText('비밀번호'), 'farm1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));
    expect(await screen.findByText('탈퇴했어요')).toBeVisible();
    answerHistory(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] }));
    await flushQueryNotifications();

    expect(navigate).not.toHaveBeenCalled();
    expect(visited.filter((location) => location.startsWith('/login'))).toEqual([]);
    expect(currentLocation()).toBe('/jobs');
  });

  it('[MEM-04] Given 세션이 이미 끝남, When 탈퇴 요청 자신이 401, Then /login?next=로 이동한다 (3절 UNAUTHORIZED 행)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const { user, dialog } = await openWithdraw(
      myPageApi({ withdraw: failure(401, 'UNAUTHORIZED') }).handle,
    );

    await user.type(within(dialog).getByLabelText('비밀번호'), 'farm1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));

    await waitFor(() =>
      expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/^\/login\?next=/)),
    );
  });

  it('[MEM-04] Given 탈퇴가 400 INVALID_INPUT으로 실패함, When 그 뒤 새로 보낸 조회가 401, Then /login?next=로 이동한다 (6절 라우트 가드)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const { handle } = myPageApi({
      withdraw: failure(400, 'INVALID_INPUT', [
        { field: 'password', message: '비밀번호가 맞지 않습니다.' },
      ]),
    });
    const { user, dialog } = await openWithdraw((request) =>
      request.url === '/api/admin/batch/failed-dates'
        ? Promise.resolve(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] }))
        : handle(request),
    );
    const password = within(dialog).getByLabelText('비밀번호');

    await user.type(password, 'wrong1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));
    await waitFor(() => expect(password).toHaveAccessibleDescription('비밀번호가 맞지 않습니다.'));
    await act(() => api('GET', '/api/admin/batch/failed-dates').catch(() => null));

    expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/^\/login\?next=/));
  });

  it('[MEM-04] Given 탈퇴가 400 INVALID_INPUT이고 fieldErrors에 password, When 확인, Then 모달 안 비밀번호 입력 아래 서버 문구가 보이고 모달이 열려 있다', async () => {
    const { user, dialog } = await openWithdraw(
      myPageApi({
        withdraw: failure(400, 'INVALID_INPUT', [
          { field: 'password', message: '비밀번호가 맞지 않습니다.' },
        ]),
      }).handle,
    );
    const password = within(dialog).getByLabelText('비밀번호');

    await user.type(password, 'wrong1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));

    await waitFor(() => expect(password).toHaveAccessibleDescription('비밀번호가 맞지 않습니다.'));
    expect(screen.getByRole('dialog', { name: '탈퇴할까요?' })).toBeVisible();
    expect(currentLocation()).toBe('/my');
  });

  it('[MEM-04] Given 탈퇴 요청이 진행 중, When Esc 또는 취소 버튼, Then 모달이 닫히지 않고 응답이 400 INVALID_INPUT이면 모달 안 비밀번호 아래 서버 문구가 보인다', async () => {
    let answer: (response: Response) => void = () => undefined;
    const pending: Answer = () =>
      new Promise<Response>((resolve) => {
        answer = resolve;
      });
    const { handle, bodies } = myPageApi({ withdraw: pending });
    const { user, dialog } = await openWithdraw(handle);
    const password = within(dialog).getByLabelText('비밀번호');
    await user.type(password, 'wrong1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));
    await waitFor(() => expect(bodies.withdraw).toHaveLength(1));

    await user.keyboard('{Escape}');
    await user.click(within(dialog).getByRole('button', { name: '취소' }));

    expect(screen.getByRole('alertdialog', { name: '탈퇴할까요?' })).toBeVisible();
    answer(
      json(400, {
        code: 'INVALID_INPUT',
        message: '',
        fieldErrors: [{ field: 'password', message: '비밀번호가 맞지 않습니다.' }],
      }),
    );
    await waitFor(() => expect(password).toHaveAccessibleDescription('비밀번호가 맞지 않습니다.'));
    expect(screen.getByRole('dialog', { name: '탈퇴할까요?' })).toBeVisible();
  });

  it('[MEM-04] Given 탈퇴가 423 PASSWORD_LOCKED, When 확인, Then 모달 안 폼 상단 오류 박스에 잠금 문구가 보이고 모달이 닫히지 않는다', async () => {
    const { user, dialog } = await openWithdraw(
      myPageApi({ withdraw: failure(423, 'PASSWORD_LOCKED') }).handle,
    );

    await user.type(within(dialog).getByLabelText('비밀번호'), 'farm1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));

    const locked = await screen.findByRole('dialog', { name: '탈퇴할까요?' });
    expect(
      await within(locked).findByText(
        '현재 비밀번호를 여러 번 틀려 잠겼어요. 10분 뒤 다시 시도해 주세요.',
      ),
    ).toBeVisible();
    expect(within(locked).getByLabelText('비밀번호')).toHaveValue('farm1234');
  });

  it('[MEM-05] Given 탈퇴가 409 WITHDRAW_BLOCKED, When 확인, Then 모달 안에 3절 WITHDRAW_BLOCKED 문구와 /my/jobs, /my/applications, /my/settlements 링크 세 개가 보인다', async () => {
    const { user, dialog } = await openWithdraw(
      myPageApi({ withdraw: failure(409, 'WITHDRAW_BLOCKED') }).handle,
    );

    await user.type(within(dialog).getByLabelText('비밀번호'), 'farm1234');
    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));

    const blocked = await screen.findByRole('dialog', { name: '탈퇴할까요?' });
    expect(await within(blocked).findByText(WITHDRAW_BLOCKED)).toBeVisible();
    expect(
      within(blocked)
        .getAllByRole('link')
        .map((link) => link.getAttribute('href')),
    ).toEqual(['/my/jobs', '/my/applications', '/my/settlements']);
  });
});

describe('마이페이지 등급 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[GRD-04] Given 받은 등급 진행도와 이력, When 다시 받기가 503, Then 둘 다 남고 자리마다 안내가 보인다', async () => {
    const rendered = enter(myPageApi({ history: ok(200, historyPage(HISTORY)) }).handle);
    const grade = within(await openHistory());
    await grade.findByText('다음 등급 우수까지');
    await grade.findByText('우수 활동 인정');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(grade.getByText('다음 등급 우수까지')).toBeVisible();
    expect(grade.getByText('우수 활동 인정')).toBeVisible();
  });
});
