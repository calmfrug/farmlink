import { useRef, type ReactNode } from 'react';
import { OfflineNotice } from '../components/OfflineNotice';
import { BottomMenu } from './BottomMenu';
import { SkipLink } from './SkipLink';
import { SubTabs } from './SubTabs';
import { TopBar } from './TopBar';

export function SiteFrame({ children }: { children: ReactNode }) {
  const main = useRef<HTMLElement>(null);
  return (
    <div className="site-frame">
      <SkipLink main={main} />
      <header className="top-bar">
        <div className="page-in">
          <TopBar />
        </div>
      </header>
      <OfflineNotice />
      <SubTabs />
      <main ref={main} id="main" role="main" tabIndex={0} className="site-main">
        <div className="site-body page-in">{children}</div>
      </main>
      <BottomMenu />
    </div>
  );
}
