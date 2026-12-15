import { AppShell } from '@astryxdesign/core/AppShell';
import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Stack';
import type { ReactNode } from 'react';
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
          </VStack>
        </Center>
      }
      sideNav={sideNav}
      mobileNav={{ hasToggle: false, content: <MobileMenu extra={mobileExtra} /> }}
      variant="section"
    >
      <Center axis="horizontal" padding={4}>
        <VStack width="100%" maxWidth={sideNav === undefined ? '72rem' : '100%'}>
          {children}
        </VStack>
      </Center>
    </AppShell>
  );
}
