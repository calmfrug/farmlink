import type { ReactNode } from 'react';
import { SiteFooter } from '../components/SiteFooter';
import { SiteFrame } from './SiteFrame';

export function AppFrame({ children }: { children: ReactNode }) {
  return (
    <SiteFrame>
      <div>{children}</div>
      <SiteFooter />
    </SiteFrame>
  );
}
