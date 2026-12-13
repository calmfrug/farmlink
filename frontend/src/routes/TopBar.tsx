import { IconBellLine } from '@karrotmarket/react-monochrome-icon';
import { useEffect, useRef, useState } from 'react';
import { Link, matchPath, NavLink, useLocation, useNavigate } from 'react-router-dom';
import {
  MenuContent,
  MenuGroup,
  MenuGroupLabel,
  MenuItem,
  MenuRoot,
  MenuTrigger,
} from '../../seed-design/ui/menu';
import { useUnreadCount } from '../api/hooks/useNotifications';
import type { Auth } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { Button, LinkButton } from '../components/Button';
import { TRANSITION } from '../components/styles';
import { useToast } from '../components/Toast';
import { errorView } from '../lib/errors';

type MenuLink = { to: string; label: string };
type MenuGroupOf = { title?: string; items: readonly MenuLink[] };

const GUEST_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '공고 검색' },
  { to: '/login', label: '로그인' },
  { to: '/signup', label: '가입' },
];

const FIND_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '공고 검색' },
  { to: '/seekers', label: '구직자 찾기' },
];

const POST_JOB: MenuLink = { to: '/jobs/new', label: '공고 등록' };

const USER_NAME_MENU: readonly MenuGroupOf[] = [
  {
    title: '일 찾기',
    items: [
      { to: '/my/applications', label: '내 지원' },
      { to: '/my/offers', label: '받은 제안' },
      { to: '/my/seeker-posts', label: '내 구직 글' },
    ],
  },
  { title: '일손 구하기', items: [{ to: '/my/jobs', label: '내 공고' }] },
  {
    items: [
      { to: '/my/settlements', label: '정산' },
      { to: '/my/reports', label: '내 신고' },
      { to: '/my', label: '마이페이지' },
    ],
  },
];

const ADMIN_NAME_MENU: readonly MenuGroupOf[] = [{ items: [{ to: '/my', label: '마이페이지' }] }];

const ITEM = `inline-flex h-10 items-center rounded-xl px-3 text-base font-medium text-text-sub hover:bg-tint focus-visible:ring-2 focus-visible:ring-accent ${TRANSITION}`;
const CURRENT = 'font-semibold text-text';
const DESKTOP = 'hidden md:flex';
const MOBILE_ROW = `flex h-12 w-full items-center rounded-xl px-3 text-base font-medium text-text-sub hover:bg-tint ${TRANSITION}`;

function nameMenuOf(auth: Auth): readonly MenuGroupOf[] {
  return auth.status === 'member' && auth.me.memberType === 'ADMIN'
    ? ADMIN_NAME_MENU
    : USER_NAME_MENU;
}

function isInside(pathname: string, to: string): boolean {
  return matchPath({ path: to, end: to === '/my' }, pathname) !== null;
}

const MAX_BADGE = 99;

function UnreadBadge() {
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

  if (count === undefined || count <= 0) {
    return null;
  }
  const shown = count > MAX_BADGE ? `${MAX_BADGE}+` : String(count);
  return (
    <>
      {' '}
      <span
        aria-hidden="true"
        className="ml-1.5 rounded-full bg-accent px-1.5 text-xs font-semibold text-white tabular-nums"
      >
        {shown}
      </span>
      <span className="sr-only">안 읽은 알림 {shown}개</span>
    </>
  );
}

function Bell() {
  return (
    <NavLink
      to="/my/notifications"
      end
      className={({ isActive }) => (isActive ? `${ITEM} ${CURRENT}` : ITEM)}
    >
      <IconBellLine aria-hidden="true" width={24} height={24} />
      <span className="sr-only">알림</span>
      <UnreadBadge />
    </NavLink>
  );
}

function NameMenu({ name, groups, onLogout, pending }: NameMenuProps) {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const current = groups.some((group) => group.items.some((item) => isInside(pathname, item.to)));
  return (
    <MenuRoot open={open} onOpenChange={setOpen}>
      <MenuTrigger asChild>
        <Button variant="ghost" size="sm" aria-current={current ? 'true' : undefined}>
          {name}
        </Button>
      </MenuTrigger>
      {open && (
        <MenuContent>
          {groups.map((group) => (
            <MenuGroup key={group.items[0].to}>
              {group.title !== undefined && <MenuGroupLabel>{group.title}</MenuGroupLabel>}
              {group.items.map((item) => (
                <MenuItem key={item.to} label={item.label} onClick={() => void navigate(item.to)} />
              ))}
            </MenuGroup>
          ))}
          <MenuItem label="로그아웃" tone="critical" disabled={pending} onClick={onLogout} />
        </MenuContent>
      )}
    </MenuRoot>
  );
}

type NameMenuProps = {
  name: string;
  groups: readonly MenuGroupOf[];
  onLogout: () => void;
  pending: boolean;
};

function MobileList({
  links,
  groups,
  onLogout,
  pending,
  onClose,
}: {
  links: readonly MenuLink[];
  groups: readonly MenuGroupOf[];
  onLogout: () => void;
  pending: boolean;
  onClose: () => void;
}) {
  return (
    <ul aria-label="전체 메뉴" className="flex flex-col border-t px-4 py-2 md:hidden">
      {[...links, ...groups.flatMap((group) => group.items)].map((item) => (
        <li key={item.to}>
          <Link to={item.to} className={MOBILE_ROW} onClick={onClose}>
            {item.label}
          </Link>
        </li>
      ))}
      <li>
        <button
          type="button"
          className={`${MOBILE_ROW} text-critical`}
          disabled={pending}
          onClick={() => {
            onClose();
            onLogout();
          }}
        >
          로그아웃
        </button>
      </li>
    </ul>
  );
}

export function TopBar() {
  const auth = useAuth();
  const toast = useToast();
  const [expanded, setExpanded] = useState(false);

  function logout(): void {
    auth.logout.mutate(undefined, {
      onError: (error) => toast.show(errorView(error, 'action').message, 'error'),
    });
  }

  const member = auth.status === 'member' ? auth.me : null;
  const isUser = member !== null && member.memberType !== 'ADMIN';
  const groups = nameMenuOf(auth);

  return (
    <header className="sticky top-0 z-30 border-b bg-surface">
      <div className="flex h-14 items-center justify-between px-4 md:h-16 md:px-6">
        <Link to="/" className="rounded-xl text-xl font-bold tracking-tight text-text">
          farmlink
        </Link>
        <nav aria-label="주 메뉴" className="flex items-center gap-1">
          {auth.status === 'guest' &&
            GUEST_MENU.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end
                className={({ isActive }) => (isActive ? `${ITEM} ${CURRENT}` : ITEM)}
              >
                {item.label}
              </NavLink>
            ))}
          {isUser &&
            FIND_MENU.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end
                className={({ isActive }) => `${DESKTOP} ${isActive ? `${ITEM} ${CURRENT}` : ITEM}`}
              >
                {item.label}
              </NavLink>
            ))}
          {isUser && (
            <div className={DESKTOP}>
              <LinkButton to={POST_JOB.to} variant="secondary" size="sm">
                {POST_JOB.label}
              </LinkButton>
            </div>
          )}
          {isUser && <Bell />}
          {member !== null && (
            <div className={isUser ? DESKTOP : 'flex'}>
              <NameMenu
                name={member.name ?? '내 계정'}
                groups={groups}
                onLogout={logout}
                pending={auth.logout.isPending}
              />
            </div>
          )}
          {isUser && (
            <Button
              variant="ghost"
              size="sm"
              className="md:hidden"
              aria-expanded={expanded}
              onClick={() => setExpanded(!expanded)}
            >
              메뉴
            </Button>
          )}
        </nav>
      </div>
      {isUser && expanded && (
        <MobileList
          links={[...FIND_MENU, POST_JOB]}
          groups={groups}
          onLogout={logout}
          pending={auth.logout.isPending}
          onClose={() => setExpanded(false)}
        />
      )}
    </header>
  );
}
