import { useAppShellMobile } from '@astryxdesign/core/AppShell';
import { Badge } from '@astryxdesign/core/Badge';
import { DropdownMenu, type DropdownMenuOption } from '@astryxdesign/core/DropdownMenu';
import { MobileNav, MobileNavToggle } from '@astryxdesign/core/MobileNav';
import { SideNavItem, SideNavSection } from '@astryxdesign/core/SideNav';
import { TopNav, TopNavHeading, TopNavItem } from '@astryxdesign/core/TopNav';
import { useEffect, useRef, type ReactNode } from 'react';
import { matchPath, useLocation, useNavigate } from 'react-router-dom';
import { useUnreadCount } from '../api/hooks/useNotifications';
import type { Auth } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { useLogout } from '../auth/useLogout';

type MenuLink = { to: string; label: string };
type MenuGroupOf = { title?: string; items: readonly MenuLink[] };

const GUEST_FIND: readonly MenuLink[] = [{ to: '/jobs', label: '일자리 찾기' }];

const GUEST_ACCOUNT: readonly MenuLink[] = [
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
  {
    title: '일손 구하기',
    items: [
      { to: '/my/jobs', label: '내 공고' },
      { to: '/my/favorites', label: '다시 부르기' },
    ],
  },
  {
    items: [
      { to: '/my/settlements', label: '정산' },
      { to: '/my/reports', label: '내 신고' },
      { to: '/my', label: '마이페이지' },
    ],
  },
];

const ADMIN_NAME_MENU: readonly MenuGroupOf[] = [{ items: [{ to: '/my', label: '마이페이지' }] }];

const MAX_BADGE = 99;

function nameMenuOf(auth: Auth): readonly MenuGroupOf[] {
  return auth.status === 'member' && auth.me.memberType === 'ADMIN'
    ? ADMIN_NAME_MENU
    : USER_NAME_MENU;
}

function isInside(pathname: string, to: string): boolean {
  return matchPath({ path: to, end: to === '/my' }, pathname) !== null;
}

function isAt(pathname: string, to: string): boolean {
  return matchPath({ path: to, end: true }, pathname) !== null;
}

function useMemberMenu() {
  const auth = useAuth();
  const { logout, pending } = useLogout();
  const member = auth.status === 'member' ? auth.me : null;

  return {
    auth,
    member,
    isUser: member !== null && member.memberType !== 'ADMIN',
    groups: nameMenuOf(auth),
    logout,
    pending,
  };
}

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

  if (count === undefined || count <= 0) {
    return null;
  }
  return count > MAX_BADGE ? `${MAX_BADGE}+` : String(count);
}

function Bell() {
  const { pathname } = useLocation();
  const shown = useUnreadLabel();
  return (
    <TopNavItem
      label="알림"
      href="/my/notifications"
      isSelected={isAt(pathname, '/my/notifications')}
      aria-label={shown === null ? undefined : `알림 안 읽은 알림 ${shown}개`}
    >
      알림
      {shown !== null && <Badge label={shown} aria-hidden="true" />}
    </TopNavItem>
  );
}

function linkItems(links: readonly MenuLink[], pathname: string) {
  return links.map((item) => (
    <TopNavItem
      key={item.to}
      label={item.label}
      href={item.to}
      isSelected={isAt(pathname, item.to)}
    />
  ));
}

function NameMenu({ name, groups, onLogout, pending }: NameMenuProps) {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const current = groups.some((group) => group.items.some((item) => isInside(pathname, item.to)));
  const items: DropdownMenuOption[] = [
    ...groups.map((group): DropdownMenuOption => ({
      type: 'section',
      title: group.title,
      items: group.items.map((item) => ({
        label: item.label,
        onClick: () => void navigate(item.to),
      })),
    })),
    {
      type: 'section',
      items: [
        { label: '로그아웃', variant: 'destructive', isDisabled: pending, onClick: onLogout },
      ],
    },
  ];
  return (
    <DropdownMenu
      button={{
        label: name,
        variant: 'ghost',
        'aria-current': current ? 'true' : undefined,
      }}
      items={items}
    />
  );
}

type NameMenuProps = {
  name: string;
  groups: readonly MenuGroupOf[];
  onLogout: () => void;
  pending: boolean;
};

export function MobileMenu({ extra }: { extra?: ReactNode }) {
  const { pathname } = useLocation();
  const auth = useAuth();
  const { member, isUser, groups, logout, pending } = useMemberMenu();
  const links = [
    ...(auth.status === 'guest' ? [...GUEST_FIND, ...GUEST_ACCOUNT] : []),
    ...(isUser ? [...FIND_MENU, POST_JOB] : []),
  ];
  return (
    <MobileNav label="전체 메뉴" header={<TopNavHeading heading="farmlink" headingHref="/" />}>
      {links.length > 0 && (
        <SideNavSection title="메뉴" isHeaderHidden>
          {links.map((item) => (
            <SideNavItem
              key={item.to}
              label={item.label}
              href={item.to}
              isSelected={isAt(pathname, item.to)}
            />
          ))}
        </SideNavSection>
      )}
      {extra}
      {member !== null &&
        groups.map((group, index) => (
          <SideNavSection
            key={group.title ?? index}
            title={group.title ?? '내 계정'}
            isHeaderHidden={!group.title}
          >
            {group.items.map((item) => (
              <SideNavItem
                key={item.to}
                label={item.label}
                href={item.to}
                isSelected={isAt(pathname, item.to)}
              />
            ))}
          </SideNavSection>
        ))}
      {member !== null && (
        <SideNavSection title="계정" isHeaderHidden>
          <SideNavItem label="로그아웃" isDisabled={pending} onClick={logout} />
        </SideNavSection>
      )}
    </MobileNav>
  );
}

export function TopBar() {
  const { pathname } = useLocation();
  const { isMobile, closeMobileNav } = useAppShellMobile();

  const openedAt = useRef(pathname);
  useEffect(() => {
    if (openedAt.current !== pathname) {
      openedAt.current = pathname;
      closeMobileNav();
    }
  }, [pathname, closeMobileNav]);
  const { auth, member, isUser, groups, logout, pending } = useMemberMenu();

  return (
    <TopNav
      label="주 메뉴"
      heading={<TopNavHeading heading="farmlink" headingHref="/" />}
      startContent={
        <>
          {auth.status === 'guest' && linkItems(GUEST_FIND, pathname)}
          {isUser && linkItems([...FIND_MENU, POST_JOB], pathname)}
        </>
      }
      endContent={
        <>
          {!isMobile && auth.status === 'guest' && linkItems(GUEST_ACCOUNT, pathname)}
          {isUser && member?.passwordChangeRequired !== true && <Bell />}
          {!isMobile && member !== null && (
            <NameMenu
              name={member.name ?? '내 계정'}
              groups={groups}
              onLogout={logout}
              pending={pending}
            />
          )}
          {(auth.status === 'guest' || member !== null) && <MobileNavToggle label="메뉴" />}
        </>
      }
    />
  );
}
