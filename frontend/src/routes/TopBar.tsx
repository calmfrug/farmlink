import { IconBellLine, IconChevronDownLine } from '@karrotmarket/react-monochrome-icon';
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
import { TRANSITION } from '../components/styles';
import { useToast } from '../components/Toast';
import { errorView } from '../lib/errors';

type MenuLink = { to: string; label: string };
type MenuGroupOf = { title?: string; items: readonly MenuLink[] };

const GUEST_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '일자리 찾기' },
  { to: '/login', label: '로그인' },
  { to: '/signup', label: '가입' },
];

const FIND_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '일자리 찾기' },
  { to: '/seekers', label: '작업자 찾기' },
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

const ITEM = `inline-flex items-center gap-1 rounded-lg text-[15px] font-medium text-fg-on-brand-solid hover:bg-[rgb(244_237_230/0.1)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-[#d4de72] ${TRANSITION}`;
const CURRENT = 'bg-[rgb(244_237_230/0.16)] font-bold';
const POST = `mr-2 hidden h-9 items-center rounded-lg bg-fg-on-brand-solid px-3 text-sm font-bold text-bg-brand-solid hover:bg-[#e8dfd4] md:inline-flex ${TRANSITION}`;
const TEXT_ITEM = 'h-10 px-3';
const ICON_ITEM = 'relative size-11 justify-center';
const MOBILE_ROW = `flex h-12 w-full items-center rounded-lg px-3 text-[15px] font-medium hover:bg-tint ${TRANSITION}`;

function itemClass(isActive: boolean, extra = TEXT_ITEM): string {
  return `${ITEM} ${extra} ${isActive ? CURRENT : ''}`;
}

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
        className="absolute right-[3px] top-[5px] h-[18px] min-w-[18px] rounded-full bg-[#d4de72] px-[5px] text-center text-[11px] font-bold leading-[18px] text-[#313d1a] tabular-nums"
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
      className={({ isActive }) => itemClass(isActive, ICON_ITEM)}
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
        <button
          type="button"
          aria-current={current ? 'true' : undefined}
          className={`${itemClass(current)} aria-expanded:bg-[rgb(244_237_230/0.16)]`}
        >
          {name}
          <IconChevronDownLine aria-hidden="true" width={16} height={16} />
        </button>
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
}: {
  links: readonly MenuLink[];
  groups: readonly MenuGroupOf[];
  onLogout: () => void;
  pending: boolean;
}) {
  return (
    <ul aria-label="전체 메뉴" className="flex flex-col border-t bg-surface px-4 py-2 md:hidden">
      {[...links, ...groups.flatMap((group) => group.items)].map((item) => (
        <li key={item.to}>
          <NavLink
            to={item.to}
            end
            className={({ isActive }) =>
              `${MOBILE_ROW} text-text ${isActive ? 'bg-tint font-bold' : ''}`
            }
          >
            {item.label}
          </NavLink>
        </li>
      ))}
      <li>
        <button
          type="button"
          className={`${MOBILE_ROW} text-fg-critical`}
          disabled={pending}
          onClick={onLogout}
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
  const { pathname } = useLocation();
  const [expandedAt, setExpandedAt] = useState<string | null>(null);
  const expanded = expandedAt === pathname;

  function logout(): void {
    auth.logout.mutate(undefined, {
      onError: (error) => toast.show(errorView(error, 'action').message, 'error'),
    });
  }

  const member = auth.status === 'member' ? auth.me : null;
  const isUser = member !== null && member.memberType !== 'ADMIN';
  const groups = nameMenuOf(auth);

  return (
    <header className="sticky top-0 z-30 bg-bg-brand-solid text-fg-on-brand-solid">
      <div className="flex h-14 items-center justify-between px-4 md:h-16 md:px-6">
        <Link to="/" className="rounded-lg text-xl font-bold text-fg-on-brand-solid">
          farmlink
        </Link>
        <nav aria-label="주 메뉴" className="flex items-center gap-1">
          {auth.status === 'guest' &&
            GUEST_MENU.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end
                className={({ isActive }) => itemClass(isActive)}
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
                className={({ isActive }) => itemClass(isActive, `${TEXT_ITEM} max-md:hidden`)}
              >
                {item.label}
              </NavLink>
            ))}
          {isUser && (
            <NavLink
              to={POST_JOB.to}
              end
              className={({ isActive }) => `${POST} ${isActive ? 'bg-[#e8dfd4]' : ''}`}
            >
              {POST_JOB.label}
            </NavLink>
          )}
          {isUser && <Bell />}
          {member !== null && (
            <div className={isUser ? 'hidden md:flex' : 'flex'}>
              <NameMenu
                name={member.name ?? '내 계정'}
                groups={groups}
                onLogout={logout}
                pending={auth.logout.isPending}
              />
            </div>
          )}
          {isUser && (
            <button
              type="button"
              className={`${itemClass(false, ICON_ITEM)} md:hidden`}
              aria-expanded={expanded}
              onClick={() => setExpandedAt(expanded ? null : pathname)}
            >
              메뉴
            </button>
          )}
        </nav>
      </div>
      {isUser && expanded && (
        <MobileList
          links={[...FIND_MENU, POST_JOB]}
          groups={groups}
          onLogout={logout}
          pending={auth.logout.isPending}
        />
      )}
    </header>
  );
}
