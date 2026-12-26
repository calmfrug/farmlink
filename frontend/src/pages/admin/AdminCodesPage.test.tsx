import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { choose } from './selector';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import { codeItem } from '../../testing/codes';

const SEOUL = {
  code: 'SEOUL',
  codeName: '서울',
  groupCode: 'REGION',
  sortOrder: 1,
  useYn: 'Y',
} satisfies components['schemas']['CodeItem'];
const BUSAN = {
  code: 'BUSAN',
  codeName: '부산',
  groupCode: 'REGION',
  sortOrder: 2,
  useYn: 'N',
} satisfies components['schemas']['CodeItem'];

const MESSAGES = {
  INVALID_STATE: '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.',
  NOT_FOUND: '요청한 내용을 찾을 수 없어요',
} as const;
const CODE_MESSAGE = '코드는 영문 대문자, 숫자, _로 20자 이하로 입력하세요.';
const CODE_NAME_MESSAGE = '코드 이름은 1~50자로 입력하세요.';
const SORT_ORDER_MESSAGE = '0 이상의 숫자만 입력하세요.';
const DUPLICATE_MESSAGE = '이미 있는 코드입니다.';

type Answer = () => Response;
type Sent = { method: string; url: string; body: unknown };

function codesApi({
  items = [SEOUL, BUSAN],
  create = () => json(201, SEOUL),
  update = () => json(200, SEOUL),
  sent = [],
}: {
  items?: readonly components['schemas']['CodeItem'][];
  create?: Answer;
  update?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url.startsWith('/api/admin/codes/')) {
      return Promise.resolve(json(200, items));
    }
    if (method === 'POST' && url.startsWith('/api/admin/codes/')) {
      sent.push(request);
      return Promise.resolve(create());
    }
    if (method === 'PATCH' && url.startsWith('/api/admin/codes/')) {
      sent.push(request);
      return Promise.resolve(update());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/admin/codes') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function addForm() {
  return within(screen.getByRole('form', { name: '코드 추가' }));
}

function rowOf(code: string) {
  return within(screen.getByRole('row', { name: new RegExp(`^${code} `) }));
}

describe('관리자 공통코드', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[ADM-01] Given URL에 group 없음, When 렌더, Then REGION 그룹을 GET /api/admin/codes/REGION으로 조회한다', async () => {
    const { fetchMock } = enter(codesApi());
    await screen.findByText('SEOUL');

    expect(requestsOf(fetchMock)).toContain('GET /api/admin/codes/REGION');
  });

  it('[ADM-01] Given 관리자 공통코드 화면, When 렌더, Then 그룹 선택에 "품목"이 있고 "작물"은 없다', async () => {
    enter(codesApi(), '/admin/codes');

    expect(await screen.findByRole('button', { name: '품목' })).toBeVisible();
    expect(screen.queryByRole('button', { name: '작물' })).not.toBeInTheDocument();
  });

  it('[ADM-01] Given URL group=CROP, When 렌더, Then CROP 그룹을 조회한다', async () => {
    const { fetchMock } = enter(codesApi(), '/admin/codes?group=CROP');
    await screen.findByText('SEOUL');

    expect(requestsOf(fetchMock)).toContain('GET /api/admin/codes/CROP');
  });

  it('[ADM-01] Given CodeItem 목록, When 렌더, Then 행에 code, codeName, sortOrder, useYn이 보이고 페이지 이동이 없다', async () => {
    enter(codesApi());
    await screen.findByText('SEOUL');

    const seoul = rowOf('SEOUL');
    expect(seoul.getByText('서울')).toBeVisible();
    expect(seoul.getByText('1')).toBeVisible();
    expect(seoul.getByText('사용')).toBeVisible();
    expect(rowOf('BUSAN').getByText('사용 안 함')).toBeVisible();
    expect(screen.queryByRole('navigation', { name: /페이지/ })).toBeNull();
  });

  it('[ADM-01] Given 0건, When 렌더, Then "등록된 코드가 없어요."다', async () => {
    enter(codesApi({ items: [] }));

    expect(await screen.findByText('등록된 코드가 없어요.')).toBeVisible();
  });

  it('[ADM-01] Given group REGION, When 렌더, Then [추가] 입력 줄과 행 [수정]이 보인다', async () => {
    enter(codesApi());
    await screen.findByText('SEOUL');

    expect(screen.getByRole('button', { name: '추가' })).toBeVisible();
    expect(screen.getAllByRole('button', { name: '수정' })).toHaveLength(2);
  });

  it('[ADM-01] Given group REPORT_REASON, When 렌더, Then [추가]와 [수정]이 없다', async () => {
    enter(codesApi(), '/admin/codes?group=REPORT_REASON');
    await screen.findByText('SEOUL');

    expect(screen.queryByRole('button', { name: '추가' })).toBeNull();
    expect(screen.queryByRole('button', { name: '수정' })).toBeNull();
  });

  it('[ADM-01] Given code가 소문자와 길이 초과, When blur, Then 5절 code 문구다', async () => {
    const user = userEvent.setup();
    enter(codesApi());
    await screen.findByText('SEOUL');

    const code = addForm().getByRole('textbox', { name: '코드' });
    await user.type(code, 'seoul');
    await user.tab();
    expect(await addForm().findByText(CODE_MESSAGE)).toBeVisible();

    await user.clear(code);
    await user.type(code, 'A'.repeat(21));
    await user.tab();
    expect(await addForm().findByText(CODE_MESSAGE)).toBeVisible();
  });

  it('[ADM-01] Given codeName이 51자, When blur, Then 5절 codeName 문구다', async () => {
    const user = userEvent.setup();
    enter(codesApi());
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '코드 이름' }), '가'.repeat(51));
    await user.tab();

    expect(await addForm().findByText(CODE_NAME_MESSAGE)).toBeVisible();
  });

  it('[ADM-01] Given sortOrder가 음수, When blur, Then "0 이상의 숫자만 입력하세요."다', async () => {
    const user = userEvent.setup();
    enter(codesApi());
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '정렬 순서' }), '-1');
    await user.tab();

    expect(await addForm().findByText(SORT_ORDER_MESSAGE)).toBeVisible();
  });

  it('[ADM-01] Given [추가] 입력 줄, When 유효한 값으로 추가, Then POST 뒤 [admin, codes, group]과 [codes, group]이 무효화된다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { client } = enter(codesApi({ sent }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '코드' }), 'DAEGU');
    await user.type(addForm().getByRole('textbox', { name: '코드 이름' }), '대구');
    await user.type(addForm().getByRole('textbox', { name: '정렬 순서' }), '3');
    await user.click(addForm().getByRole('button', { name: '추가' }));

    await waitFor(() =>
      expect(sent).toEqual([
        expect.objectContaining({
          method: 'POST',
          url: '/api/admin/codes/REGION',
          body: { code: 'DAEGU', codeName: '대구', sortOrder: 3 },
        }),
      ]),
    );
    await waitFor(() => {
      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'codes', 'REGION'] });
      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['codes', 'REGION'] });
    });
    expect(addForm().getByRole('textbox', { name: '코드' })).toHaveValue('');
  });

  it('[ADM-01] Given 브라우저가 코드 응답을 10분 보관함, When 코드를 추가, Then 보관한 응답을 건너뛰고 코드를 새로 받는다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(codesApi());
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '코드' }), 'DAEGU');
    await user.type(addForm().getByRole('textbox', { name: '코드 이름' }), '대구');
    await user.type(addForm().getByRole('textbox', { name: '정렬 순서' }), '3');
    await user.click(addForm().getByRole('button', { name: '추가' }));

    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/codes/REGION',
        expect.objectContaining({ cache: 'reload' }),
      ),
    );
  });

  it('[ADM-01] Given 추가가 409 DUPLICATE이고 fieldErrors에 code, When 추가, Then code 필드 아래 서버 문구다', async () => {
    const user = userEvent.setup();
    enter(
      codesApi({
        create: () =>
          json(409, {
            code: 'DUPLICATE',
            message: '',
            fieldErrors: [{ field: 'code', message: DUPLICATE_MESSAGE }],
          }),
      }),
    );
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '코드' }), 'SEOUL');
    await user.type(addForm().getByRole('textbox', { name: '코드 이름' }), '서울');
    await user.type(addForm().getByRole('textbox', { name: '정렬 순서' }), '1');
    await user.click(addForm().getByRole('button', { name: '추가' }));

    expect(await addForm().findByText(DUPLICATE_MESSAGE)).toBeVisible();
  });

  it('[ADM-01] Given 추가가 409 DUPLICATE이고 fieldErrors에 code, When 추가, Then 요청이 끝난 뒤 code 입력에 포커스가 있다', async () => {
    const user = userEvent.setup();
    enter(
      codesApi({
        create: () =>
          json(409, {
            code: 'DUPLICATE',
            message: '',
            fieldErrors: [{ field: 'code', message: DUPLICATE_MESSAGE }],
          }),
      }),
    );
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '코드' }), 'SEOUL');
    await user.type(addForm().getByRole('textbox', { name: '코드 이름' }), '서울');
    await user.type(addForm().getByRole('textbox', { name: '정렬 순서' }), '1');
    await user.click(addForm().getByRole('button', { name: '추가' }));

    await waitFor(() => expect(addForm().getByRole('textbox', { name: '코드' })).toHaveFocus());
  });

  it('[ADM-01] Given 추가가 400 INVALID_INPUT(필드 없음), When 추가, Then 폼 오류 박스가 보이고 입력은 그대로다', async () => {
    const user = userEvent.setup();
    enter(
      codesApi({
        create: () => json(400, { code: 'INVALID_INPUT', message: '', fieldErrors: [] }),
      }),
    );
    await screen.findByText('SEOUL');

    await user.type(addForm().getByRole('textbox', { name: '코드' }), 'NEW');
    await user.type(addForm().getByRole('textbox', { name: '코드 이름' }), '새 코드');
    await user.type(addForm().getByRole('textbox', { name: '정렬 순서' }), '3');
    await user.click(addForm().getByRole('button', { name: '추가' }));

    expect(await addForm().findByRole('alert')).toBeVisible();
    expect(addForm().getByRole('textbox', { name: '코드' })).toHaveValue('NEW');
    expect(addForm().getByRole('button', { name: '추가' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[ADM-01] Given 수정 저장이 400 INVALID_INPUT(필드 없음), When 저장, Then 폼 오류 박스가 보이고 입력은 그대로다', async () => {
    const user = userEvent.setup();
    enter(
      codesApi({
        update: () => json(400, { code: 'INVALID_INPUT', message: '', fieldErrors: [] }),
      }),
    );
    await screen.findByText('SEOUL');

    await user.click(rowOf('SEOUL').getByRole('button', { name: '수정' }));
    const edit = within(screen.getByRole('form', { name: 'SEOUL 수정' }));
    await choose(user, edit.getByRole('combobox', { name: '사용 여부' }), '사용 안 함');
    await user.click(edit.getByRole('button', { name: '저장' }));

    expect(await edit.findByRole('alert')).toBeVisible();
    expect(edit.getByRole('combobox', { name: '사용 여부' })).toHaveTextContent('사용 안 함');
    expect(edit.getByRole('button', { name: '저장' })).not.toHaveAttribute('aria-disabled', 'true');
  });

  it('[ADM-01] Given 행 [수정], When useYn을 N으로 바꿔 저장, Then PATCH 본문에 useYn만 있고 성공 뒤 같은 두 키가 무효화된다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { client } = enter(codesApi({ sent }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await screen.findByText('SEOUL');

    await user.click(rowOf('SEOUL').getByRole('button', { name: '수정' }));
    const edit = within(screen.getByRole('form', { name: 'SEOUL 수정' }));
    await choose(user, edit.getByRole('combobox', { name: '사용 여부' }), '사용 안 함');
    await user.click(edit.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(sent).toEqual([
        expect.objectContaining({
          method: 'PATCH',
          url: '/api/admin/codes/REGION/SEOUL',
          body: { useYn: 'N' },
        }),
      ]),
    );
    await waitFor(() => {
      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'codes', 'REGION'] });
      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['codes', 'REGION'] });
    });
  });

  it.each([
    [409, 'INVALID_STATE', MESSAGES.INVALID_STATE],
    [404, 'NOT_FOUND', MESSAGES.NOT_FOUND],
  ] as const)(
    '[ADM-01] Given 수정이 %i %s, When 저장, Then 3절 토스트 뒤 목록 새로고침이고 수정 줄이 닫힌다',
    async (status, code, message) => {
      const user = userEvent.setup();
      const { fetchMock } = enter(
        codesApi({
          update: () => json(status, { code, message: '', fieldErrors: [] }),
        }),
      );
      await screen.findByText('SEOUL');

      await user.click(rowOf('SEOUL').getByRole('button', { name: '수정' }));
      const edit = within(screen.getByRole('form', { name: 'SEOUL 수정' }));
      await choose(user, edit.getByRole('combobox', { name: '사용 여부' }), '사용 안 함');
      await user.click(edit.getByRole('button', { name: '저장' }));

      expect(await screen.findByText(message)).toBeVisible();
      await waitFor(() =>
        expect(
          requestsOf(fetchMock).filter((line) => line === 'GET /api/admin/codes/REGION'),
        ).toHaveLength(2),
      );
      expect(screen.queryByRole('form', { name: 'SEOUL 수정' })).not.toBeInTheDocument();
    },
  );

  it('[ADM-01] Given 캐시된 WORK_TYPE과 CROP에 같은 ETC가 있고 CROP에서 수정 줄을 연 상태, When 그룹을 WORK_TYPE으로 바꿈, Then 수정 줄이 닫히고 WORK_TYPE 행이 읽기 상태다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const etc = (groupCode: 'CROP' | 'WORK_TYPE', codeName: string) =>
      codeItem(groupCode, 'ETC', codeName);
    const base = codesApi({ sent });
    enter((request) => {
      if (request.method === 'GET' && request.url === '/api/admin/codes/CROP') {
        return Promise.resolve(json(200, [etc('CROP', '기타 작물')]));
      }
      if (request.method === 'GET' && request.url === '/api/admin/codes/WORK_TYPE') {
        return Promise.resolve(json(200, [etc('WORK_TYPE', '기타 작업')]));
      }
      return base(request);
    }, '/admin/codes?group=WORK_TYPE');
    await screen.findByText('기타 작업');

    await user.click(screen.getByRole('button', { name: '품목' }));
    await screen.findByText('기타 작물');
    await user.click(rowOf('ETC').getByRole('button', { name: '수정' }));
    const edit = within(screen.getByRole('form', { name: 'ETC 수정' }));
    await user.clear(edit.getByRole('textbox', { name: '코드 이름' }));
    await user.type(edit.getByRole('textbox', { name: '코드 이름' }), '기타작물');
    await user.click(screen.getByRole('button', { name: '작업 종류' }));

    expect(await screen.findByText('기타 작업')).toBeVisible();
    expect(screen.queryByRole('form', { name: 'ETC 수정' })).not.toBeInTheDocument();
    expect(sent).toEqual([]);
  });

  it('(ID 없음) Given 공통코드, When "품목" 칩을 누름, Then URL이 group=CROP이고 열려 있던 수정 줄이 닫힌다', async () => {
    const user = userEvent.setup();
    enter(codesApi());
    await screen.findByText('SEOUL');
    await user.click(rowOf('SEOUL').getByRole('button', { name: '수정' }));
    expect(screen.getByRole('form', { name: 'SEOUL 수정' })).toBeVisible();

    await user.click(screen.getByRole('button', { name: '품목' }));

    expect(currentLocation()).toContain('group=CROP');
    expect(screen.getByRole('button', { name: '품목' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.queryByRole('form', { name: 'SEOUL 수정' })).not.toBeInTheDocument();
  });

  it('[ADM-01] Given 수정 저장이 500, When 저장, Then 토스트만 보이고 수정 줄과 입력값이 그대로다', async () => {
    const user = userEvent.setup();
    enter(
      codesApi({
        update: () => json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      }),
    );
    await screen.findByText('SEOUL');

    await user.click(rowOf('SEOUL').getByRole('button', { name: '수정' }));
    const edit = within(screen.getByRole('form', { name: 'SEOUL 수정' }));
    await user.clear(edit.getByRole('textbox', { name: '코드 이름' }));
    await user.type(edit.getByRole('textbox', { name: '코드 이름' }), '서울특별시');
    await user.click(edit.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(edit.getByRole('button', { name: '저장' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    expect(screen.getByRole('form', { name: 'SEOUL 수정' })).toBeVisible();
    expect(edit.getByRole('textbox', { name: '코드 이름' })).toHaveValue('서울특별시');
  });

  it('[ADM-01] Given 모든 요청이 네트워크 오류, When 저장, Then 목록 다시 받기가 실패해도 수정 줄과 입력값이 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = codesApi();
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    await screen.findByText('SEOUL');

    await user.click(rowOf('SEOUL').getByRole('button', { name: '수정' }));
    const edit = within(screen.getByRole('form', { name: 'SEOUL 수정' }));
    await user.clear(edit.getByRole('textbox', { name: '코드 이름' }));
    await user.type(edit.getByRole('textbox', { name: '코드 이름' }), '서울특별시');
    offline = true;
    await user.click(edit.getByRole('button', { name: '저장' }));

    await waitFor(
      () =>
        expect(
          within(screen.getByRole('form', { name: 'SEOUL 수정' })).getByRole('button', {
            name: '저장',
          }),
        ).not.toHaveAttribute('aria-busy'),
      { timeout: 4000 },
    );
    expect(
      within(screen.getByRole('form', { name: 'SEOUL 수정' })).getByRole('textbox', {
        name: '코드 이름',
      }),
    ).toHaveValue('서울특별시');
  });
});

describe('관리자 공통코드 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[ADM-01] Given 받은 코드 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(codesApi());
    await screen.findByText('SEOUL');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText('SEOUL')).toBeVisible();
  });
});
