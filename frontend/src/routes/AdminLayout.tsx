import { Link, Outlet, useMatch } from 'react-router-dom';
import {
  SideNavigationContent,
  SideNavigationHeader,
  SideNavigationItem,
  SideNavigationItemLabel,
  SideNavigationProvider,
  SideNavigationRoot,
} from '../../seed-design/ui/side-navigation';
import { TopBar } from './TopBar';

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
] as const;

function MenuItem({ to, label }: { to: string; label: string }) {
  const current = useMatch({ path: to, end: to === '/admin' }) !== null;
  return (
    <SideNavigationItem asChild current={current} className="max-md:w-auto max-md:shrink-0">
      <Link to={to}>
        <SideNavigationItemLabel>{label}</SideNavigationItemLabel>
      </Link>
    </SideNavigationItem>
  );
}

export function AdminShell() {
  return (
    <>
      <TopBar />
      <Outlet />
    </>
  );
}

export function AdminLayout() {
  return (
    <>
      <div className="flex flex-col md:flex-row">
        <aside className="bg-bg-layer-default shadow-[0_1px_0_var(--seed-color-stroke-neutral-muted)] md:sticky md:top-16 md:h-[calc(100vh-4rem)] md:w-60 md:shrink-0 md:shadow-[1px_0_0_var(--seed-color-stroke-neutral-muted)]">
          <SideNavigationProvider>
            <SideNavigationRoot aria-label="관리자 메뉴" className="max-md:h-auto max-md:w-full">
              <SideNavigationHeader className="flex items-center text-lg font-bold text-fg-neutral max-md:hidden">
                관리자
              </SideNavigationHeader>
              <SideNavigationContent className="gap-0.5 max-md:flex-row max-md:overflow-x-auto max-md:overflow-y-hidden max-md:pb-2 max-md:[mask-image:none]">
                {ADMIN_MENU.map((item) => (
                  <MenuItem key={item.to} to={item.to} label={item.label} />
                ))}
              </SideNavigationContent>
            </SideNavigationRoot>
          </SideNavigationProvider>
        </aside>
        <main className="w-full min-w-0 max-w-[1152px] flex-1 px-4 md:px-6">
          <Outlet />
        </main>
      </div>
    </>
  );
}
