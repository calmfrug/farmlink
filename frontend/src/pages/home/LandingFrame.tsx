import { AppShell } from '@astryxdesign/core/AppShell';
import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Stack';
import type { ReactNode } from 'react';
import { MobileMenu, TopBar } from '../../routes/TopBar';

export function LandingFrame({ children }: { children: ReactNode }) {
  return (
    <AppShell
      variant="surface"
      topNav={
        <Center axis="horizontal">
          <VStack width="100%" maxWidth="74rem">
            <TopBar />
          </VStack>
        </Center>
      }
      mobileNav={{ hasToggle: false, content: <MobileMenu /> }}
    >
      {children}
    </AppShell>
  );
}
