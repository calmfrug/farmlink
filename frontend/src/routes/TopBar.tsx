import { Link, NavLink } from 'react-router-dom';
import type { Auth } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { errorView } from '../lib/errors';
import { TRANSITION } from '../components/styles';
import { useToast } from '../components/Toast';
import { GlassBar } from '../components/ui/glass/GlassBar';

type MenuLink = { to: string; label: string };

const GUEST_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '공고 검색' },
  { to: '/login', label: '로그인' },
  { to: '/signup', label: '가입' },
];

const USER_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '공고 검색' },
  { to: '/jobs/new', label: '공고 등록' },
  { to: '/my/jobs', label: '내 공고' },
  { to: '/my/applications', label: '내 지원' },
  { to: '/my/settlements', label: '정산' },
  { to: '/my/reports', label: '내 신고' },
  { to: '/my/notifications', label: '알림' },
  { to: '/my', label: '마이페이지' },
];

const ADMIN_MENU: readonly MenuLink[] = [{ to: '/my', label: '마이페이지' }];

const ITEM = `inline-flex h-10 items-center rounded-xl px-3 text-base font-medium text-text-sub hover:bg-tint focus-visible:ring-2 focus-visible:ring-accent ${TRANSITION}`;
const CURRENT = 'font-semibold text-text';

function menuOf(auth: Auth): readonly MenuLink[] {
  switch (auth.status) {
    case 'loading':
    case 'error':
      return [];
    case 'guest':
      return GUEST_MENU;
    case 'member':
      return auth.me.memberType === 'ADMIN' ? ADMIN_MENU : USER_MENU;
  }
}

export function TopBar() {
  const auth = useAuth();
  const toast = useToast();

  function logout(): void {
    auth.logout.mutate(undefined, {
      onError: (error) => toast.show(errorView(error, 'action').message, 'error'),
    });
  }

  return (
    <GlassBar>
      <Link to="/" className="rounded-xl text-xl font-bold tracking-tight text-text">
        farmlink
      </Link>
      <nav aria-label="주 메뉴" className="flex items-center gap-1">
        {menuOf(auth).map((item) => (
          <NavLink
            key={item.to}
            to={item.to}
            end
            className={({ isActive }) => (isActive ? `${ITEM} ${CURRENT}` : ITEM)}
          >
            {item.label}
          </NavLink>
        ))}
        {auth.status === 'member' && (
          <>
            <span className="px-3 text-sm text-text-sub">{auth.me.name}</span>
            <button
              type="button"
              className={ITEM}
              disabled={auth.logout.isPending}
              onClick={logout}
            >
              로그아웃
            </button>
          </>
        )}
      </nav>
    </GlassBar>
  );
}
