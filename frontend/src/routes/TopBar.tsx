import { DropdownMenu, type DropdownMenuOption } from '@astryxdesign/core/DropdownMenu';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { Bell as BellIcon } from 'lucide-react';
import { useEffect, useRef, type ReactNode } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useUnreadCount } from '../api/hooks/useNotifications';
import type { Me } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { useLogout } from '../auth/useLogout';
import { ButtonLink } from '../components/ButtonLink';
import { currentOf, NOTIFICATIONS_PATH, sectionOf, SECTIONS, TABS, type MenuLink } from './menu';
import { NARROW_SCREEN } from './narrowScreen';
import { unreadLabel } from './unreadLabel';

const GUEST_FIND = SECTIONS.filter((section) => section.key === 'jobs');
const USER_FIND = SECTIONS.filter((section) => section.key !== 'me');
const USER_ACCOUNT = TABS.me.filter((item) => item.to !== NOTIFICATIONS_PATH);
const ADMIN_ACCOUNT = TABS.me.filter((item) => item.to === '/my');

function useUnreadLabel(): string | null {
  const { pathname } = useLocation();
  const { data: count, refetch } = useUnreadCount();
  const shownPath = useRef(pathname);

  useEffect(() => {
    if (shownPath.current !== pathname) {
      shownPath.current = pathname;
      void refetch({ cancelRefetch: false });
    }
  }, [pathname, refetch]);

  useEffect(() => {
    const onFocus = () => void refetch({ cancelRefetch: false });
    window.addEventListener('focus', onFocus);
    return () => window.removeEventListener('focus', onFocus);
  }, [refetch]);

  return unreadLabel(count);
}

function Bell() {
  const { pathname } = useLocation();
  const shown = useUnreadLabel();
  return (
    <Link
      className="bell"
      to={NOTIFICATIONS_PATH}
      aria-current={currentOf(NOTIFICATIONS_PATH, pathname)}
      aria-label={shown === null ? '알림' : `알림 안 읽은 알림 ${shown}개`}
    >
      <BellIcon size={24} aria-hidden="true" />
      {shown !== null && (
        <span className="count" aria-hidden="true">
          {shown}
        </span>
      )}
    </Link>
  );
}

function MainLinks({ links }: { links: typeof SECTIONS }) {
  const { pathname, search } = useLocation();
  const section = sectionOf(pathname, search);
  return links.map((item) => (
    <Link
      key={item.key}
      to={item.to}
      aria-current={section === item.key ? (currentOf(item.to, pathname) ?? 'true') : undefined}
    >
      {item.label}
    </Link>
  ));
}

function NameMenu({ me }: { me: Me }) {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const { logout, pending } = useLogout();
  const links: readonly MenuLink[] = me.memberType === 'ADMIN' ? ADMIN_ACCOUNT : USER_ACCOUNT;
  const current = links.some((item) => currentOf(item.to, pathname) !== undefined);
  const items: DropdownMenuOption[] = [
    ...links.map((item) => ({ label: item.label, onClick: () => void navigate(item.to) })),
    { label: '로그아웃', variant: 'destructive', isDisabled: pending, onClick: logout },
  ];
  return (
    <div className="name-menu">
      <DropdownMenu
        button={{
          label: me.name ?? '내 계정',
          variant: 'ghost',
          'aria-current': current ? 'true' : undefined,
        }}
        items={items}
      />
    </div>
  );
}

export function TopBar({ toggle }: { toggle?: ReactNode }) {
  const auth = useAuth();
  const isNarrow = useMediaQuery(NARROW_SCREEN);
  const me = auth.status === 'member' ? auth.me : null;
  const isUser = me !== null && me.memberType !== 'ADMIN';

  return (
    <nav aria-label="주 메뉴">
      <Link className="logo" to="/">
        farmlink
      </Link>
      {auth.status === 'guest' && <MainLinks links={GUEST_FIND} />}
      {isUser && !isNarrow && <MainLinks links={USER_FIND} />}
      <div className="top-bar-account">
        {auth.status === 'guest' && (
          <>
            <Link to="/login">로그인</Link>
            <ButtonLink to="/signup">가입</ButtonLink>
          </>
        )}
        {isUser && me.passwordChangeRequired !== true && <Bell />}
        {me !== null && <NameMenu me={me} />}
        {toggle}
      </div>
    </nav>
  );
}
