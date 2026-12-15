import { AppShell } from '@astryxdesign/core/AppShell';
import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Stack';
import { TopNav, TopNavHeading, TopNavItem } from '@astryxdesign/core/TopNav';
import type { ReactNode } from 'react';
import type { Me } from '../../auth/AuthContext';
import { useLogout } from '../../auth/useLogout';

type MenuLink = { to: string; label: string };

const GUEST_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '일자리 찾기' },
  { to: '/login', label: '로그인' },
  { to: '/signup', label: '가입' },
];
const USER_MENU: readonly MenuLink[] = [
  { to: '/jobs', label: '일자리 찾기' },
  { to: '/my', label: '마이페이지' },
];
const ADMIN_MENU: readonly MenuLink[] = [
  { to: '/admin', label: '관리자' },
  { to: '/my', label: '마이페이지' },
];

function menuOf(member: Me | undefined): readonly MenuLink[] {
  if (member === undefined) {
    return GUEST_MENU;
  }
  return member.memberType === 'ADMIN' ? ADMIN_MENU : USER_MENU;
}

type LandingFrameProps = { member?: Me; hasMenu?: boolean; children: ReactNode };

export function LandingFrame({ member, hasMenu = true, children }: LandingFrameProps) {
  const { logout, pending } = useLogout();
  return (
    <AppShell
      variant="surface"
      topNav={
        <Center axis="horizontal">
          <VStack width="100%" maxWidth="74rem">
            <TopNav
              label="주 메뉴"
              heading={<TopNavHeading heading="farmlink" headingHref="/" />}
              endContent={
                hasMenu && (
                  <>
                    {menuOf(member).map((item) => (
                      <TopNavItem key={item.to} label={item.label} href={item.to} />
                    ))}
                    {member !== undefined && (
                      <TopNavItem label="로그아웃" isDisabled={pending} onClick={logout} />
                    )}
                  </>
                )
              }
            />
          </VStack>
        </Center>
      }
    >
      {children}
    </AppShell>
  );
}
