import { act, cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Link } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HITSTOP_MS, IMPACT_MS, IMPACT_SCALE } from '../../lib/impact';
import { loadKakaoMaps } from '../../lib/kakao';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  controlClock,
  pulsedElement,
  pulses,
  restoreMotion,
  sets,
  stubMotion,
} from '../../testing/impact';
import { installKakaoFake, type KakaoFake } from '../../testing/kakaoFake';
import { stubScreen } from '../../testing/media';
import {
  REPORT_CONTENT,
  REPORT_REASONS,
  withReportApi,
  type SentReport,
} from '../../testing/reports';
import {
  type ResponseBody,
  currentLocation,
  json,
  memberOf,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import { applicationOf } from '../../testing/fixtures';

vi.mock('../../lib/kakao', () => ({ loadKakaoMaps: vi.fn() }));
vi.mock('@astryxdesign/core/hooks', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@astryxdesign/core/hooks')>();
  const { useImpactAnimator } = await import('../../testing/impact');
  return { ...actual, useAnimator: useImpactAnimator };
});

const MY_ID = 1;
const MAP_LOAD_FAILED = '지도를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.';

let fake: KakaoFake;

beforeEach(() => {
  vi.mocked(loadKakaoMaps).mockReset();
  fake = installKakaoFake();
});

const DETAIL = {
  blindedAt: null,
  workDetail: null,
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  workDayCount: 3,
  dailyWage: 120000,
  restMinutes: 0,
  headcount: 5,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: 12,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: 55,
  createdAt: '2099-12-01T09:40:00+09:00',
  editable: null,
  deletable: null,
  address: '경북 영주시 풍기읍 사과로 1',
  latitude: 36.8,
  longitude: 128.5,
  startTime: '08:00',
  description: '사다리 작업이 있습니다.',
  workDates: ['2099-12-10', '2099-12-12', '2099-12-14'],
  dateSlots: [
    { workDate: '2099-12-10', acceptedCount: 0, remaining: 3 },
    { workDate: '2099-12-12', acceptedCount: 0, remaining: 3 },
    { workDate: '2099-12-14', acceptedCount: 0, remaining: 3 },
  ],
  files: [
    { id: 55, originalName: 'orchard.jpg', contentType: 'image/jpeg', sizeBytes: 1000 },
    { id: 56, originalName: 'road.png', contentType: 'image/png', sizeBytes: 2000 },
  ],
  poster: { id: 12, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  hiddenReason: null,
  cancelReason: null,
  myApplication: null,
  hasActiveApplications: null,
  weather: [],
} satisfies components['schemas']['JobDetail'];

const OWN = {
  ...DETAIL,
  posterId: MY_ID,
  poster: { ...DETAIL.poster, id: MY_ID },
} satisfies components['schemas']['JobDetail'];

const MESSAGES = {
  BLOCKED: '차단 관계인 회원의 공고에는 지원할 수 없어요.',
  DUPLICATE: '이미 처리된 요청이에요. 화면을 새로 불러왔어요.',
  INVALID_STATE: '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.',
  NOT_FOUND: '요청한 내용을 찾을 수 없어요',
  AWAITING_POSTER:
    '구인자가 지난 근무의 출근을 아직 처리하지 않아 취소할 수 없어요. 처리된 뒤에 취소해 주세요.',
} as const;

const APPLY_BUTTON_NAMES = /^(지원하기|지원 취소|재지원 불가|마감됨)$/;

type Answer = () => Response | Promise<Response>;

const ok =
  (status: number, body: ResponseBody): Answer =>
  () =>
    json(status, body);

function failure(status: number, code: ErrorCode, message = ''): Answer {
  return ok(status, { code, message, fieldErrors: [] });
}

function detailApi({
  detail = ok(200, DETAIL),
  apply = ok(201, applicationOf()),
  cancel = ok(200, applicationOf({ status: 'CANCELED' })),
}: { detail?: Answer; apply?: Answer; cancel?: Answer } = {}): ApiHandler {
  return ({ method, url }) => {
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(detail());
    }
    if (method === 'GET' && url.startsWith('/api/jobs/101/questions')) {
      return Promise.resolve(
        json(200, { content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }),
      );
    }
    if (method === 'POST' && url === '/api/jobs/101/applications') {
      return Promise.resolve(apply());
    }
    if (method === 'POST' && url === '/api/applications/30/cancel') {
      return Promise.resolve(cancel());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, session: Session = 'USER') {
  return renderAt({ path: '/jobs/101', session, routes: <AppRoutes />, handle });
}

function heldRefetch(after: components['schemas']['JobDetail']) {
  let release: () => void = () => {};
  const held = new Promise<Response>((resolve) => {
    release = () => resolve(json(200, after));
  });
  return { held, release: () => release() };
}

function postsTo(fetchMock: Parameters<typeof requestsOf>[0], request: string): number {
  return requestsOf(fetchMock).filter((sent) => sent === request).length;
}

function detailRequests(fetchMock: Parameters<typeof requestsOf>[0]): number {
  return requestsOf(fetchMock).filter((request) => request === 'GET /api/jobs/101').length;
}

async function loaded(): Promise<void> {
  await screen.findByRole('heading', { name: DETAIL.title });
}

function applyButtons(): HTMLElement[] {
  return screen.queryAllByRole('button', { name: APPLY_BUTTON_NAMES });
}

describe('공고 상세 /jobs/:id 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given workDetail이 있는 공고 상세, When 렌더, Then "품목" 줄과 "세부 작업" 줄이 보인다', async () => {
    enter(detailApi({ detail: ok(200, { ...DETAIL, workDetail: '사과 수확' }) }), 'guest');
    await loaded();

    expect(screen.getByText('품목')).toBeVisible();
    expect(screen.getByText('세부 작업')).toBeVisible();
    expect(screen.getByText('사과 수확')).toBeVisible();
  });

  it('[JOB-03] Given workDetail이 null인 공고 상세, When 렌더, Then "품목" 줄은 있고 "세부 작업" 줄은 없다', async () => {
    enter(detailApi({ detail: ok(200, { ...DETAIL, workDetail: null }) }), 'guest');
    await loaded();

    expect(screen.getByText('품목')).toBeVisible();
    expect(screen.queryByText('세부 작업')).not.toBeInTheDocument();
  });

  it('[JOB-03] Given JobDetail, When 렌더, Then 4.5 표시 필드와 구인자 줄이 보이고 GET /api/members/{id}/profile은 부르지 않는다', async () => {
    const { fetchMock } = enter(detailApi(), 'guest');
    await loaded();

    expect(screen.getByText('모집중')).toBeVisible();
    expect(
      Array.from(document.querySelectorAll('img')).map((img) => img.getAttribute('src')),
    ).toEqual(['/api/files/55', '/api/files/55/thumbnail', '/api/files/56/thumbnail']);
    expect(screen.getByText('경북')).toBeVisible();
    expect(screen.getByText('과수')).toBeVisible();
    expect(screen.getByText('수확')).toBeVisible();
    expect(screen.getByText(DETAIL.address)).toBeVisible();
    expect(screen.getByText(DETAIL.description)).toBeVisible();
    expect(screen.getByText('2 / 5명')).toBeVisible();
    expect(screen.getByText('120,000원')).toBeVisible();
    expect(screen.getByText('시작 시간')).toBeVisible();
    expect(screen.getByText('08:00')).toBeVisible();
    expect(screen.queryByText('근무 시간')).not.toBeInTheDocument();
    expect(screen.queryByText(/~/)).not.toBeInTheDocument();
    expect(screen.getByText('2099-12-10, 2099-12-12, 2099-12-14')).toBeVisible();
    const poster = within(screen.getByRole('region', { name: '구인자' }));
    expect(poster.getByText('김농부')).toBeVisible();
    expect(poster.getByText('우수')).toBeVisible();
    expect(poster.getByText('평점 ★4.6')).toBeVisible();
    expect(poster.getByText('완료 12건')).toBeVisible();
    expect(requestsOf(fetchMock).filter((request) => request.includes('/profile'))).toEqual([]);
  });

  it('[JOB-08] Given 좌표가 있는 공고 상세, When 열기, Then 작업 장소 위치 지도 카드와 그 좌표의 핀이 보이고 지도를 눌러도 핀이 움직이지 않는다', async () => {
    enter(detailApi(), 'guest');
    await loaded();

    const card = screen.getByRole('region', { name: '작업 장소 위치' });
    const pin = await within(card).findByTestId('kakao-pin');
    expect(pin).toHaveAttribute('data-lat', '36.8');
    expect(pin).toHaveAttribute('data-lng', '128.5');

    act(() => fake.clickMap(35, 127));

    expect(pin).toHaveAttribute('data-lat', '36.8');
    expect(pin).toHaveAttribute('data-lng', '128.5');
  });

  it('[JOB-08] Given 좌표가 없는 공고 상세, When 열기, Then 지도 카드가 없고 주소 글은 보이며 SDK를 불러오지 않는다', async () => {
    enter(detailApi({ detail: ok(200, { ...DETAIL, latitude: null, longitude: null }) }), 'guest');
    await loaded();

    expect(screen.queryByRole('region', { name: '작업 장소 위치' })).toBeNull();
    expect(screen.getByText(DETAIL.address)).toBeVisible();
    expect(loadKakaoMaps).not.toHaveBeenCalled();
  });

  it('[PRV-02] Given 비로그인과 좌표를 뺀 응답, When 열기, Then 시군구 주소와 로그인 안내가 보인다', async () => {
    const masked = {
      ...DETAIL,
      address: '경북 영주시',
      latitude: null,
      longitude: null,
    } satisfies components['schemas']['JobDetail'];
    enter(detailApi({ detail: ok(200, masked) }), 'guest');
    await loaded();

    expect(screen.getByText('경북 영주시')).toBeVisible();
    expect(screen.getByText('로그인하면 자세한 주소와 지도를 볼 수 있어요.')).toBeVisible();
  });

  it('[PRV-02] Given 로그인한 회원, When 열기, Then 주소에 로그인 안내가 없다', async () => {
    enter(detailApi());
    await loaded();

    expect(screen.getByText(DETAIL.address)).toBeVisible();
    expect(screen.queryByText('로그인하면 자세한 주소와 지도를 볼 수 있어요.')).toBeNull();
  });

  it('[JOB-08] Given 공고 상세의 SDK 로드 실패, When 열기, Then 카드 안에만 오류와 [다시 시도]가 보이고 나머지 정보와 지원 버튼은 그대로다', async () => {
    vi.mocked(loadKakaoMaps).mockRejectedValue(new Error('load failed'));
    enter(detailApi());
    await loaded();

    const card = screen.getByRole('region', { name: '작업 장소 위치' });
    expect(await within(card).findByText(MAP_LOAD_FAILED)).toBeVisible();
    expect(within(card).getByRole('button', { name: '다시 시도' })).toBeVisible();
    expect(screen.getByText(DETAIL.address)).toBeVisible();
    expect(await screen.findByRole('button', { name: '지원하기' })).toBeVisible();
  });

  it('[JOB-03] Given 상세가 404, When 렌더, Then "공고를 찾을 수 없어요."와 /jobs 링크가 보인다', async () => {
    enter(detailApi({ detail: failure(404, 'NOT_FOUND') }), 'guest');

    const heading = await screen.findByRole('heading', { name: '공고를 찾을 수 없어요.' });

    expect(heading).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link')).toHaveAttribute('href', '/jobs');
  });
});

describe('공고 상세 /jobs/:id 지원 버튼', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given 비로그인, When 렌더하고 [지원하기] 클릭, Then /login?next=/jobs/:id로 이동한다 (판정 1)', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(detailApi(), 'guest');
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    await waitFor(() => expect(currentLocation()).toMatch(/^\/login\?/));
    const search = new URLSearchParams((currentLocation() ?? '').split('?')[1]);
    expect(search.get('next')).toBe('/jobs/101');
    expect(requestsOf(fetchMock)).not.toContain('POST /api/jobs/101/applications');
  });

  it('[APP-01][RPT-01] Given ADMIN, When 렌더, Then 지원 버튼, [프로필], [신고하기]가 없다 (판정 2)', async () => {
    enter(detailApi(), 'ADMIN');
    await loaded();

    expect(applyButtons()).toEqual([]);
    expect(screen.queryByRole('link', { name: '프로필' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '신고하기' })).not.toBeInTheDocument();
  });

  it('[APP-01][RPT-02] Given poster.id가 내 id, When 렌더, Then 지원 버튼, [프로필], [신고하기]가 없고 작성자 안내가 보인다 (판정 3)', async () => {
    enter(detailApi({ detail: ok(200, OWN) }));
    await loaded();

    expect(applyButtons()).toEqual([]);
    expect(screen.queryByRole('link', { name: '프로필' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '신고하기' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: '수정' })).toBeVisible();
  });

  it('[RPT-08] Given blindedAt이 있는 내 OPEN 공고, When 공고 상세 렌더, Then "모집중" 옆에 "검토 중" 배지와 안내 박스가 보이고 [수정]도 보인다', async () => {
    enter(detailApi({ detail: ok(200, { ...OWN, blindedAt: '2099-12-02T10:30:00+09:00' }) }));
    await loaded();

    const guide = within(screen.getByRole('region', { name: '작성자 안내' }));
    expect(screen.getByText('모집중')).toBeVisible();
    expect(screen.getByText('검토 중')).toBeVisible();
    expect(guide.getByText('신고가 접수되어 관리자가 검토하고 있어요.')).toBeVisible();
    expect(
      guide.getByText(
        '검토하는 동안 검색에 나오지 않아요. 진행 중인 지원과 근무는 그대로예요. 문제가 없으면 다시 보여요.',
      ),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: '수정' })).toBeVisible();
  });

  it('[RPT-08] Given blindedAt이 null인 내 공고, When 렌더, Then "검토 중" 배지와 안내 박스가 없다', async () => {
    enter(detailApi({ detail: ok(200, OWN) }));
    await loaded();

    expect(screen.queryByText('검토 중')).not.toBeInTheDocument();
    expect(screen.queryByText('신고가 접수되어 관리자가 검토하고 있어요.')).not.toBeInTheDocument();
  });

  it('[RPT-08] Given blindedAt이 있는 공고를 진행 중 지원이 있는 작업자가 봄, When 렌더, Then "검토 중" 배지는 보이고 작성자 안내 박스는 없다', async () => {
    enter(
      detailApi({
        detail: ok(200, {
          ...DETAIL,
          blindedAt: '2099-12-02T10:30:00+09:00',
          myApplication: { id: 30, status: 'ACCEPTED', workDates: [] },
        }),
      }),
    );
    await loaded();

    expect(screen.getByText('검토 중')).toBeVisible();
    expect(screen.queryByRole('region', { name: '작성자 안내' })).not.toBeInTheDocument();
  });

  it('[RPT-08] Given blindedAt이 있고 HIDDEN인 내 공고, When 렌더, Then "검토 중" 배지는 없고 "관리자가 내린 공고예요." 안내만 보인다', async () => {
    enter(
      detailApi({
        detail: ok(200, {
          ...OWN,
          status: 'HIDDEN',
          hiddenReason: '부적절한 내용입니다.',
          blindedAt: '2099-12-02T10:30:00+09:00',
        }),
      }),
    );
    await loaded();

    const guide = within(screen.getByRole('region', { name: '작성자 안내' }));
    expect(guide.getByText('관리자가 내린 공고예요.')).toBeVisible();
    expect(screen.queryByText('검토 중')).not.toBeInTheDocument();
    expect(screen.queryByText('신고가 접수되어 관리자가 검토하고 있어요.')).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 작성자가 보는 HIDDEN 공고, When 렌더, Then 한 박스에 "관리자가 내린 공고예요."와 "내린 사유: …"가 보이고 [수정]이 없다', async () => {
    enter(
      detailApi({
        detail: ok(200, {
          ...OWN,
          status: 'HIDDEN',
          hiddenReason: '작업 내용을 구체적으로 적어 주세요.',
        }),
      }),
    );
    await loaded();

    const guide = within(screen.getByRole('region', { name: '작성자 안내' }));

    expect(guide.getByText('관리자가 내린 공고예요.')).toBeVisible();
    expect(guide.getByText('내린 사유: 작업 내용을 구체적으로 적어 주세요.')).toBeVisible();
    expect(guide.getByText('관리자가 내린 공고예요.').parentElement).toContainElement(
      guide.getByText('내린 사유: 작업 내용을 구체적으로 적어 주세요.'),
    );
    expect(screen.queryByRole('link', { name: '수정' })).not.toBeInTheDocument();
  });

  it('[APP-01] Given 본인 공고 CANCELED, When 렌더, Then cancelReason 안내 박스가 보이고 [수정]이 없다', async () => {
    enter(
      detailApi({
        detail: ok(200, { ...OWN, status: 'CANCELED', cancelReason: '기상 악화로 취소합니다.' }),
      }),
    );
    await loaded();

    const guide = within(screen.getByRole('region', { name: '작성자 안내' }));

    expect(guide.getByText('취소 사유: 기상 악화로 취소합니다.')).toBeVisible();
    expect(screen.queryByRole('link', { name: '수정' })).not.toBeInTheDocument();
  });

  it('[APP-01] Given 본인 공고 OPEN, When 렌더, Then [수정]이 보인다', async () => {
    enter(detailApi({ detail: ok(200, { ...OWN, status: 'OPEN' }) }));
    await loaded();

    expect(screen.getByRole('link', { name: '수정' })).toHaveAttribute('href', '/jobs/101/edit');
  });

  it('[APP-01] Given myApplication.status APPLIED, When 렌더, Then [지원 취소]가 보인다 (판정 4)', async () => {
    enter(
      detailApi({
        detail: ok(200, { ...DETAIL, myApplication: { id: 30, status: 'APPLIED', workDates: [] } }),
      }),
    );
    await loaded();

    expect(applyButtons().map((button) => button.textContent)).toEqual(['지원 취소']);
  });

  it('[APP-01] Given GET /api/members/me가 500, When 렌더, Then 비로그인 [지원하기] 대신 오류 문구와 [다시 시도]가 보인다', async () => {
    const meFails: ApiHandler = (request) =>
      request.method === 'GET' && request.url === '/api/members/me'
        ? Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }))
        : detailApi()(request);
    enter(meFails, 'USER');

    const main = within(screen.getByRole('main'));

    expect(
      await main.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.', {}, { timeout: 3000 }),
    ).toBeVisible();
    expect(main.getByRole('button', { name: '다시 시도' })).toBeVisible();
    expect(applyButtons()).toEqual([]);
  });

  it('[APP-01] Given USER이고 poster.id가 내 id가 아님, When 렌더, Then [프로필](/members/:id)과 [신고하기]가 보인다', async () => {
    enter(detailApi());
    await loaded();

    const poster = within(screen.getByRole('region', { name: '구인자' }));

    expect(poster.getByRole('link', { name: '프로필' })).toHaveAttribute('href', '/members/12');
    expect(poster.getByRole('button', { name: '신고하기' })).toBeVisible();
  });
});

describe('공고 상세 /jobs/:id 다른 탭의 로그인', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given 비로그인으로 연 공고 상세, When 다른 탭에서 로그인하고 돌아옴, Then 새 상세를 받기 전에는 [지원하기]가 없고 받은 뒤 [지원 취소]가 보인다', async () => {
    let signedIn = false;
    const next = heldRefetch({
      ...DETAIL,
      myApplication: { id: 30, status: 'APPLIED', workDates: ['2099-12-10'] },
    });
    const base = detailApi();
    enter((request) => {
      if (signedIn && request.url === '/api/members/me') {
        return Promise.resolve(json(200, memberOf('USER')));
      }
      if (signedIn && request.url === '/api/jobs/101') {
        return next.held.then((response) => response.clone());
      }
      return base(request);
    }, 'guest');
    await loaded();
    expect(applyButtons()).toHaveLength(1);

    signedIn = true;
    window.dispatchEvent(new Event('visibilitychange'));

    expect(await screen.findByRole('link', { name: '작업자 찾기' })).toBeInTheDocument();
    expect(applyButtons()).toEqual([]);

    next.release();
    expect(await screen.findByRole('button', { name: '지원 취소' })).toBeVisible();
  });
});

describe('공고 상세 /jobs/:id 지원·지원 취소', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given 고른 날짜가 없음, When 날짜를 모두 끄고 다시 고름, Then [지원하기] 옆에 이유가 보였다가 사라진다', async () => {
    const user = userEvent.setup();
    enter(detailApi());
    await loaded();
    const reason = '지원할 날짜를 하나 이상 골라 주세요.';
    expect(screen.queryByText(reason)).toBeNull();

    for (const box of dateBoxes()) {
      await user.click(box);
    }

    expect(screen.getByRole('button', { name: '지원하기' })).toHaveAccessibleDescription(reason);
    expect(screen.getByText(reason)).toBeVisible();

    await user.click(screen.getByRole('checkbox', { name: /^12\/10/ }));

    expect(screen.queryByText(reason)).toBeNull();
  });

  it('[APP-01] Given [지원하기], When 클릭, Then 확인 모달 없이 POST /api/jobs/{id}/applications를 보내고 토스트 "지원했어요" 뒤 상세를 새로고침한다', async () => {
    const user = userEvent.setup();
    const { client, fetchMock } = enter(detailApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    expect(await screen.findByText('지원했어요')).toBeVisible();
    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(requestsOf(fetchMock)).toContain('POST /api/jobs/101/applications');
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['jobs', 'detail', 101] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['applications', 'mine'] });
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
  });

  it('[APP-01] Given 모든 요청이 네트워크 오류, When 날짜를 하나 끄고 [지원하기], Then 상세 다시 받기가 실패해도 화면과 고른 날짜가 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = detailApi();
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    await loaded();

    await user.click(screen.getByRole('checkbox', { name: /^12\/10/ }));
    offline = true;
    await user.click(screen.getByRole('button', { name: '지원하기' }));

    await waitFor(
      () =>
        expect(screen.getByRole('button', { name: '지원하기' })).not.toHaveAttribute('aria-busy'),
      { timeout: 4000 },
    );
    expect(dateBoxes().map((box) => box.checked)).toEqual([false, true, true]);
  });

  it('[APP-01] Given [지원 취소], When 클릭하고 단순 확인 모달에서 확인, Then POST /api/applications/{myApplication.id}/cancel 뒤 토스트 "지원을 취소했어요"와 상세 새로고침이다', async () => {
    const user = userEvent.setup();
    const { client, fetchMock } = enter(
      detailApi({
        detail: ok(200, { ...DETAIL, myApplication: { id: 30, status: 'APPLIED', workDates: [] } }),
      }),
    );
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원 취소' }));
    const dialog = within(await screen.findByRole('alertdialog'));
    expect(requestsOf(fetchMock)).not.toContain('POST /api/applications/30/cancel');
    await user.click(dialog.getByRole('button', { name: '지원 취소' }));

    expect(await screen.findByText('지원을 취소했어요')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('POST /api/applications/30/cancel');
    expect(queryAnyDialog()).not.toBeInTheDocument();
    for (const queryKey of [['applications'], ['jobs'], ['schedules', 30], ['settlements']]) {
      expect(invalidate).toHaveBeenCalledWith({ queryKey });
    }
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
  });

  it.each([
    ['409 BLOCKED', failure(409, 'BLOCKED', '차단 사유: 욕설, 상대 김농부'), MESSAGES.BLOCKED],
    ['409 DUPLICATE', failure(409, 'DUPLICATE'), MESSAGES.DUPLICATE],
    ['409 INVALID_STATE', failure(409, 'INVALID_STATE'), MESSAGES.INVALID_STATE],
    ['404 NOT_FOUND', failure(404, 'NOT_FOUND'), MESSAGES.NOT_FOUND],
  ])(
    '[APP-01] Given 지원이 %s, When [지원하기], Then 3절 문구 토스트 뒤 상세를 새로고침하고 서버 문구는 보이지 않는다',
    async (_name, apply, message) => {
      const user = userEvent.setup();
      const { client, fetchMock } = enter(detailApi({ apply }));
      const invalidate = vi.spyOn(client, 'invalidateQueries');
      await loaded();

      await user.click(screen.getByRole('button', { name: '지원하기' }));

      expect(await screen.findByText(message)).toBeVisible();
      expect(screen.queryByText(/차단 사유/)).not.toBeInTheDocument();
      expect(invalidate).toHaveBeenCalledWith({ queryKey: ['jobs', 'detail', 101] });
      await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    },
  );

  it('[APP-01] Given 지원 취소가 409 INVALID_STATE, When 확인, Then 토스트 뒤 상세를 새로고침한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      detailApi({
        detail: ok(200, {
          ...DETAIL,
          myApplication: { id: 30, status: 'ACCEPTED', workDates: [] },
        }),
        cancel: failure(409, 'INVALID_STATE'),
      }),
    );
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원 취소' }));
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '지원 취소' }),
    );

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  function awaitingPosterApi(workDates: string[], sent: string[]): ApiHandler {
    const base = detailApi({
      detail: ok(200, { ...DETAIL, myApplication: { id: 30, status: 'ACCEPTED', workDates } }),
      cancel: failure(409, 'ATTENDANCE_AWAITING_POSTER'),
    });
    return (request) => {
      if (request.url === '/api/applications/30/cancel-remaining') {
        sent.push(request.method);
        return Promise.resolve(json(200, applicationOf({ status: 'ACCEPTED' })));
      }
      return base(request);
    };
  }

  async function confirmCancel(user: ReturnType<typeof userEvent.setup>): Promise<void> {
    await user.click(await screen.findByRole('button', { name: '지원 취소' }));
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '지원 취소' }),
    );
  }

  it('[APP-01] Given 지원 취소가 409 ATTENDANCE_AWAITING_POSTER이고 남은 날이 있음, When [남은 날 취소], Then POST cancel-remaining 뒤 토스트와 상세 새로고침이다', async () => {
    const user = userEvent.setup();
    const sent: string[] = [];
    const { fetchMock } = enter(awaitingPosterApi(['2020-12-10', '2099-12-12'], sent));
    await confirmCancel(user);

    const dialog = within(
      await screen.findByRole('alertdialog', { name: '남은 날만 취소할까요?' }),
    );
    expect(screen.queryByText(MESSAGES.AWAITING_POSTER)).not.toBeInTheDocument();
    await user.click(dialog.getByRole('button', { name: '남은 날 취소' }));

    expect(await screen.findByText('남은 날을 취소했어요')).toBeVisible();
    expect(sent).toEqual(['POST']);
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  it('[APP-01] Given 고른 날이 모두 지난 지원의 취소가 409 ATTENDANCE_AWAITING_POSTER, When 확인, Then 남은 날 확인 창 없이 토스트만 보인다', async () => {
    const user = userEvent.setup();
    const sent: string[] = [];
    enter(awaitingPosterApi(['2020-12-10'], sent));
    await confirmCancel(user);

    expect(await screen.findByText(MESSAGES.AWAITING_POSTER)).toBeVisible();
    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(sent).toEqual([]);
  });

  it.each([
    ['성공', ok(201, applicationOf()), '지원했어요'],
    ['409 DUPLICATE', failure(409, 'DUPLICATE'), MESSAGES.DUPLICATE],
  ] as const)(
    '[APP-01] Given 지원 %s 뒤 상세 재조회 중, When [지원하기]를 다시 누름, Then 재조회가 끝날 때까지 버튼이 비활성이고 POST는 한 번만 나간다',
    async (_name, apply, message) => {
      const user = userEvent.setup();
      const refetch = heldRefetch({
        ...DETAIL,
        myApplication: { id: 30, status: 'APPLIED', workDates: [] },
      });
      let detailCalls = 0;
      const { fetchMock } = enter(
        detailApi({
          detail: () => (detailCalls++ === 0 ? json(200, DETAIL) : refetch.held),
          apply,
        }),
      );
      await loaded();

      await user.click(screen.getByRole('button', { name: '지원하기' }));
      expect(await screen.findByText(message)).toBeVisible();
      await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
      const pending = screen.getByRole('button', { name: '지원하기' });
      await user.click(pending);

      expect(pending).toHaveAttribute('aria-disabled', 'true');
      expect(postsTo(fetchMock, 'POST /api/jobs/101/applications')).toBe(1);
      refetch.release();
      expect(await screen.findByRole('button', { name: '지원 취소' })).not.toHaveAttribute(
        'aria-disabled',
      );
    },
  );

  it.each([
    ['성공', ok(200, applicationOf({ status: 'CANCELED' })), '지원을 취소했어요'],
    ['409 INVALID_STATE', failure(409, 'INVALID_STATE'), MESSAGES.INVALID_STATE],
  ] as const)(
    '[APP-01] Given 지원 취소 %s 뒤 상세 재조회 중, When 확인을 다시 누름, Then 재조회가 끝날 때까지 모달의 [지원 취소]가 비활성이고 POST는 한 번만 나간다',
    async (_name, cancel, message) => {
      const user = userEvent.setup();
      const applied = {
        ...DETAIL,
        myApplication: { id: 30, status: 'APPLIED', workDates: [] },
      } satisfies components['schemas']['JobDetail'];
      const refetch = heldRefetch(DETAIL);
      let detailCalls = 0;
      const { fetchMock } = enter(
        detailApi({
          detail: () => (detailCalls++ === 0 ? json(200, applied) : refetch.held),
          cancel,
        }),
      );
      await loaded();

      await user.click(screen.getByRole('button', { name: '지원 취소' }));
      const dialog = within(await screen.findByRole('alertdialog'));
      await user.click(dialog.getByRole('button', { name: '지원 취소' }));
      expect(await screen.findByText(message)).toBeVisible();
      await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
      const pending = dialog.getByRole('button', { name: '지원 취소' });
      await user.click(pending);

      expect(pending).toHaveAttribute('aria-disabled', 'true');
      expect(postsTo(fetchMock, 'POST /api/applications/30/cancel')).toBe(1);
      refetch.release();
      expect(await screen.findByRole('button', { name: '지원하기' })).not.toHaveAttribute(
        'aria-disabled',
      );
      expect(queryAnyDialog()).not.toBeInTheDocument();
    },
  );
});

const MIXED = {
  ...DETAIL,
  dateSlots: [
    { workDate: '2099-12-10', acceptedCount: 3, remaining: 2 },
    { workDate: '2099-12-12', acceptedCount: 5, remaining: 0 },
    { workDate: '2099-12-14', acceptedCount: 4, remaining: 1 },
  ],
} satisfies components['schemas']['JobDetail'];

function dateRow(text: string): HTMLElement {
  const row = screen.getByText(text).closest('li');
  if (row === null) {
    throw new Error(`날짜 줄이 없어요: ${text}`);
  }
  return row;
}

function dateBoxes(): HTMLInputElement[] {
  return screen.queryAllByRole<HTMLInputElement>('checkbox');
}

function withApplyBodies(handle: ApiHandler, bodies: unknown[]): ApiHandler {
  return (request) => {
    if (request.method === 'POST' && request.url === '/api/jobs/101/applications') {
      bodies.push(request.body);
    }
    return handle(request);
  };
}

describe('공고 상세 /jobs/:id 날짜 선택', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given 작업일 3일 중 하루가 마감한 공고를 지원할 수 있는 USER가 봄, When 그림, Then 날짜 세 줄이 "모집 m명 · 수락 n명"으로 보이고 체크 상자가 모두 골라져 있다', async () => {
    enter(detailApi({ detail: ok(200, MIXED) }));
    await loaded();

    expect(dateBoxes()).toHaveLength(3);
    expect(
      dateBoxes().map((box) => [
        box.getAttribute('aria-label') ?? box.labels?.[0]?.textContent,
        box.checked,
      ]),
    ).toEqual([
      ['12/10 모집 5명 · 수락 3명', true],
      ['12/12 모집 5명 · 수락 5명 (마감)', true],
      ['12/14 모집 5명 · 수락 4명', true],
    ]);
    expect(screen.getByText('일할 수 있는 날짜를 골라 지원해요.')).toBeVisible();
  });

  it('[APP-05] Given 마감한 날짜를 고른 상태의 공고 상세(지원할 수 있는 USER), When 화면, Then 자동 수락 안내가 보이고 그 날짜를 해제하면 사라진다', async () => {
    const user = userEvent.setup();
    enter(detailApi({ detail: ok(200, MIXED) }));
    await loaded();

    expect(screen.getByText('마감한 날짜는 자리가 나면 자동으로 수락돼요.')).toBeVisible();
    await user.click(screen.getByRole('checkbox', { name: /^12\/12/ }));
    expect(
      screen.queryByText('마감한 날짜는 자리가 나면 자동으로 수락돼요.'),
    ).not.toBeInTheDocument();
  });

  it('[APP-01] Given 날짜 하나만 남기고 나머지를 해제, When [지원하기], Then POST 본문 workDates가 고른 날짜 하나이고 토스트 "지원했어요"가 뜬다', async () => {
    const user = userEvent.setup();
    const bodies: unknown[] = [];
    enter(withApplyBodies(detailApi({ detail: ok(200, MIXED) }), bodies));
    await loaded();

    await user.click(screen.getByRole('checkbox', { name: /^12\/10/ }));
    await user.click(screen.getByRole('checkbox', { name: /^12\/14/ }));
    await user.click(screen.getByRole('button', { name: '지원하기' }));

    expect(await screen.findByText('지원했어요')).toBeVisible();
    expect(bodies).toEqual([{ workDates: ['2099-12-12'] }]);
  });

  it('[APP-01] Given 모든 날짜를 [전체 해제], When 화면, Then [지원하기]가 비활성이고 요청이 나가지 않는다. [전체 선택]을 누르면 다시 모두 골라진다', async () => {
    const user = userEvent.setup();
    const bodies: unknown[] = [];
    enter(withApplyBodies(detailApi({ detail: ok(200, MIXED) }), bodies));
    await loaded();

    await user.click(screen.getByRole('button', { name: '전체 해제' }));

    expect(dateBoxes().every((box) => !box.checked)).toBe(true);
    expect(screen.getByRole('button', { name: '지원하기' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    await user.click(screen.getByRole('button', { name: '지원하기' }));
    expect(bodies).toEqual([]);

    await user.click(screen.getByRole('button', { name: '전체 선택' }));

    expect(dateBoxes().every((box) => box.checked)).toBe(true);
    expect(screen.getByRole('button', { name: '지원하기' })).not.toHaveAttribute('aria-disabled');
  });

  it.each<[string, Session, components['schemas']['JobDetail']]>([
    ['비로그인', 'guest', DETAIL],
    ['관리자', 'ADMIN', DETAIL],
    ['본인 공고', 'USER', OWN],
    [
      'APPLIED 지원 상태',
      'USER',
      { ...DETAIL, myApplication: { id: 30, status: 'APPLIED', workDates: [] } },
    ],
  ])(
    '[APP-01] Given %s, When 상세를 봄, Then 날짜별 자리는 보이지만 체크 상자는 없다',
    async (_name, session, detail) => {
      enter(detailApi({ detail: ok(200, detail) }), session);
      await loaded();

      expect(screen.getByText('12/10 모집 5명 · 수락 0명')).toBeVisible();
      expect(screen.getByText('12/14 모집 5명 · 수락 0명')).toBeVisible();
      expect(dateBoxes()).toEqual([]);
      expect(screen.queryByRole('button', { name: '전체 해제' })).not.toBeInTheDocument();
    },
  );

  it('[APP-01] Given 지원할 수 있는 USER(판정 7), When 렌더, Then 묶음 이름이 "지원할 날짜"이고 체크 상자가 있으며 배지가 없다', async () => {
    enter(detailApi({ detail: ok(200, MIXED) }));
    await loaded();

    expect(screen.getByText('지원할 날짜')).toBeVisible();
    expect(dateBoxes()).toHaveLength(3);
    expect(screen.queryByText('신청')).not.toBeInTheDocument();
    expect(screen.queryByText('수락')).not.toBeInTheDocument();
  });

  it('[APP-01] Given 12/10과 12/14를 고른 APPLIED 지원이 있는 USER, When 렌더, Then 고른 날짜 줄에만 "신청" 배지가 있고 목록 아래에 수락 대기 안내가 보인다', async () => {
    const applied = {
      ...MIXED,
      myApplication: { id: 30, status: 'APPLIED', workDates: ['2099-12-10', '2099-12-14'] },
    } satisfies components['schemas']['JobDetail'];
    enter(detailApi({ detail: ok(200, applied) }));
    await loaded();

    expect(screen.getByText('날짜별 모집 현황')).toBeVisible();
    expect(dateBoxes()).toEqual([]);
    expect(dateRow('12/10 모집 5명 · 수락 3명')).toHaveTextContent('신청');
    expect(dateRow('12/14 모집 5명 · 수락 4명')).toHaveTextContent('신청');
    expect(dateRow('12/12 모집 5명 · 수락 5명 (마감)')).not.toHaveTextContent('신청');
    expect(screen.getByText('구인자가 수락하면 근무가 확정돼요.')).toBeVisible();
  });

  it('[APP-01] Given 같은 날짜를 고른 ACCEPTED 지원이 있는 USER, When 렌더, Then 그 줄에 "수락" 배지가 있고 수락 대기 안내는 없다', async () => {
    const accepted = {
      ...MIXED,
      myApplication: { id: 30, status: 'ACCEPTED', workDates: ['2099-12-10', '2099-12-14'] },
    } satisfies components['schemas']['JobDetail'];
    enter(detailApi({ detail: ok(200, accepted) }));
    await loaded();

    expect(dateRow('12/10 모집 5명 · 수락 3명')).toHaveTextContent('수락 3명');
    expect(within(dateRow('12/10 모집 5명 · 수락 3명')).getByText('수락')).toBeVisible();
    expect(within(dateRow('12/14 모집 5명 · 수락 4명')).getByText('수락')).toBeVisible();
    expect(within(dateRow('12/12 모집 5명 · 수락 5명 (마감)')).queryByText('수락')).toBeNull();
    expect(screen.queryByText('구인자가 수락하면 근무가 확정돼요.')).not.toBeInTheDocument();
  });

  it.each<[string, Session, components['schemas']['JobDetail']['myApplication']]>([
    ['REJECTED 지원', 'USER', { id: 30, status: 'REJECTED', workDates: ['2099-12-10'] }],
    ['CANCELED 지원', 'USER', { id: 30, status: 'CANCELED', workDates: ['2099-12-10'] }],
    ['비로그인', 'guest', null],
  ])(
    '[APP-01] Given %s, When 렌더, Then 날짜 줄에 배지가 없다',
    async (_name, session, myApplication) => {
      enter(detailApi({ detail: ok(200, { ...MIXED, myApplication }) }), session);
      await loaded();

      expect(screen.queryByText('신청')).not.toBeInTheDocument();
      expect(screen.queryByText('수락')).not.toBeInTheDocument();
    },
  );

  it('[APP-01] Given 서버가 400(field workDates)을 돌려줌, When 지원, Then 서버 메시지가 날짜 목록 아래에 보이고 상세가 새로고침된다', async () => {
    const user = userEvent.setup();
    const message = '공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요.';
    const { fetchMock } = enter(
      detailApi({
        apply: ok(400, {
          code: 'INVALID_INPUT',
          message: '',
          fieldErrors: [{ field: 'workDates', message }],
        }),
      }),
    );
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    expect(await screen.findByText(message)).toBeVisible();
    expect(
      screen
        .queryAllByRole('alert')
        .filter((alert) => !alert.hasAttribute('data-astryx-live-region')),
    ).toHaveLength(0);
    expect(screen.queryByRole('region', { name: '알림' })).not.toBeInTheDocument();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
  });
});

describe('공고 상세 /jobs/:id 공고 전환', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given 첫 공고에서 날짜를 해제함, When 다른 공고 상세로 이동, Then 그 공고의 모든 날짜가 골라져 있다', async () => {
    const user = userEvent.setup();
    const other = {
      ...DETAIL,
      id: 102,
      title: '배 적과 도와주세요',
      dateSlots: [
        { workDate: '2099-12-20', acceptedCount: 0, remaining: 3 },
        { workDate: '2099-12-21', acceptedCount: 0, remaining: 3 },
      ],
    } satisfies components['schemas']['JobDetail'];
    const base = detailApi();
    renderAt({
      path: '/jobs/101',
      session: 'USER',
      routes: (
        <>
          <Link to="/jobs/102">다른 공고</Link>
          <Link to="/jobs/101">처음 공고</Link>
          <AppRoutes />
        </>
      ),
      handle: (request) => {
        if (request.method === 'GET' && request.url === '/api/jobs/102') {
          return Promise.resolve(json(200, other));
        }
        if (request.method === 'GET' && request.url.startsWith('/api/jobs/102/questions')) {
          return Promise.resolve(
            json(200, { content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }),
          );
        }
        return base(request);
      },
    });
    await loaded();
    await user.click(screen.getByRole('checkbox', { name: /^12\/10/ }));

    await user.click(screen.getByRole('link', { name: '다른 공고' }));
    await screen.findByRole('heading', { name: other.title });

    expect(dateBoxes().map((box) => box.checked)).toEqual([true, true]);

    await user.click(screen.getByRole('checkbox', { name: /^12\/21/ }));
    await user.click(screen.getByRole('link', { name: '처음 공고' }));
    await screen.findByRole('heading', { name: DETAIL.title });

    expect(dateBoxes().map((box) => box.checked)).toEqual([true, true, true]);
  });
});

describe('공고 상세 /jobs/:id 신고', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function submitReport(detail: components['schemas']['JobDetail']): Promise<SentReport[]> {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(withReportApi(detailApi({ detail: ok(200, detail) }), sent));
    await loaded();
    await user.click(
      within(screen.getByRole('region', { name: '구인자' })).getByRole('button', {
        name: '신고하기',
      }),
    );
    const dialog = within(await screen.findByRole('dialog'));
    await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));
    await user.click(
      await screen.findByRole('option', { name: REPORT_REASONS[0]?.codeName ?? '' }),
    );
    await user.type(dialog.getByLabelText('신고 내용'), REPORT_CONTENT);
    await user.click(dialog.getByRole('button', { name: '신고하기' }));
    await waitFor(() => expect(sent).toHaveLength(1));
    return sent;
  }

  it('[RPT-01] Given 공고 상세에서 myApplication이 null이 아님, When [신고하기]로 제출, Then 본문에 targetId=poster.id, jobPostId=공고 id가 있고 applicationId는 없다', async () => {
    const sent = await submitReport({
      ...DETAIL,
      myApplication: { id: 30, status: 'APPLIED', workDates: [] },
    });

    expect(sent[0]?.body).toEqual({
      targetId: 12,
      jobPostId: 101,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });

  it('[RPT-01] Given 지원 이력이 없는 USER가 공고 상세를 봄(myApplication null), When 사유와 내용을 적어 제출, Then POST /api/reports 본문에 targetId=poster.id와 jobPostId가 들어간다', async () => {
    const sent = await submitReport(DETAIL);

    expect(sent[0]?.body).toEqual({
      targetId: 12,
      jobPostId: 101,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });
});

describe('공고 상세 사진 카드', () => {
  const THREE = [55, 56, 57].map((id) => ({
    id,
    originalName: `p${id}.jpg`,
    contentType: 'image/jpeg',
    sizeBytes: 1000,
  }));
  const withFiles = (
    files: components['schemas']['JobDetail']['files'],
    extra: Partial<components['schemas']['JobDetail']> = {},
  ) => detailApi({ detail: ok(200, { ...DETAIL, ...extra, files }) });

  function bigPhoto(card: { getByRole: typeof screen.getByRole }, n: number): HTMLElement {
    return card.getByRole('img', { name: `${DETAIL.title} 사진 ${n}` });
  }

  it('[JOB-02] Given 사진 3장인 공고, When 상세 렌더, Then 사진 카드에 큰 사진 1장과 작은 사진 3개가 있다', async () => {
    enter(withFiles(THREE), 'guest');
    await loaded();

    const card = within(screen.getByRole('region', { name: '사진' }));
    expect(bigPhoto(card, 1)).toHaveAttribute('src', '/api/files/55');
    expect(card.getAllByRole('group').map((g) => g.getAttribute('aria-label'))).toEqual([
      '사진 1 크게 보기',
      '사진 2 크게 보기',
      '사진 3 크게 보기',
    ]);
  });

  it('[JOB-02] Given 사진 3장인 공고, When "사진 2 크게 보기"를 누름, Then 큰 사진이 둘째 사진으로 바뀌고 작은 사진 3개는 그대로다', async () => {
    enter(withFiles(THREE), 'guest');
    await loaded();

    const card = within(screen.getByRole('region', { name: '사진' }));
    await userEvent.click(
      within(card.getByRole('group', { name: '사진 2 크게 보기' })).getByRole('button'),
    );

    expect(bigPhoto(card, 2)).toHaveAttribute('src', '/api/files/56');
    expect(card.queryByRole('img', { name: `${DETAIL.title} 사진 1` })).toBeNull();
    expect(card.getAllByRole('group')).toHaveLength(3);
  });

  it('[JOB-02] Given 사진 1장인 공고, When 렌더, Then 큰 사진만 있고 작은 사진 줄이 없다', async () => {
    enter(withFiles(THREE.slice(0, 1)), 'guest');
    await loaded();

    const card = within(screen.getByRole('region', { name: '사진' }));
    expect(bigPhoto(card, 1)).toBeVisible();
    expect(card.queryAllByRole('group')).toHaveLength(0);
  });

  it('[JOB-02] Given 사진이 없는 공고, When 렌더, Then 사진 카드가 없다', async () => {
    enter(withFiles([]), 'guest');
    await loaded();

    expect(screen.queryByRole('region', { name: '사진' })).toBeNull();
  });

  it('[JOB-03] Given 사진이 있는 공고, When 렌더, Then 사진 카드가 제목 다음, 공고 내용 카드 앞에 오고 공고 내용 카드에는 이미지가 없다', async () => {
    enter(withFiles(THREE), 'guest');
    await loaded();

    const heading = screen.getByRole('heading', { name: DETAIL.title });
    const photos = screen.getByRole('region', { name: '사진' });
    const content = screen.getByRole('region', { name: '공고 내용' });
    expect(heading.compareDocumentPosition(photos) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(photos.compareDocumentPosition(content) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(content.querySelectorAll('img')).toHaveLength(0);
  });

  it('[JOB-03] Given 내가 작성자인 HIDDEN 공고, When 렌더, Then 작성자 안내가 사진 카드보다 앞에 온다', async () => {
    enter(withFiles(THREE, { ...OWN, status: 'HIDDEN', hiddenReason: '사유' }));
    await loaded();

    const guide = screen.getByRole('region', { name: '작성자 안내' });
    const photos = screen.getByRole('region', { name: '사진' });
    expect(guide.compareDocumentPosition(photos) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});

describe('공고 상세 /jobs/:id 작업일 예보', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  const WEATHER = [
    {
      workDate: '2099-12-10',
      tempMin: 3,
      tempMax: 14,
      popMax: 20,
      precipitation: 'NONE',
      windMax: 3.2,
      alerts: [],
    },
    {
      workDate: '2099-12-12',
      tempMin: 5,
      tempMax: 16,
      popMax: 10,
      precipitation: 'RAIN',
      windMax: 2,
      alerts: [],
    },
  ] satisfies components['schemas']['WeatherDay'][];

  it('[WTH-03] Given weather에 두 날짜가 있는 공고 상세, When 렌더, Then "작업일 예보" 카드에 날짜마다 한 줄이 있고 "12/10 최저 3℃ 최고 14℃ 강수확률 20% 강수 없음 바람 3.2m/s" 형식으로 보인다', async () => {
    enter(detailApi({ detail: ok(200, { ...DETAIL, weather: WEATHER }) }), 'guest');
    await loaded();

    const card = within(screen.getByRole('region', { name: '작업일 예보' }));
    expect(card.getAllByRole('listitem')).toHaveLength(2);
    expect(
      card.getByText('12/10 최저 3℃ 최고 14℃ 강수확률 20% 강수 없음 바람 3.2m/s'),
    ).toBeVisible();
    expect(card.getByText('12/12 최저 5℃ 최고 16℃ 강수확률 10% 비 바람 2.0m/s')).toBeVisible();

    const conditions = screen.getByRole('region', { name: '근무 조건' });
    const weather = screen.getByRole('region', { name: '작업일 예보' });
    const poster = screen.getByRole('region', { name: '구인자' });
    expect(
      conditions.compareDocumentPosition(weather) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(weather.compareDocumentPosition(poster) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('[WTH-03] Given weather가 빈 배열, When 렌더, Then "작업일 예보" 카드가 없다', async () => {
    enter(detailApi({ detail: ok(200, { ...DETAIL, weather: [] }) }), 'guest');
    await loaded();
    await screen.findByRole('region', { name: '구인자' });

    expect(screen.queryByRole('region', { name: '작업일 예보' })).toBeNull();
  });
});

describe('공고 상세 /jobs/:id 좁은 화면 배치', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  const WEATHER = [
    {
      workDate: '2099-12-10',
      tempMin: 3,
      tempMax: 14,
      popMax: 20,
      precipitation: 'NONE',
      windMax: 3.2,
      alerts: [],
    },
  ] satisfies components['schemas']['WeatherDay'][];

  function regionsInOrder(names: readonly string[]): HTMLElement[] {
    return names.map((name) => screen.getByRole('region', { name }));
  }

  function expectOrder(regions: readonly HTMLElement[]): void {
    for (let index = 0; index + 1 < regions.length; index += 1) {
      const current = regions[index];
      const next = regions[index + 1];
      if (current === undefined || next === undefined) {
        throw new Error('구역이 순서대로 있지 않습니다.');
      }
      expect(current.compareDocumentPosition(next) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    }
  }

  it('[JOB-03] Given 좁은 화면과 작업일 예보가 있는 공고, When 렌더, Then 구역이 근무 조건, 작업일 예보, 구인자, 공고 내용, 작업 장소 위치 순서다', async () => {
    stubScreen(true);
    enter(detailApi({ detail: ok(200, { ...DETAIL, weather: WEATHER }) }), 'guest');
    await loaded();

    expectOrder(
      regionsInOrder(['근무 조건', '작업일 예보', '구인자', '공고 내용', '작업 장소 위치']),
    );
  });

  it('[JOB-03] Given 넓은 화면과 작업일 예보가 있는 공고, When 렌더, Then 구역이 공고 내용, 작업 장소 위치, 근무 조건, 작업일 예보, 구인자 순서다', async () => {
    stubScreen(false);
    enter(detailApi({ detail: ok(200, { ...DETAIL, weather: WEATHER }) }), 'guest');
    await loaded();

    expectOrder(
      regionsInOrder(['공고 내용', '작업 장소 위치', '근무 조건', '작업일 예보', '구인자']),
    );
  });

  it('[APP-01] Given 좁은 화면에서 날짜 하나를 해제함, When 폭을 바꿈, Then 고른 날짜가 그대로이고 지원 요청의 workDates가 맞다', async () => {
    const screenStub = stubScreen(true);
    const user = userEvent.setup();
    const bodies: unknown[] = [];
    enter(withApplyBodies(detailApi({ detail: ok(200, MIXED) }), bodies));
    await loaded();

    await user.click(screen.getByRole('checkbox', { name: /^12\/10/ }));
    expect(dateBoxes().map((box) => box.checked)).toEqual([false, true, true]);

    screenStub.resize(false);
    expect(dateBoxes().map((box) => box.checked)).toEqual([false, true, true]);
    screenStub.resize(true);
    expect(dateBoxes().map((box) => box.checked)).toEqual([false, true, true]);

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    expect(await screen.findByText('지원했어요')).toBeVisible();
    expect(bodies).toEqual([{ workDates: ['2099-12-12', '2099-12-14'] }]);
  });

  it('[RPT-01] Given 좁은 화면에서 신고 창을 엶, When 폭을 바꿈, Then 신고 창이 그대로 열려 있다', async () => {
    const screenStub = stubScreen(true);
    const user = userEvent.setup();
    enter(detailApi());
    await loaded();

    await user.click(
      within(screen.getByRole('region', { name: '구인자' })).getByRole('button', {
        name: '신고하기',
      }),
    );
    expect(await screen.findByRole('dialog')).toBeVisible();

    screenStub.resize(false);

    expect(await screen.findByRole('dialog')).toBeVisible();
  });

  it('[APP-01] Given 좁은 화면에서 지원 취소 창을 엶, When 폭을 바꿈, Then 지원 취소 창이 그대로 열려 있다', async () => {
    const screenStub = stubScreen(true);
    const user = userEvent.setup();
    enter(
      detailApi({
        detail: ok(200, { ...DETAIL, myApplication: { id: 30, status: 'APPLIED', workDates: [] } }),
      }),
    );
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원 취소' }));
    expect(await screen.findByRole('alertdialog')).toBeVisible();

    screenStub.resize(false);

    expect(await screen.findByRole('alertdialog')).toBeVisible();
  });
});

describe('공고 상세 /jobs/:id 지원 강조', () => {
  afterEach(() => {
    restoreMotion();
  });

  function applyingApi(apply: Answer = ok(201, applicationOf())) {
    let applied = false;
    return detailApi({
      detail: () =>
        json(
          200,
          applied
            ? { ...DETAIL, myApplication: { id: 30, status: 'APPLIED', workDates: [] } }
            : DETAIL,
        ),
      apply: () => {
        const response = apply();
        applied = response instanceof Response && response.ok;
        return response;
      },
    });
  }

  it('[APP-01] Given 지원 성공, When 응답 직후, Then HITSTOP_MS 동안 토스트와 새로고침 없이 그대로이고 지난 뒤 한 번씩 일어난다', async () => {
    const user = userEvent.setup();
    stubMotion();
    const clock = controlClock();
    const { client, fetchMock } = enter(applyingApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    await waitFor(() => expect(clock.pending('hold')).toBe(1));
    expect(clock.delays('hold')).toEqual([HITSTOP_MS]);
    expect(screen.queryByText('지원했어요')).not.toBeInTheDocument();
    expect(detailRequests(fetchMock)).toBe(1);
    expect(invalidate).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: '지원 취소' })).not.toBeInTheDocument();

    clock.fire('hold');

    expect(await screen.findByText('지원했어요')).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    expect(screen.getAllByText('지원했어요')).toHaveLength(1);
    expect(invalidate).toHaveBeenCalledTimes(2);
  });

  it('[APP-01] Given 지원 성공, When 결과를 그림, Then 바뀐 [지원 취소] 버튼만 IMPACT_SCALE로 한 번 커졌다 돌아온다', async () => {
    const user = userEvent.setup();
    stubMotion();
    const clock = controlClock();
    enter(applyingApi());
    await loaded();
    await user.click(screen.getByRole('button', { name: '지원하기' }));
    await waitFor(() => expect(clock.pending('hold')).toBe(1));
    expect(pulses).toEqual([]);

    clock.fire('hold');

    await waitFor(() => expect(pulses).toHaveLength(1));
    const target = pulsedElement();
    expect(pulses[0]?.scale).toBe(IMPACT_SCALE);
    expect(within(target).getByRole('button', { name: '지원 취소' })).toBeVisible();
    expect(target.querySelectorAll('button')).toHaveLength(1);

    expect(clock.pending('back')).toBe(1);
    expect(clock.delays('back')).toEqual([IMPACT_MS / 2]);
    expect(clock.delays('end')).toEqual([IMPACT_MS]);
    expect(clock.pending('end')).toBe(1);
    clock.fire('back');
    expect(pulses.map((pulse) => pulse.scale)).toEqual([IMPACT_SCALE, 1]);
    expect(sets).toEqual([]);
    clock.fire('end');
    expect(clock.pending('end')).toBe(0);
    expect(clock.pending('back')).toBe(0);
    expect(sets.map((set) => set.scale)).toEqual([1, 1]);
    expect(pulses.map((pulse) => pulse.element)).toEqual([target, target]);
  });

  it('[APP-01] Given prefers-reduced-motion: reduce, When 지원 성공, Then 멈춤과 강조 없이 바로 그린다', async () => {
    const user = userEvent.setup();
    stubMotion({ reduced: true });
    const clock = controlClock();
    const { fetchMock } = enter(applyingApi());
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    expect(await screen.findByText('지원했어요')).toBeVisible();
    await waitFor(() => expect(detailRequests(fetchMock)).toBe(2));
    expect(clock.pending('hold')).toBe(0);
    expect(clock.pending('back')).toBe(0);
    expect(clock.pending('end')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[APP-01] Given 멈춤 중, When 화면이 사라짐, Then 타이머가 남지 않고 토스트와 무효화는 한 번만 일어난다', async () => {
    const user = userEvent.setup();
    stubMotion();
    const clock = controlClock();
    const { client } = enter(applyingApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await loaded();
    await user.click(screen.getByRole('button', { name: '지원하기' }));
    await waitFor(() => expect(clock.pending('hold')).toBe(1));

    cleanup();

    expect(clock.pending('hold')).toBe(0);
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(2));
    expect(clock.pending('back')).toBe(0);
    expect(clock.pending('end')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[APP-01] Given 지원이 409 INVALID_STATE, When 클릭, Then 멈춤 없이 바로 오류 토스트를 보이고 강조하지 않는다', async () => {
    const user = userEvent.setup();
    stubMotion();
    const clock = controlClock();
    enter(applyingApi(failure(409, 'INVALID_STATE')));
    await loaded();

    await user.click(screen.getByRole('button', { name: '지원하기' }));

    expect(await screen.findByText(MESSAGES.INVALID_STATE)).toBeVisible();
    expect(clock.pending('hold')).toBe(0);
    expect(pulses).toEqual([]);
  });
});

describe('공고 상세 /jobs/:id 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 받은 공고, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(detailApi());
    await loaded();

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByText(DETAIL.description)).toBeVisible();
  });
});
