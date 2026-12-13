import { NavLink, Outlet } from 'react-router-dom';
import { TRANSITION } from '../components/styles';
import { GlassPanel } from '../components/ui/glass/GlassPanel';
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

const ITEM = `flex h-10 items-center rounded-xl px-3 text-sm text-text-sub hover:bg-tint focus-visible:ring-2 focus-visible:ring-accent ${TRANSITION}`;
const CURRENT = 'bg-accent-soft font-semibold text-accent';

export function AdminLayout() {
  return (
    <>
      <TopBar />
      <div className="flex flex-col sm:flex-row">
        <GlassPanel className="m-2 sm:sticky sm:top-[4.5rem] sm:h-[calc(100vh-5rem)] sm:w-56">
          <nav aria-label="관리자 메뉴" className="flex flex-col gap-1">
            {ADMIN_MENU.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.to === '/admin'}
                className={({ isActive }) => (isActive ? `${ITEM} ${CURRENT}` : ITEM)}
              >
                {item.label}
              </NavLink>
            ))}
          </nav>
        </GlassPanel>
        <main className="mx-auto w-full max-w-6xl px-4 sm:px-6">
          <Outlet />
        </main>
      </div>
    </>
  );
}
