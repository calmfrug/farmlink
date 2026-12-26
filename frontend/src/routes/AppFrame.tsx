import { AppShell, useAppShellMobile } from '@astryxdesign/core/AppShell';
import { MobileNav, MobileNavToggle } from '@astryxdesign/core/MobileNav';
import { VStack } from '@astryxdesign/core/Stack';
import { TopNavHeading } from '@astryxdesign/core/TopNav';
import { useEffect, useRef, type ReactNode } from 'react';
import { useLocation } from 'react-router-dom';
import { OfflineNotice } from '../components/OfflineNotice';
import { SiteFooter } from '../components/SiteFooter';
import { SiteFrame } from './SiteFrame';
import { TopBar } from './TopBar';

export function AppFrame({ children }: { children: ReactNode }) {
  return (
    <SiteFrame>
      <div>{children}</div>
      <SiteFooter />
    </SiteFrame>
  );
}

function AdminMenuToggle() {
  const { pathname } = useLocation();
  const { closeMobileNav } = useAppShellMobile();
  const openedAt = useRef(pathname);
  useEffect(() => {
    if (openedAt.current !== pathname) {
      openedAt.current = pathname;
      closeMobileNav();
    }
  }, [pathname, closeMobileNav]);
  return <MobileNavToggle label="메뉴" />;
}

export function AdminFrame({
  sideNav,
  mobileMenu,
  children,
}: {
  sideNav?: ReactNode;
  mobileMenu?: ReactNode;
  children: ReactNode;
}) {
  return (
    <AppShell
      topNav={
        <div className="top-bar">
          <div className="top-bar-wide">
            <TopBar toggle={mobileMenu === undefined ? undefined : <AdminMenuToggle />} />
          </div>
          <OfflineNotice />
        </div>
      }
      sideNav={sideNav}
      mobileNav={{
        hasToggle: false,
        content: (
          <MobileNav
            label="전체 메뉴"
            header={<TopNavHeading heading="farmlink" headingHref="/" />}
          >
            {mobileMenu}
          </MobileNav>
        ),
      }}
      variant="wash"
    >
      <VStack minHeight="100%" justify="between" padding={4} gap={10}>
        <VStack width="100%">{children}</VStack>
        <SiteFooter />
      </VStack>
    </AppShell>
  );
}
