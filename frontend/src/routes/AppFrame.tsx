import { AppShell } from '@astryxdesign/core/AppShell';
import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Stack';
import type { ReactNode } from 'react';
import { OfflineNotice } from '../components/OfflineNotice';
import { SiteFooter } from '../components/SiteFooter';
import { MobileMenu, TopBar } from './TopBar';

export function AppFrame({
  sideNav,
  mobileExtra,
  children,
}: {
  sideNav?: ReactNode;
  mobileExtra?: ReactNode;
  children: ReactNode;
}) {
  return (
    <AppShell
      topNav={
        <Center axis="horizontal">
          <VStack width="100%" maxWidth={sideNav === undefined ? '74rem' : '100%'}>
            <TopBar />
            <OfflineNotice />
          </VStack>
        </Center>
      }
      sideNav={sideNav}
      mobileNav={{ hasToggle: false, content: <MobileMenu extra={mobileExtra} /> }}
      variant="section"
    >
      <VStack minHeight="100%" justify="between" hAlign="center" padding={4} gap={10}>
        <VStack width="100%" maxWidth={sideNav === undefined ? '72rem' : '100%'}>
          {children}
        </VStack>
        <VStack width="100%" maxWidth={sideNav === undefined ? '72rem' : '100%'}>
          <SiteFooter />
        </VStack>
      </VStack>
    </AppShell>
  );
}
