import { screen, waitFor, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { meQueryKey } from '../../api/queryClient';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const PASSWORD_HINT = '8~64자, 영문과 숫자를 모두 넣어 주세요. 공백과 한글은 쓸 수 없어요.';
const MISMATCH = '비밀번호가 일치하지 않습니다.';
const TERMS = '이용약관에 동의합니다';
const PRIVACY = '개인정보 수집·이용에 동의합니다';
const TERMS_TEXT =
  'farmlink는 농가와 작업자를 연결하는 시연용 서비스예요. 실제 임금 지급과 근로 계약은 당사자가 직접 해요. 허위 공고, 무단 불참, 폭언은 신고 대상이고 관리자가 이용을 제한할 수 있어요.';
const PRIVACY_TEXT =
  '수집 항목은 이메일, 이름, 연락처, 지역이에요. 회원 식별과 구인·구직 연결에 써요. 공고, 문의, 구직 글을 쓰면 로그인한 회원에게 이름이 보여요. 평가를 쓰면 이름 일부를 가려서 보여요. 지원하거나 일을 제안하면 상대방에게 이름이 보여요. 지원이 수락되면 정산이 끝날 때까지 상대방에게 연락처도 보여요. 로그인하지 않은 사람에게는 이름 일부를 가려요. 탈퇴하면 이메일, 이름, 연락처를 지워요.';

const REGIONS = [
  { groupCode: 'REGION', code: '46', codeName: '전남', sortOrder: 1, useYn: 'Y' },
  { groupCode: 'REGION', code: '47', codeName: '경북', sortOrder: 2, useYn: 'Y' },
] satisfies components['schemas']['CodeItem'][];

const CREATED = {
  id: 12,
  email: 'farmer@example.com',
  name: '김농부',
  memberType: 'USER',
  status: 'ACTIVE',
  createdAt: '2026-12-01T09:00:00+09:00',
  passwordChangeRequired: false,
  otpSetupRequired: false,
} satisfies components['schemas']['MemberMe'];

function signupAnswering(
  answer: () => Promise<Response> = () => Promise.resolve(json(201, CREATED)),
) {
  const bodies: unknown[] = [];
  const handle: ApiHandler = ({ method, url, body }) => {
    if (method === 'GET' && url === '/api/codes/REGION') {
      return Promise.resolve(json(200, REGIONS));
    }
    if (method === 'POST' && url === '/api/auth/signup') {
      bodies.push(body);
      return answer();
    }
    return undefined;
  };
  return { handle, bodies };
}

function failure(
  status: number,
  code: ErrorCode,
  fieldErrors: { field: string; message: string }[] = [],
) {
  return () => Promise.resolve(json(status, { code, message: '', fieldErrors }));
}

function enter(handle: ApiHandler) {
  return renderAt({ path: '/signup', session: 'guest', routes: <AppRoutes />, handle });
}

async function fillValid(user: UserEvent, { agree = true } = {}) {
  await user.type(await screen.findByLabelText('이메일'), 'farmer@example.com');
  await user.type(screen.getByLabelText('비밀번호'), 'farm1234');
  await user.type(screen.getByLabelText('비밀번호 확인'), 'farm1234');
  await user.type(screen.getByLabelText('이름'), '김농부');
  await user.type(screen.getByLabelText('연락처'), '010-1234-5678');
  if (agree) {
    await user.click(screen.getByRole('checkbox', { name: TERMS }));
    await user.click(screen.getByRole('checkbox', { name: PRIVACY }));
  }
}

function submitButton() {
  return screen.getByRole('button', { name: '가입하기' });
}

describe('가입 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-01] Given 필수 5개와 선택 1개(필수 비율 3분의 2 이상), When 렌더, Then 선택인 지역에만 "선택"이 붙고 *는 없다', async () => {
    enter(signupAnswering().handle);

    const form = await screen.findByRole('form', { name: '가입' });
    expect(within(form).getAllByText(/\(선택\)/)).toHaveLength(1);
    expect(within(form).getByRole('combobox', { name: '지역(선택)' })).toBeVisible();
    expect(within(form).queryByText('*')).not.toBeInTheDocument();
    expect(form.querySelectorAll('[aria-required="true"], [required]')).toHaveLength(0);
  });
  it('[MEM-01] Given 가입 화면에서 동의 체크박스 두 개를 체크, When 유효한 email, password, name, phone 제출, Then POST /api/auth/signup 뒤 /login?signup=1로 이동하고 me 캐시는 그대로 비로그인이다', async () => {
    const { handle, bodies } = signupAnswering();
    const { client } = enter(handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    await waitFor(() => expect(currentLocation()).toBe('/login?signup=1'));
    expect(bodies).toHaveLength(1);
    expect(client.getQueryData(meQueryKey)).toBeNull();
    expect(await screen.findByText('가입했어요. 로그인해 주세요.')).toBeVisible();
  });

  it('(ID 없음) Given 가입 폼에 숫자만 쳐서 낸 연락처, When 제출, Then 요청 본문 phone이 010-1234-5678이다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);
    const phone = screen.getByLabelText('연락처');
    await user.clear(phone);
    await user.type(phone, '01012345678');

    await user.click(submitButton());

    await waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).toMatchObject({ phone: '010-1234-5678' });
  });

  it('[MEM-01] Given 가입 화면, When 렌더, Then "비밀번호 확인" 입력칸이 비밀번호 바로 다음에 있다', async () => {
    enter(signupAnswering().handle);
    const password = await screen.findByLabelText('비밀번호');
    const confirm = screen.getByLabelText('비밀번호 확인');
    const inputs = within(screen.getByRole('form', { name: '가입' })).getAllByLabelText(/./, {
      selector: 'input',
    });

    expect(confirm).toHaveAttribute('type', 'password');
    expect(confirm).toHaveAttribute('autocomplete', 'new-password');
    expect(inputs.indexOf(confirm)).toBe(inputs.indexOf(password) + 1);
  });

  it('[MEM-01] Given 가입 화면, When 렌더, Then 비밀번호 안내 문구가 보이고 비밀번호 입력의 aria-describedby가 그 문구를 가리킨다', async () => {
    enter(signupAnswering().handle);

    const password = await screen.findByLabelText('비밀번호');

    expect(screen.getByText(PASSWORD_HINT)).toBeVisible();
    expect(password).toHaveAccessibleDescription(PASSWORD_HINT);
  });

  it('[MEM-01] Given 비밀번호 규칙 위반, When blur, Then 오류 문구가 보이고 안내 문구는 보이지 않는다', async () => {
    enter(signupAnswering().handle);
    const user = userEvent.setup();
    const password = await screen.findByLabelText('비밀번호');

    await user.type(password, 'short');
    await user.tab();

    expect(password).toHaveAccessibleDescription(
      '비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.',
    );
    expect(screen.queryByText(PASSWORD_HINT)).not.toBeInTheDocument();
  });

  it('[MEM-01] Given 비밀번호 확인이 비어 있음, When 제출, Then 확인 칸 아래 필수 문구가 보이고 요청하지 않는다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);
    await user.clear(screen.getByLabelText('비밀번호 확인'));

    await user.click(submitButton());

    expect(screen.getByLabelText('비밀번호 확인')).toHaveAccessibleDescription(REQUIRED);
    expect(bodies).toHaveLength(0);
  });

  it('[MEM-01] Given 확인이 비밀번호와 다름, When 제출, Then "비밀번호가 일치하지 않습니다."가 보이고 요청하지 않는다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);
    await user.type(screen.getByLabelText('비밀번호 확인'), 'x');

    await user.click(submitButton());

    expect(screen.getByLabelText('비밀번호 확인')).toHaveAccessibleDescription(MISMATCH);
    expect(bodies).toHaveLength(0);
  });

  it('[MEM-01] Given 확인 불일치 오류가 보이는 상태, When 비밀번호를 확인 값과 같게 고침, Then 확인 칸 오류가 사라진다', async () => {
    enter(signupAnswering().handle);
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('비밀번호'), 'farm1234');
    const confirm = screen.getByLabelText('비밀번호 확인');
    await user.type(confirm, 'farm12345');
    await user.tab();
    expect(confirm).toHaveAccessibleDescription(MISMATCH);

    await user.type(screen.getByLabelText('비밀번호'), '5');

    expect(confirm).not.toHaveAccessibleDescription();
    expect(confirm).not.toHaveAttribute('aria-invalid');
  });

  it('[MEM-01] Given 비밀번호와 확인이 같은 유효한 입력, When 제출, Then POST /api/auth/signup 본문에 passwordConfirm이 없다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    await waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).not.toHaveProperty('passwordConfirm');
  });

  it('[MEM-01] Given 가입 화면에서 동의 체크박스 두 개를 체크, When regionCode를 고르지 않고 제출, Then 요청 본문에 regionCode가 없고 가입된다 (선택 입력)', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    await waitFor(() => expect(currentLocation()).toBe('/login?signup=1'));
    expect(bodies[0]).not.toHaveProperty('regionCode');
  });

  it('[MEM-01] Given 가입 화면에서 지역을 고름, When 제출, Then 요청 본문의 regionCode가 고른 코드다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);
    await user.click(screen.getByRole('combobox', { name: '지역(선택)' }));
    await user.click(await screen.findByRole('option', { name: '경북' }));

    await user.click(submitButton());

    await waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).toMatchObject({ regionCode: '47' });
  });

  it('[MEM-01] Given 가입 화면, When 지역 선택 열기, Then GET /api/codes/REGION의 코드가 보인다', async () => {
    const { fetchMock } = enter(signupAnswering().handle);
    const user = userEvent.setup();

    await user.click(await screen.findByRole('combobox', { name: '지역(선택)' }));

    await waitFor(() =>
      expect(screen.getAllByRole('option').map((option) => option.textContent)).toEqual([
        '선택하지 않음',
        '전남',
        '경북',
      ]),
    );
    expect(requestsOf(fetchMock)).toContain('GET /api/codes/REGION');
  });

  it('(ID 없음) Given GET /api/codes/REGION이 500, When 가입 화면 렌더 뒤 [다시 시도] 클릭, Then 지역 선택 영역에 3절 5xx 문구가 보이고 다시 조회해 코드가 보인다 (3절 5xx 행, 5절 상태 표시 error)', async () => {
    let regionRequests = 0;
    const { handle } = signupAnswering();
    const { fetchMock } = enter((request) => {
      if (request.url === '/api/codes/REGION') {
        regionRequests += 1;
        if (regionRequests <= 2) {
          return failure(500, 'INTERNAL_ERROR')();
        }
      }
      return handle(request);
    });
    const user = userEvent.setup();

    const retry = await screen.findByRole('button', { name: '다시 시도' }, { timeout: 3000 });
    expect(screen.getByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(screen.getByLabelText('이메일')).toBeEnabled();
    await user.click(retry);

    await user.click(screen.getByRole('combobox', { name: '지역(선택)' }));
    await waitFor(() =>
      expect(screen.getAllByRole('option').map((option) => option.textContent)).toEqual([
        '선택하지 않음',
        '전남',
        '경북',
      ]),
    );
    expect(screen.queryByRole('button', { name: '다시 시도' })).not.toBeInTheDocument();
    expect(requestsOf(fetchMock).filter((r) => r === 'GET /api/codes/REGION')).toHaveLength(3);
  });

  it('[MEM-01] Given 필수 입력이 비어 있음, When 제출, Then 요청하지 않고 각 필드 아래 "필수 항목입니다. 값을 입력하거나 고르세요."가 보이고 첫 오류 필드에 포커스가 간다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await screen.findByLabelText('이메일');

    await user.click(submitButton());

    for (const label of ['이메일', '비밀번호', '비밀번호 확인', '이름', '연락처']) {
      expect(screen.getByLabelText(label)).toHaveAccessibleDescription(REQUIRED);
    }
    expect(screen.getByLabelText('이메일')).toHaveFocus();
    expect(bodies).toHaveLength(0);
  });

  it('[MEM-01] Given email 형식 위반, When email에서 포커스가 빠짐, Then email 아래 5절 email 문구가 보인다', async () => {
    enter(signupAnswering().handle);
    const user = userEvent.setup();
    const email = await screen.findByLabelText('이메일');

    await user.type(email, 'farmer.example.com');
    await user.tab();

    expect(email).toHaveAccessibleDescription(
      '이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.',
    );
  });

  it('[MEM-01] Given 오류가 보이는 필드, When 값을 고침, Then 다시 검사해 오류가 사라진다 (5절 "입력 검증 문구")', async () => {
    enter(signupAnswering().handle);
    const user = userEvent.setup();
    const phone = await screen.findByLabelText('연락처');
    await user.type(phone, '0101234');
    await user.tab();
    expect(phone).toHaveAccessibleDescription(
      '연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.',
    );

    await user.clear(phone);
    await user.type(phone, '010-1234-5678');

    expect(phone).not.toHaveAccessibleDescription();
    expect(phone).not.toHaveAttribute('aria-invalid');
  });

  it('[MEM-01] Given 가입 API가 429 SIGNUP_LIMIT, When 제출, Then 폼 위 오류 박스에 오늘 가입 한도 안내가 보이고 가입 화면에 남는다', async () => {
    enter(signupAnswering(failure(429, 'SIGNUP_LIMIT')).handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    expect(
      await screen.findByText(
        '이 인터넷 연결에서 오늘 가입할 수 있는 수를 다 채웠어요. 내일 다시 가입해 주세요.',
      ),
    ).toBeVisible();
    expect(currentLocation()).toBe('/signup');
    expect(screen.getByLabelText('이메일')).toHaveValue('farmer@example.com');
    expect(screen.getByLabelText('이름')).toHaveValue('김농부');
  });

  it('[MEM-01] Given 가입 API가 409 DUPLICATE이고 fieldErrors에 email, When 제출, Then email 아래 서버 fieldErrors[].message가 보이고 입력값이 유지된다', async () => {
    enter(
      signupAnswering(
        failure(409, 'DUPLICATE', [{ field: 'email', message: '이미 가입된 이메일입니다.' }]),
      ).handle,
    );
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    const email = screen.getByLabelText('이메일');
    await waitFor(() => expect(email).toHaveAccessibleDescription('이미 가입된 이메일입니다.'));
    expect(email).toHaveValue('farmer@example.com');
    expect(screen.getByLabelText('이름')).toHaveValue('김농부');
    expect(currentLocation()).toBe('/signup');
  });

  it('[MEM-01] Given 가입 API가 400 INVALID_INPUT이고 fieldErrors에 phone, When 제출, Then phone 아래 서버 문구가 보이고 phone에 포커스가 간다', async () => {
    enter(
      signupAnswering(
        failure(400, 'INVALID_INPUT', [{ field: 'phone', message: '서버가 거절한 연락처입니다.' }]),
      ).handle,
    );
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    const phone = screen.getByLabelText('연락처');
    await waitFor(() => expect(phone).toHaveAccessibleDescription('서버가 거절한 연락처입니다.'));
    expect(phone).toHaveFocus();
  });

  it('[MEM-01] Given 가입 API가 400 INVALID_INPUT이고 fieldErrors가 비었음, When 제출, Then 폼 상단 오류 박스에 "입력값을 확인해 주세요."가 보인다', async () => {
    enter(signupAnswering(failure(400, 'INVALID_INPUT')).handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    const form = screen.getByRole('form', { name: '가입' });
    expect(await within(form).findByRole('alert')).toHaveTextContent('입력값을 확인해 주세요.');
  });

  it('[MEM-01] Given 가입 API가 500, When 제출, Then 토스트에 5xx 문구가 보이고 입력값이 유지된다', async () => {
    enter(signupAnswering(failure(500, 'INTERNAL_ERROR')).handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    await waitFor(() =>
      expect(screen.getByRole('alert')).toHaveTextContent(
        '잠시 문제가 생겼어요. 다시 시도해 주세요.',
      ),
    );
    expect(screen.getByLabelText('이메일')).toHaveValue('farmer@example.com');
    expect(screen.getByRole('checkbox', { name: TERMS })).toBeChecked();
    expect(currentLocation()).toBe('/signup');
  });

  it('[MEM-10] Given 가입 화면, When 렌더, Then 동의 체크박스 두 개가 해제 상태로 보이고 [내용 보기]를 누르면 4.3의 고정 문구가 펼쳐진다', async () => {
    enter(signupAnswering().handle);
    const user = userEvent.setup();

    const terms = await screen.findByRole('checkbox', { name: TERMS });
    const privacy = screen.getByRole('checkbox', { name: PRIVACY });
    expect(terms).not.toBeChecked();
    expect(privacy).not.toBeChecked();
    expect(screen.queryByText(TERMS_TEXT)).not.toBeInTheDocument();
    expect(screen.queryByText(PRIVACY_TEXT)).not.toBeInTheDocument();

    const [showTerms, showPrivacy] = screen.getAllByRole('button', { name: '내용 보기' });
    await user.click(showTerms ?? terms);
    expect(screen.getByText(TERMS_TEXT)).toBeVisible();
    await user.click(showPrivacy ?? privacy);
    expect(screen.getByText(PRIVACY_TEXT)).toBeVisible();
  });

  it.each([
    [TERMS, PRIVACY, '이용약관에 동의해야 가입할 수 있습니다.'],
    [PRIVACY, TERMS, '개인정보 수집·이용에 동의해야 가입할 수 있습니다.'],
  ])(
    '[MEM-10] Given "%s"를 체크하지 않음, When [가입하기], Then 요청하지 않고 그 체크박스 아래에 5절 문구가 보인다',
    async (unchecked, checked, message) => {
      const { handle, bodies } = signupAnswering();
      enter(handle);
      const user = userEvent.setup();
      await fillValid(user, { agree: false });
      await user.click(screen.getByRole('checkbox', { name: checked }));

      await user.click(submitButton());

      expect(screen.getByRole('checkbox', { name: unchecked })).toHaveAccessibleDescription(
        message,
      );
      expect(screen.getByRole('checkbox', { name: checked })).not.toHaveAccessibleDescription();
      expect(bodies).toHaveLength(0);
    },
  );

  it('[MEM-10] Given 둘 다 체크, When [가입하기], Then POST /api/auth/signup 본문에 agreeTerms, agreePrivacy가 true다', async () => {
    const { handle, bodies } = signupAnswering();
    enter(handle);
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    await waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).toEqual({
      email: 'farmer@example.com',
      password: 'farm1234',
      name: '김농부',
      phone: '010-1234-5678',
      agreeTerms: true,
      agreePrivacy: true,
    });
  });

  it('[MEM-10] Given 서버가 field agreeTerms의 400 INVALID_INPUT, When 응답, Then 그 체크박스 아래에 서버 문구가 보인다', async () => {
    enter(
      signupAnswering(
        failure(400, 'INVALID_INPUT', [
          { field: 'agreeTerms', message: '이용약관에 동의해야 가입할 수 있습니다.' },
        ]),
      ).handle,
    );
    const user = userEvent.setup();
    await fillValid(user);

    await user.click(submitButton());

    await waitFor(() =>
      expect(screen.getByRole('checkbox', { name: TERMS })).toHaveAccessibleDescription(
        '이용약관에 동의해야 가입할 수 있습니다.',
      ),
    );
  });
});
