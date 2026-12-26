import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { errorView } from '../lib/errors';
import { ApiError, api, download, requestJson, setNavigator } from './client';
import { queryClient } from './queryClient';

const GENERIC_MESSAGE = '잠시 문제가 생겼어요. 다시 시도해 주세요.';

function jsonResponse(status: number, body: unknown, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });
}

function errorResponse(status: number, code: string, headers: Record<string, string> = {}) {
  return jsonResponse(status, { code, message: '서버 문구', fieldErrors: [] }, headers);
}

function requestAt(fetchMock: Mock<typeof fetch>, index: number) {
  const call = fetchMock.mock.calls[index];
  if (call === undefined) {
    throw new Error(`fetch 호출 ${index}이 없다`);
  }
  const [url, options = {}] = call;
  return { url, method: options.method ?? 'GET', options, headers: new Headers(options.headers) };
}

async function caught(promise: Promise<unknown>): Promise<ApiError> {
  try {
    await promise;
  } catch (error) {
    if (error instanceof ApiError) {
      return error;
    }
    throw error;
  }
  throw new Error('ApiError가 나지 않았다');
}

describe('api', () => {
  let fetchMock: Mock<typeof fetch>;

  beforeEach(() => {
    fetchMock = vi.fn<typeof fetch>();
    vi.stubGlobal('fetch', fetchMock);
    document.cookie = 'XSRF-TOKEN=token-1';
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
    window.history.pushState({}, '', '/');
    queryClient.clear();
  });

  it.each(['POST', 'PUT', 'PATCH', 'DELETE'])(
    '(ID 없음) Given XSRF-TOKEN 쿠키가 있음, When %s 요청, Then X-XSRF-TOKEN 헤더가 쿠키 값이다',
    async (method) => {
      fetchMock.mockResolvedValue(new Response(null, { status: 204 }));

      await requestJson('/api/things', { method });

      expect(requestAt(fetchMock, 0).headers.get('X-XSRF-TOKEN')).toBe('token-1');
    },
  );

  it('(ID 없음) Given 경로 변수와 값이 없는 쿼리, When api() 호출, Then 변수를 인코딩해 채우고 값이 있는 쿼리만 보낸다', async () => {
    fetchMock.mockImplementation(() => Promise.resolve(jsonResponse(200, [])));

    await api('GET', '/api/codes/{groupCode}', { path: { groupCode: 'A/B' } });
    await api('GET', '/api/jobs/mine', { query: { page: '0', status: undefined } });

    expect(requestAt(fetchMock, 0).url).toBe('/api/codes/A%2FB');
    expect(requestAt(fetchMock, 1).url).toBe('/api/jobs/mine?page=0');
  });

  it('(ID 없음) Given 객체 본문과 추가 헤더, When api() 호출, Then JSON 본문과 두 헤더를 함께 보낸다', async () => {
    fetchMock.mockResolvedValue(jsonResponse(200, {}));

    await api('PATCH', '/api/members/me/notification-setting', {
      body: { pushEnabled: true },
      headers: { 'Idempotency-Key': 'key-1' },
    });

    const { method, options, headers } = requestAt(fetchMock, 0);
    expect(method).toBe('PATCH');
    expect(options.body).toBe('{"pushEnabled":true}');
    expect(headers.get('Content-Type')).toBe('application/json');
    expect(headers.get('Idempotency-Key')).toBe('key-1');
  });

  it('(ID 없음) Given FormData 본문, When api() 호출, Then Content-Type을 정하지 않고 그대로 보낸다', async () => {
    fetchMock.mockResolvedValue(jsonResponse(201, {}));
    const body = new FormData();

    await api('POST', '/api/jobs/{id}/files', { path: { id: 1 }, body });

    const { url, options, headers } = requestAt(fetchMock, 0);
    expect(url).toBe('/api/jobs/1/files');
    expect(options.body).toBe(body);
    expect(headers.has('Content-Type')).toBe(false);
  });

  it('(ID 없음) Given XSRF-TOKEN 쿠키가 있음, When GET 요청, Then X-XSRF-TOKEN 헤더가 없다', async () => {
    fetchMock.mockResolvedValue(jsonResponse(200, { ok: true }));

    await requestJson('/api/things');

    expect(requestAt(fetchMock, 0).headers.has('X-XSRF-TOKEN')).toBe(false);
  });

  it.each(['GET', 'POST'])(
    '(ID 없음) Given 모든 요청, When api()로 %s 호출, Then fetch 옵션 credentials가 include다',
    async (method) => {
      fetchMock.mockResolvedValue(jsonResponse(200, { ok: true }));

      await requestJson('/api/things', { method });

      expect(requestAt(fetchMock, 0).options.credentials).toBe('include');
    },
  );

  it('(ID 없음) Given 변경 요청이 403 CSRF_INVALID, When api() 호출, Then GET /api/auth/csrf 1회 뒤 같은 요청을 1회 다시 보내고 두 번째 응답을 돌려준다', async () => {
    fetchMock
      .mockResolvedValueOnce(errorResponse(403, 'CSRF_INVALID'))
      .mockImplementationOnce(() => {
        document.cookie = 'XSRF-TOKEN=token-2';
        return Promise.resolve(jsonResponse(200, { token: 'token-2', headerName: 'X-XSRF-TOKEN' }));
      })
      .mockResolvedValueOnce(jsonResponse(200, { id: 7 }));

    const result = await requestJson<{ id: number }>('/api/jobs/1/applications', {
      method: 'POST',
    });

    expect(result).toEqual({ id: 7 });
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(requestAt(fetchMock, 1)).toMatchObject({ url: '/api/auth/csrf', method: 'GET' });
    expect(requestAt(fetchMock, 2)).toMatchObject({
      url: '/api/jobs/1/applications',
      method: 'POST',
    });
    expect(requestAt(fetchMock, 2).headers.get('X-XSRF-TOKEN')).toBe('token-2');
  });

  it('(ID 없음) Given 다시 보낸 요청도 403 CSRF_INVALID, When api() 호출, Then 세 번째 요청은 없고 5xx와 같은 문구로 처리된다', async () => {
    fetchMock
      .mockResolvedValueOnce(errorResponse(403, 'CSRF_INVALID'))
      .mockResolvedValueOnce(jsonResponse(200, { token: 't', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(errorResponse(403, 'CSRF_INVALID'));

    const error = await caught(requestJson('/api/jobs/1/applications', { method: 'POST' }));

    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(errorView(error, 'action').message).toBe(GENERIC_MESSAGE);
  });

  it('(ID 없음) Given 다시 보낸 요청이 409 INVALID_STATE, When api() 호출, Then INVALID_STATE ApiError를 던진다', async () => {
    fetchMock
      .mockResolvedValueOnce(errorResponse(403, 'CSRF_INVALID'))
      .mockResolvedValueOnce(jsonResponse(200, { token: 't', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(errorResponse(409, 'INVALID_STATE'));

    const error = await caught(requestJson('/api/applications/3/accept', { method: 'POST' }));

    expect(error).toMatchObject({ status: 409, code: 'INVALID_STATE' });
  });

  it('(ID 없음) Given 보호된 API가 401, When /my/jobs에서 호출, Then 캐시가 비고 /login?next=%2Fmy%2Fjobs로 이동한다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    window.history.pushState({}, '', '/my/jobs');
    queryClient.setQueryData(['jobs', 'mine', {}], { content: [] });
    fetchMock.mockResolvedValue(errorResponse(401, 'UNAUTHORIZED'));

    const error = await caught(requestJson('/api/jobs/mine'));

    expect(error.code).toBe('UNAUTHORIZED');
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
    expect(navigate).toHaveBeenCalledWith('/login?next=%2Fmy%2Fjobs&expired=1');
  });

  it('(ID 없음) Given POST /api/auth/login이 401, When api() 호출, Then 이동하지 않고 UNAUTHORIZED ApiError를 던진다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    fetchMock.mockResolvedValue(errorResponse(401, 'UNAUTHORIZED'));

    const error = await caught(requestJson('/api/auth/login', { method: 'POST' }));

    expect(error).toMatchObject({ status: 401, code: 'UNAUTHORIZED' });
    expect(navigate).not.toHaveBeenCalled();
  });

  it('(ID 없음) Given 오류 응답 {code, message, fieldErrors}, When ApiError 변환, Then 세 값이 그대로 담긴다', async () => {
    const fieldErrors = [{ field: 'title', message: '제목은 2~100자로 입력하세요.' }];
    fetchMock.mockResolvedValue(
      jsonResponse(400, {
        code: 'INVALID_INPUT',
        message: '입력값이 올바르지 않습니다.',
        fieldErrors,
      }),
    );

    const error = await caught(requestJson('/api/jobs', { method: 'POST' }));

    expect(error).toMatchObject({
      status: 400,
      code: 'INVALID_INPUT',
      message: '입력값이 올바르지 않습니다.',
      fieldErrors,
    });
  });

  it('(ID 없음) Given 오류 본문이 JSON이 아님, When ApiError 변환, Then status 0, code 없음이고 5xx 문구로 처리된다', async () => {
    fetchMock.mockResolvedValue(new Response('<html>bad gateway</html>', { status: 502 }));

    const error = await caught(requestJson('/api/jobs'));

    expect(error).toMatchObject({ status: 0, code: null });
    expect(errorView(error, 'action').message).toBe(GENERIC_MESSAGE);
  });

  it('(ID 없음) Given fetch가 실패, When ApiError 변환, Then status 0, code 없음이고 5xx 문구로 처리된다', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'));

    const error = await caught(requestJson('/api/jobs'));

    expect(error).toMatchObject({ status: 0, code: null });
    expect(errorView(error, 'action').message).toBe(GENERIC_MESSAGE);
  });

  it.each<[string, boolean]>([
    ['보낸 뒤', false],
    ['보내기 전에', true],
  ])('(ID 없음) Given 취소 신호, When %s 취소, Then fetch도 끊긴다', async (_when, before) => {
    fetchMock.mockImplementation(
      (_url, options) =>
        new Promise<Response>((_resolve, reject) => {
          const abort = () => reject(new DOMException('aborted', 'AbortError'));
          if (options?.signal?.aborted) {
            abort();
          }
          options?.signal?.addEventListener('abort', abort);
        }),
    );
    const canceller = new AbortController();
    if (before) {
      canceller.abort();
    }

    const pending = caught(requestJson('/api/jobs', { signal: canceller.signal }));
    canceller.abort();

    expect(requestAt(fetchMock, 0).options.signal?.aborted).toBe(true);
    expect(await pending).toMatchObject({ status: 0, code: null });
  });

  describe('요청 제한 시간', () => {
    beforeEach(() => {
      vi.useFakeTimers();
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    function hangUntilAborted(): void {
      fetchMock.mockImplementation(
        (_url, options) =>
          new Promise<Response>((_resolve, reject) => {
            options?.signal?.addEventListener('abort', () =>
              reject(new DOMException('aborted', 'AbortError')),
            );
          }),
      );
    }

    it('(ID 없음) Given 응답이 15초 안에 오지 않음, When api() 호출, Then 15초에 끊기고 status 0 오류가 난다', async () => {
      hangUntilAborted();

      const pending = caught(requestJson('/api/jobs'));
      await vi.advanceTimersByTimeAsync(14_999);
      expect(requestAt(fetchMock, 0).options.signal?.aborted).toBe(false);
      await vi.advanceTimersByTimeAsync(1);
      const error = await pending;

      expect(error).toMatchObject({ status: 0, code: null });
      expect(errorView(error, 'action').message).toBe(GENERIC_MESSAGE);
    });

    it('(ID 없음) Given 파일 업로드(FormData) 요청, When 응답이 오지 않음, Then 60초에 끊긴다', async () => {
      hangUntilAborted();
      const body = new FormData();
      body.append('file', new Blob(['x']), 'a.png');

      const pending = caught(requestJson('/api/jobs/1/files', { method: 'POST', body }));
      await vi.advanceTimersByTimeAsync(59_999);
      expect(requestAt(fetchMock, 0).options.signal?.aborted).toBe(false);
      await vi.advanceTimersByTimeAsync(1);

      expect(await pending).toMatchObject({ status: 0 });
    });

    function stalledBody(status: number): Response {
      return new Response(
        new ReadableStream({
          start(controller) {
            controller.enqueue(new TextEncoder().encode('{'));
          },
        }),
        { status },
      );
    }

    it('(ID 없음) Given 200 헤더 뒤 본문이 멈춤, When api() 호출, Then 15초에 status 0 오류가 난다', async () => {
      fetchMock.mockResolvedValue(stalledBody(200));

      const pending = caught(requestJson('/api/jobs'));
      await vi.advanceTimersByTimeAsync(15_000);

      expect(await pending).toMatchObject({ status: 0, code: null });
    });

    it('(ID 없음) Given 500 헤더 뒤 오류 본문이 멈춤, When api() 호출, Then 15초에 status 0 오류가 난다', async () => {
      fetchMock.mockResolvedValue(stalledBody(500));

      const pending = caught(requestJson('/api/jobs'));
      await vi.advanceTimersByTimeAsync(15_000);

      expect(await pending).toMatchObject({ status: 0, code: null });
    });

    it('(ID 없음) Given 엑셀 헤더 뒤 본문이 멈춤, When download() 호출, Then 60초에 status 0 오류가 난다', async () => {
      fetchMock.mockResolvedValue(stalledBody(200));

      const pending = caught(download('/api/admin/members/excel'));
      await vi.advanceTimersByTimeAsync(59_999);
      expect(requestAt(fetchMock, 0).options.signal?.aborted).toBe(false);
      await vi.advanceTimersByTimeAsync(1);

      expect(await pending).toMatchObject({ status: 0, code: null });
    });

    it('(ID 없음) Given CSRF 재발급 뒤 재전송이 응답하지 않음, When api() 호출, Then 재전송도 15초에 끊긴다', async () => {
      fetchMock
        .mockResolvedValueOnce(errorResponse(403, 'CSRF_INVALID'))
        .mockResolvedValueOnce(jsonResponse(200, { token: 't', headerName: 'X-XSRF-TOKEN' }));
      hangUntilAborted();

      const pending = caught(requestJson('/api/things', { method: 'POST' }));
      await vi.advanceTimersByTimeAsync(15_000);

      expect(await pending).toMatchObject({ status: 0 });
    });
  });

  it.each([
    [405, 'METHOD_NOT_ALLOWED'],
    [415, 'UNSUPPORTED_MEDIA_TYPE'],
  ])(
    '(ID 없음) Given %i 응답, When 처리, Then 5xx 문구이고 콘솔에 code와 X-Request-Id가 남는다',
    async (status, code) => {
      const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
      fetchMock.mockResolvedValue(errorResponse(status, code, { 'X-Request-Id': 'req-123' }));

      const error = await caught(requestJson('/api/jobs', { method: 'POST' }));

      expect(errorView(error, 'action').message).toBe(GENERIC_MESSAGE);
      expect(consoleError).toHaveBeenCalledWith(expect.stringContaining(code), 'req-123');
    },
  );
});

describe('download', () => {
  let fetchMock: Mock<typeof fetch>;

  beforeEach(() => {
    fetchMock = vi.fn<typeof fetch>();
    vi.stubGlobal('fetch', fetchMock);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  function xlsx(headers: Record<string, string> = {}) {
    return new Response('xlsx-bytes', { status: 200, headers });
  }

  it('[ADM-03] Given 응답 헤더 Content-Disposition에 파일명이 있음, When download(), Then 그 이름과 blob을 돌려준다', async () => {
    fetchMock.mockResolvedValue(
      xlsx({ 'Content-Disposition': 'attachment; filename="farmlink-stats-20261101.xlsx"' }),
    );

    const result = await download('/api/admin/stats/excel', {
      from: '2026-11-01',
      to: '2026-11-30',
    });

    expect(result.filename).toBe('farmlink-stats-20261101.xlsx');
    expect(await result.blob.text()).toBe('xlsx-bytes');
    expect(requestAt(fetchMock, 0).url).toBe(
      '/api/admin/stats/excel?from=2026-11-01&to=2026-11-30',
    );
  });

  it.each([
    ['/api/admin/stats/excel', 'farmlink-stats-20261212.xlsx'],
    ['/api/admin/settlements/excel', 'farmlink-settlements-20261212.xlsx'],
    ['/api/admin/members/excel', 'farmlink-members-20261212.xlsx'],
  ] as const)(
    '[ADM-03] Given Content-Disposition을 읽을 수 없는 응답과 가짜 시계, When %s를 download(), Then 기본 파일 이름은 %s다',
    async (path, expected) => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
      fetchMock.mockResolvedValue(xlsx());

      const result = await download(path);

      expect(result.filename).toBe(expected);
    },
  );

  it.each([
    ['따옴표 안 세미콜론', 'attachment; filename="a;b.xlsx"', 'a;b.xlsx'],
    ['UTF-8 아닌 charset', "attachment; filename*=ISO-8859-1''stats.xlsx", null],
    [
      'UTF-8 아닌 charset과 plain',
      'attachment; filename*=ISO-8859-1\'\'x.xlsx; filename="plain.xlsx"',
      'plain.xlsx',
    ],
    [
      '퍼센트 디코딩 실패와 plain',
      'attachment; filename*=UTF-8\'\'%E0%A4%A; filename="x.xlsx"',
      'x.xlsx',
    ],
    ['언어 태그', "attachment; filename*=UTF-8'ko'lang.xlsx", 'lang.xlsx'],
  ])(
    '[ADM-03] Given Content-Disposition이 %s, When download(), Then 파일 이름을 바르게 읽는다',
    async (_label, disposition, expected) => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
      fetchMock.mockResolvedValue(xlsx({ 'Content-Disposition': disposition }));

      const result = await download('/api/admin/stats/excel');

      expect(result.filename).toBe(expected ?? 'farmlink-stats-20261212.xlsx');
    },
  );

  it('[ADM-03] Given 409 TOO_MANY_ROWS JSON 응답, When download(), Then 그 오류의 ApiError를 던진다', async () => {
    fetchMock.mockResolvedValue(errorResponse(409, 'TOO_MANY_ROWS'));

    const error = await caught(download('/api/admin/members/excel'));

    expect(error).toMatchObject({ status: 409, code: 'TOO_MANY_ROWS' });
  });

  it('[ADM-03] Given 401 응답, When download(), Then api()처럼 로그인 화면으로 보낸다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    window.history.pushState({}, '', '/admin');
    fetchMock.mockResolvedValue(errorResponse(401, 'UNAUTHORIZED'));

    await caught(download('/api/admin/stats/excel'));

    expect(navigate).toHaveBeenCalledWith('/login?next=%2Fadmin&expired=1');
    window.history.pushState({}, '', '/');
    queryClient.clear();
  });
});
