import { matchPath } from 'react-router-dom';

export type MenuLink = { to: string; label: string };
export type SectionKey = 'jobs' | 'schedule' | 'posts' | 'me';

export const SECTIONS: readonly (MenuLink & { key: SectionKey })[] = [
  { key: 'jobs', to: '/jobs', label: '일자리' },
  { key: 'schedule', to: '/my/applications', label: '내 일정' },
  { key: 'posts', to: '/my/jobs', label: '공고 관리' },
  { key: 'me', to: '/my', label: '내 정보' },
];

export const NOTIFICATIONS_PATH = '/my/notifications';

export const TABS: Record<SectionKey, readonly MenuLink[]> = {
  jobs: [],
  schedule: [
    { to: '/my/applications', label: '내 지원' },
    { to: '/my/offers', label: '받은 제안' },
    { to: '/my/settlements', label: '정산' },
    { to: '/my/seeker-posts', label: '내 구직 글' },
  ],
  posts: [
    { to: '/my/jobs', label: '내 공고' },
    { to: '/jobs/new', label: '공고 등록' },
    { to: '/seekers', label: '작업자 찾기' },
    { to: '/my/favorites', label: '다시 부르기' },
    { to: '/my/settlements?as=POSTER', label: '보낼 정산' },
  ],
  me: [
    { to: '/my', label: '내 정보' },
    { to: NOTIFICATIONS_PATH, label: '알림' },
    { to: '/my/reports', label: '내 신고' },
  ],
};

const SECTION_OF: readonly (readonly [string, SectionKey])[] = [
  ['/jobs/new', 'posts'],
  ['/jobs/:id/edit', 'posts'],
  ['/jobs/*', 'jobs'],
  ['/seekers/new', 'schedule'],
  ['/seekers/:id/edit', 'schedule'],
  ['/seekers/*', 'posts'],
  ['/applications/:id/review', 'schedule'],
  ['/my', 'me'],
  ['/my/notifications', 'me'],
  ['/my/reports', 'me'],
  ['/my/jobs/*', 'posts'],
  ['/my/favorites', 'posts'],
  ['/my/applications/:id/attendance', 'posts'],
  ['/my/applications', 'schedule'],
  ['/my/offers', 'schedule'],
  ['/my/seeker-posts', 'schedule'],
];

function isPosterSettlement(search: string): boolean {
  return new URLSearchParams(search).get('as') === 'POSTER';
}

export function sectionOf(pathname: string, search: string): SectionKey | null {
  if (matchPath('/my/settlements', pathname) !== null) {
    return isPosterSettlement(search) ? 'posts' : 'schedule';
  }
  return SECTION_OF.find(([pattern]) => matchPath(pattern, pathname) !== null)?.[1] ?? null;
}

export type Current = 'page' | 'true' | undefined;

export function currentOf(to: string, pathname: string): Current {
  const [path = to] = to.split('?');
  if (matchPath(path, pathname) !== null) {
    return 'page';
  }
  return path !== '/my' && matchPath(`${path}/*`, pathname) !== null ? 'true' : undefined;
}
