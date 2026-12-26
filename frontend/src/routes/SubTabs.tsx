import { useEffect, useRef } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { useUnreadCount } from '../api/hooks/useNotifications';
import { useAuth } from '../auth/useAuth';
import { currentOf, NOTIFICATIONS_PATH, sectionOf, TABS } from './menu';
import { unreadLabel } from './unreadLabel';

function UnreadTab() {
  const shown = unreadLabel(useUnreadCount().data);
  return (
    <>
      알림
      {shown !== null && (
        <span className="count" aria-hidden="true">
          {shown}
        </span>
      )}
    </>
  );
}

export function SubTabs() {
  const auth = useAuth();
  const { pathname, search } = useLocation();
  const list = useRef<HTMLDivElement>(null);
  const isUser = auth.status === 'member' && auth.me.memberType !== 'ADMIN';
  const section = isUser ? sectionOf(pathname, search) : null;
  const tabs = section === null ? [] : TABS[section];

  useEffect(() => {
    const shown = list.current;
    const current = shown?.querySelector<HTMLElement>('[aria-current]');
    if (shown && current) {
      shown.scrollLeft = current.offsetLeft - (shown.clientWidth - current.offsetWidth) / 2;
    }
  }, [pathname, section]);

  if (tabs.length === 0) {
    return null;
  }
  return (
    <nav className="sub-tabs" aria-label="하위 메뉴">
      <div className="page-in" ref={list}>
        {tabs.map((tab) => (
          <Link key={tab.to} to={tab.to} aria-current={currentOf(tab.to, pathname)}>
            {tab.to === NOTIFICATIONS_PATH ? <UnreadTab /> : tab.label}
          </Link>
        ))}
      </div>
    </nav>
  );
}
