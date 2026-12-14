import { NavLink, Outlet } from 'react-router-dom';
import { TRANSITION } from '../components/styles';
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

const ITEM = `flex min-h-11 items-center whitespace-nowrap rounded-[10px] px-2.5 text-sm font-medium focus-visible:ring-2 focus-visible:ring-accent ${TRANSITION}`;
const IDLE = 'text-fg-neutral-muted hover:bg-bg-transparent-pressed';
const CURRENT = 'bg-bg-neutral-weak font-bold text-fg-neutral';

export function AdminLayout() {
  return (
    <>
      <TopBar />
      <div className="flex flex-col md:flex-row">
        <aside className="bg-bg-layer-default shadow-[0_1px_0_var(--seed-color-stroke-neutral-muted)] md:sticky md:top-16 md:h-[calc(100vh-4rem)] md:w-60 md:shrink-0 md:shadow-[1px_0_0_var(--seed-color-stroke-neutral-muted)]">
          <nav
            aria-label="관리자 메뉴"
            className="flex flex-row gap-0.5 overflow-x-auto p-2 md:flex-col"
          >
            <div className="hidden min-h-16 items-center px-2.5 text-lg font-bold text-fg-neutral md:flex">
              관리자
            </div>
            {ADMIN_MENU.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.to === '/admin'}
                className={({ isActive }) => `${ITEM} ${isActive ? CURRENT : IDLE}`}
              >
                {item.label}
              </NavLink>
            ))}
          </nav>
        </aside>
        <main className="w-full min-w-0 max-w-[1152px] flex-1 px-4 md:px-6">
          <Outlet />
        </main>
      </div>
    </>
  );
}
