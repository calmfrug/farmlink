import { SideNav, SideNavHeading, SideNavItem, SideNavSection } from '@astryxdesign/core/SideNav';
import { matchPath, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth/useAuth';
import { AdminFrame, AppFrame } from './AppFrame';

const ADMIN_MENU = [
  { to: '/admin', label: '대시보드' },
  { to: '/admin/members', label: '회원 목록' },
  { to: '/admin/jobs', label: '공고 목록' },
  { to: '/admin/seeker-posts', label: '구직 글 목록' },
  { to: '/admin/reports', label: '신고 목록' },
  { to: '/admin/disputes', label: '출근 이의 목록' },
  { to: '/admin/blocks', label: '차단 목록' },
  { to: '/admin/codes', label: '공통코드' },
  { to: '/admin/batch', label: '배치' },
  { to: '/admin/push', label: '외부 알림 발송 현황' },
  { to: '/admin/access-logs', label: '접근 기록' },
] as const;

function AdminSection() {
  const { pathname } = useLocation();
  return (
    <SideNavSection title="관리자 메뉴" isHeaderHidden>
      {ADMIN_MENU.map((item) => (
        <SideNavItem
          key={item.to}
          label={item.label}
          href={item.to}
          isSelected={matchPath({ path: item.to, end: item.to === '/admin' }, pathname) !== null}
        />
      ))}
    </SideNavSection>
  );
}

function AdminSideNav() {
  return (
    <SideNav aria-label="관리자 메뉴" header={<SideNavHeading heading="관리자" />}>
      <AdminSection />
    </SideNav>
  );
}

export function AdminShell() {
  const auth = useAuth();
  const isDenied =
    auth.status === 'guest' || (auth.status === 'member' && auth.me.memberType !== 'ADMIN');
  if (isDenied) {
    return (
      <AppFrame>
        <Outlet />
      </AppFrame>
    );
  }
  const isAdmin = auth.status === 'member';
  return (
    <AdminFrame
      sideNav={isAdmin ? <AdminSideNav /> : undefined}
      mobileMenu={isAdmin ? <AdminSection /> : undefined}
    >
      <Outlet />
    </AdminFrame>
  );
}

export function AdminLayout() {
  return <Outlet />;
}
