import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  GoBackButton,
  currentLocation,
  expireSession,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'COMPLETED',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  startTime: '08:00',
  restMinutes: 0,
  regionName: '경북',
  dailyWage: 120000,
} satisfies components['schemas']['ApplicationJobSummary'];

const AS_WORKER = {
  workDates: ['2099-12-10', '2099-12-14'],
  id: 30,
  status: 'COMPLETED',
  canceledBy: null,
  appliedAt: '2099-12-02T10:15:00+09:00',
  finishedAt: '2099-12-14T18:20:00+09:00',
  job: JOB,
  poster: { id: 7, name: '박과수', phone: '010-0000-0007' },
  applicant: null,
  reviewable: true,
  myReviewWritten: false,
} satisfies components['schemas']['ApplicationItem'];

const AS_POSTER = {
  ...AS_WORKER,
  poster: null,
  applicant: {
    id: 9,
    name: '이일꾼',
    gradeCode: 'GOOD',
    avgRating: 4.5,
    completedCount: 3,
    noShowCount90d: 0,
  },
} satisfies components['schemas']['ApplicationItem'];

const FORM_ERROR_CLOSED = '평가 가능 기간이 지났어요.';
const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';
const DUPLICATE = '이미 처리된 요청이에요. 화면을 새로 불러왔어요.';

type Sent = { method: string; url: string; body: unknown };

function reviewApi({
  application = AS_WORKER,
  applicationAfterSave,
  save = () =>
    json(201, {
      id: 1,
      rating: 5,
      reviewerName: '김농부',
      createdAt: '2099-12-15T09:00:00+09:00',
    }),
  sent = [],
}: {
  application?: components['schemas']['ApplicationItem'];
  applicationAfterSave?: components['schemas']['ApplicationItem'];
  save?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  let saved = false;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/applications/30') {
      sent.push(request);
      return Promise.resolve(
        json(200, saved && applicationAfterSave !== undefined ? applicationAfterSave : application),
      );
    }
    if (method === 'POST' && url === '/api/applications/30/reviews') {
      sent.push(request);
      saved = true;
      return Promise.resolve(save());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/applications/30/review') {
  return renderAt({
    path,
    session: 'USER',
    routes: (
      <>
        <GoBackButton to="/my/applications" />
        <Routes>
          <Route path="/my/applications" element={<p>내 지원 화면</p>} />
          <Route path="/my/jobs/:id/applicants" element={<p>지원자 관리 화면</p>} />
          <Route path="*" element={<AppRoutes />} />
        </Routes>
      </>
    ),
    handle,
  });
}

function detailRequests(fetchMock: ReturnType<typeof enter>['fetchMock']): string[] {
  return requestsOf(fetchMock).filter((request) => request === 'GET /api/applications/30');
}

async function pickRating(user: ReturnType<typeof userEvent.setup>, rating: number) {
  await user.click(await screen.findByRole('radio', { name: `${rating}점` }));
}

describe('평가 /applications/:id/review 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[REV-01] Given 작업자 조회(poster 있음), When 렌더, Then job.title, 상대방 poster.name, status 배지, finishedAt이 보인다', async () => {
    enter(reviewApi());

    expect(await screen.findByText(JOB.title)).toBeVisible();
    expect(screen.getByText('박과수')).toBeVisible();
    expect(screen.getByText('근무완료')).toBeVisible();
    expect(screen.getByText('2099-12-14 18:20')).toBeVisible();
  });

  it('[REV-01] Given 구인자 조회(applicant 있음), When 렌더, Then 상대방이 applicant.name이다', async () => {
    enter(reviewApi({ application: AS_POSTER }));

    expect(await screen.findByText('이일꾼')).toBeVisible();
    expect(screen.queryByText('박과수')).not.toBeInTheDocument();
  });

  it('[REV-01] Given 필수가 별점 하나, 선택이 평가 내용 하나(필수 비율 3분의 2 미만), When 렌더, Then 필수인 별점에만 *가 붙고 "선택"은 없다', async () => {
    enter(reviewApi());

    const form = await screen.findByRole('form', { name: '평가 작성' });
    expect(within(form).getAllByText('필수')).toHaveLength(1);
    expect(within(form).getByRole('radiogroup', { name: '별점' })).toBeVisible();
    expect(within(form).queryByText('선택')).not.toBeInTheDocument();
  });

  it('[REV-01] Given myReviewWritten true, When 렌더, Then "평가 완료"가 보이고 폼이 없다', async () => {
    enter(reviewApi({ application: { ...AS_WORKER, reviewable: false, myReviewWritten: true } }));

    expect(await screen.findByText('평가 완료')).toBeVisible();
    expect(screen.queryByRole('radiogroup')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '저장' })).not.toBeInTheDocument();
  });

  it('[REV-01] (E-07) Given reviewable false, myReviewWritten false, status COMPLETED, When 렌더, Then 폼이 비활성이고 "평가 가능 기간이 지났어요."와 finishedAt이 보인다', async () => {
    enter(reviewApi({ application: { ...AS_WORKER, reviewable: false } }));

    expect(await screen.findByText(FORM_ERROR_CLOSED)).toBeVisible();
    expect(screen.getByText('2099-12-14 18:20')).toBeVisible();
    expect(screen.getByRole('button', { name: '저장' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByRole('radio', { name: '3점' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByLabelText(/평가 내용/)).toHaveAttribute('aria-disabled', 'true');
  });

  it('[REV-01] (E-07) Given reviewable false, myReviewWritten false, status NO_SHOW, 내가 구인자, When 렌더, Then "평가 가능 기간이 지났어요."와 finishedAt이다', async () => {
    enter(reviewApi({ application: { ...AS_POSTER, status: 'NO_SHOW', reviewable: false } }));

    expect(await screen.findByText(FORM_ERROR_CLOSED)).toBeVisible();
    expect(screen.getByText('2099-12-14 18:20')).toBeVisible();
  });

  it('[REV-01] (E-07) Given reviewable false, myReviewWritten false, status NO_SHOW, 내가 작업자, When 렌더, Then "평가할 수 없는 지원이에요."다', async () => {
    enter(reviewApi({ application: { ...AS_WORKER, status: 'NO_SHOW', reviewable: false } }));

    expect(await screen.findByText('평가할 수 없는 지원이에요.')).toBeVisible();
    expect(screen.queryByText(FORM_ERROR_CLOSED)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: '저장' })).toHaveAttribute('aria-disabled', 'true');
  });

  it('[REV-01] Given reviewable false, myReviewWritten false, status ACCEPTED, When 렌더, Then "평가할 수 없는 지원이에요."다', async () => {
    enter(
      reviewApi({
        application: { ...AS_WORKER, status: 'ACCEPTED', reviewable: false, finishedAt: null },
      }),
    );

    expect(await screen.findByText('평가할 수 없는 지원이에요.')).toBeVisible();
  });

  it('[REV-01] Given 지원 조회가 404, When 렌더, Then "지원을 찾을 수 없어요."다', async () => {
    enter((request) =>
      request.url === '/api/applications/30'
        ? Promise.resolve(json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] }))
        : undefined,
    );

    expect(await screen.findByText('지원을 찾을 수 없어요.')).toBeVisible();
  });

  it('[REV-01] Given 지원 조회가 403, When 렌더, Then 권한 없음 화면이다', async () => {
    enter((request) =>
      request.url === '/api/applications/30'
        ? Promise.resolve(json(403, { code: 'FORBIDDEN', message: '', fieldErrors: [] }))
        : undefined,
    );

    expect(await screen.findByText('접근 권한이 없어요.')).toBeVisible();
  });
});

describe('평가 /applications/:id/review 세션 만료', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    sessionStorage.clear();
  });

  it('[REV-01] Given 별점과 내용을 쓰다 401, When 같은 회원이 다시 엶, Then 별점과 내용, 안내가 보인다', async () => {
    const user = userEvent.setup();
    const first = enter(reviewApi());
    await pickRating(user, 4);
    await user.type(screen.getByLabelText(/^평가 내용/), '일을 잘합니다');
    await expireSession(first);

    enter(reviewApi());

    expect(await screen.findByRole('radio', { name: '4점' })).toBeChecked();
    expect(screen.getByLabelText(/^평가 내용/)).toHaveValue('일을 잘합니다');
    expect(screen.getByText('로그아웃되기 전에 쓰던 내용을 불러왔어요.')).toBeVisible();
  });
});

describe('평가 /applications/:id/review 저장', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[REV-01] Given 모든 요청이 네트워크 오류, When 평가를 적고 [저장], Then 지원 다시 받기가 실패해도 폼과 적은 내용이 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = reviewApi();
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );

    await pickRating(user, 4);
    await user.type(screen.getByLabelText(/평가 내용/), '성실합니다.');
    offline = true;
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(
      () => expect(screen.getByRole('button', { name: '저장' })).not.toHaveAttribute('aria-busy'),
      { timeout: 4000 },
    );
    expect(screen.getByLabelText(/평가 내용/)).toHaveValue('성실합니다.');
  });

  it('[REV-01] Given reviewable true, When rating을 고르고 [저장], Then POST /api/applications/{id}/reviews 본문에 rating, comment가 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(reviewApi({ sent }));

    await pickRating(user, 4);
    await user.type(screen.getByLabelText(/평가 내용/), '성실합니다.');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(sent.some((request) => request.method === 'POST')).toBe(true));
    expect(sent.find((request) => request.method === 'POST')?.body).toEqual({
      rating: 4,
      comment: '성실합니다.',
    });
  });

  it('[REV-01] Given comment를 비운 채, When [저장], Then 본문에 rating만 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(reviewApi({ sent }));

    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(sent.some((request) => request.method === 'POST')).toBe(true));
    expect(sent.find((request) => request.method === 'POST')?.body).toEqual({ rating: 5 });
  });

  it('[REV-01] Given comment가 공백만, When [저장], Then 본문에 rating만 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(reviewApi({ sent }));

    await pickRating(user, 5);
    await user.type(screen.getByLabelText(/평가 내용/), '   ');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(sent.some((request) => request.method === 'POST')).toBe(true));
    expect(sent.find((request) => request.method === 'POST')?.body).toEqual({ rating: 5 });
  });

  it('[REV-01] Given comment 앞뒤에 공백, When [저장], Then 입력 그대로 보낸다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(reviewApi({ sent }));

    await pickRating(user, 5);
    await user.type(screen.getByLabelText(/평가 내용/), ' 좋아요 ');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(sent.some((request) => request.method === 'POST')).toBe(true));
    expect(sent.find((request) => request.method === 'POST')?.body).toEqual({
      rating: 5,
      comment: ' 좋아요 ',
    });
  });

  it('[REV-01] Given rating 미선택, When [저장], Then 첫 별에 포커스한다', async () => {
    const user = userEvent.setup();
    enter(reviewApi());

    await user.click(await screen.findByRole('button', { name: '저장' }));

    expect(await screen.findByText('별점을 고르세요.')).toBeVisible();
    expect(screen.getByRole('radio', { name: '1점' })).toHaveFocus();
  });

  it('[REV-01] Given rating 미선택, When [저장], Then 요청하지 않고 "별점을 고르세요."다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(reviewApi({ sent }));

    await user.click(await screen.findByRole('button', { name: '저장' }));

    expect(await screen.findByText('별점을 고르세요.')).toBeVisible();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
  });

  it('[REV-01] Given comment가 500자 초과, When blur, Then 5절 평가 comment 문구다', async () => {
    const user = userEvent.setup();
    enter(reviewApi());
    const comment = await screen.findByLabelText(/평가 내용/);

    await user.click(comment);
    await user.paste('가'.repeat(501));
    await user.tab();

    expect(await screen.findByText('평가 내용은 500자 이하로 입력하세요.')).toBeVisible();
  });

  it('[REV-01] Given 별점 입력에 포커스, When 오른쪽 방향키, Then 선택 값이 하나 오른다', async () => {
    const user = userEvent.setup();
    enter(reviewApi());
    await pickRating(user, 2);

    await user.keyboard('{ArrowRight}');

    expect(screen.getByRole('radio', { name: '3점' })).toBeChecked();
  });

  it('(ID 없음) Given 별점을 고른 작성 중, When 다른 화면으로 나가려 함, Then "작성을 그만할까요?" 창이 뜨고 계속 쓰기는 머물고 나가기는 이동한다', async () => {
    const user = userEvent.setup();
    enter(reviewApi());
    await pickRating(user, 4);

    await user.click(screen.getByRole('button', { name: '주소 이동' }));

    const dialog = within(await screen.findByRole('alertdialog', { name: '작성을 그만할까요?' }));
    await user.click(dialog.getByRole('button', { name: '계속 쓰기' }));
    expect(currentLocation()).toBe('/applications/30/review');
    expect(screen.getByRole('radio', { name: '4점' })).toBeChecked();

    await user.click(screen.getByRole('button', { name: '주소 이동' }));
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '나가기' }),
    );
    expect(currentLocation()).toBe('/my/applications');
  });

  it('(ID 없음) Given 아무것도 입력하지 않음, When 다른 화면으로 나감, Then 묻지 않고 이동한다', async () => {
    const user = userEvent.setup();
    enter(reviewApi());
    await screen.findByRole('radio', { name: '1점' });

    await user.click(screen.getByRole('button', { name: '주소 이동' }));

    expect(currentLocation()).toBe('/my/applications');
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
  });

  it('[REV-01] Given 작업자가 평가 성공, When [저장], Then 토스트 "평가를 저장했어요" 뒤 /my/applications로 이동한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(reviewApi());

    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('평가를 저장했어요')).toBeVisible();
    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
    expect(screen.getByText('내 지원 화면')).toBeVisible();
    expect(detailRequests(fetchMock).length).toBeGreaterThanOrEqual(1);
  });

  it('[REV-01] Given 구인자가 평가 성공, When [저장], Then /my/jobs/{job.id}/applicants로 이동한다', async () => {
    const user = userEvent.setup();
    enter(reviewApi({ application: AS_POSTER }));

    await pickRating(user, 3);
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs/101/applicants'));
    expect(await screen.findByText('평가를 저장했어요')).toBeVisible();
  });

  it('[REV-01] (E-07) Given 저장이 409 REVIEW_WINDOW_CLOSED, When [저장], Then 폼이 비활성이 되고 3절 문구가 보인다', async () => {
    const user = userEvent.setup();
    enter(
      reviewApi({
        save: () => json(409, { code: 'REVIEW_WINDOW_CLOSED', message: '', fieldErrors: [] }),
      }),
    );

    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText(FORM_ERROR_CLOSED)).toBeVisible();
    expect(screen.getByRole('button', { name: '저장' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByRole('radio', { name: '5점' })).toHaveAttribute('aria-disabled', 'true');
    expect(currentLocation()).toBe('/applications/30/review');
  });

  it('[REV-01] (E-07) Given 저장이 409 REVIEW_WINDOW_CLOSED로 폼이 잠김, When 다른 화면으로 나감, Then 묻지 않고 이동한다', async () => {
    const user = userEvent.setup();
    enter(
      reviewApi({
        save: () => json(409, { code: 'REVIEW_WINDOW_CLOSED', message: '', fieldErrors: [] }),
      }),
    );
    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));
    expect(await screen.findByText(FORM_ERROR_CLOSED)).toBeVisible();

    await user.click(screen.getByRole('button', { name: '주소 이동' }));

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(currentLocation()).toBe('/my/applications');
  });

  it('[REV-01] Given 저장이 400 INVALID_INPUT이고 fieldErrors에 comment, When [저장], Then 요청이 끝난 뒤 평가 내용 입력에 포커스가 있다', async () => {
    const user = userEvent.setup();
    enter(
      reviewApi({
        save: () =>
          json(400, {
            code: 'INVALID_INPUT',
            message: '',
            fieldErrors: [{ field: 'comment', message: '평가 내용이 너무 깁니다.' }],
          }),
      }),
    );

    await pickRating(user, 3);
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(screen.getByLabelText('평가 내용')).toHaveFocus());
  });

  it('[REV-01] Given 저장이 409 DUPLICATE, When [저장], Then 3절 DUPLICATE 토스트 뒤 화면이 "평가 완료"로 바뀐다', async () => {
    const user = userEvent.setup();
    enter(
      reviewApi({
        save: () => json(409, { code: 'DUPLICATE', message: '', fieldErrors: [] }),
        applicationAfterSave: { ...AS_WORKER, reviewable: false, myReviewWritten: true },
      }),
    );

    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText(DUPLICATE)).toBeVisible();
    expect(await screen.findByText('평가 완료')).toBeVisible();
    expect(screen.queryByRole('radiogroup')).not.toBeInTheDocument();
  });

  it('[REV-01] Given 저장이 409 INVALID_STATE, When [저장], Then 3절 토스트 뒤 지원을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      reviewApi({
        save: () => json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
      }),
    );

    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toHaveLength(2));
  });

  it('[REV-01] Given 저장 중, When 응답 전, Then [저장]이 처리 중 표시로 비활성이다', async () => {
    const user = userEvent.setup();
    enter((request) =>
      request.method === 'POST' && request.url === '/api/applications/30/reviews'
        ? new Promise<Response>(() => {})
        : reviewApi()(request),
    );

    await pickRating(user, 5);
    await user.click(screen.getByRole('button', { name: '저장' }));

    const saving = screen.getByRole('button', { name: '저장' });
    await waitFor(() => expect(saving).toHaveAttribute('aria-disabled', 'true'));
    expect(saving).toHaveAttribute('aria-busy', 'true');
  });
});

describe('평가 /applications/:id/review 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[REV-01] Given 받은 평가할 지원, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(reviewApi());
    await screen.findByText(JOB.title);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText(JOB.title)).toBeVisible();
  });
});
