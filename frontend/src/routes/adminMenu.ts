import { matchPath } from 'react-router-dom';
import type { PendingCounts } from '../api/hooks/useAdminPending';
import { currentOf, type Current, type MenuLink } from './menu';

export type AdminMenuItem = MenuLink & { pending?: keyof PendingCounts };

export const ADMIN_MENU: readonly { title: string; items: readonly AdminMenuItem[] }[] = [
  {
    title: '처리할 일',
    items: [
      { to: '/admin', label: '대시보드' },
      { to: '/admin/reports', label: '신고', pending: 'reports' },
      { to: '/admin/disputes', label: '출근 이의', pending: 'disputes' },
    ],
  },
  {
    title: '사람과 글',
    items: [
      { to: '/admin/members', label: '회원', pending: 'passwordResets' },
      { to: '/admin/jobs', label: '공고', pending: 'blindedJobs' },
      { to: '/admin/seeker-posts', label: '구직 글', pending: 'blindedSeekerPosts' },
      { to: '/admin/blocks', label: '차단' },
    ],
  },
  {
    title: '운영',
    items: [
      { to: '/admin/batch', label: '배치' },
      { to: '/admin/push', label: '외부 알림' },
      { to: '/admin/codes', label: '공통코드' },
      { to: '/admin/access-logs', label: '접근 기록' },
    ],
  },
];

export function adminCurrentOf(to: string, pathname: string): Current {
  return to === '/admin' && matchPath(to, pathname) === null ? undefined : currentOf(to, pathname);
}

export function pendingOf(item: AdminMenuItem, counts: PendingCounts | undefined): number {
  return item.pending === undefined ? 0 : (counts?.[item.pending].count ?? 0);
}
