import { useHotkeys, useMediaQuery } from '@astryxdesign/core/hooks';
import { Kbd } from '@astryxdesign/core/Kbd';
import { Menu, Search, X } from 'lucide-react';
import { useRef, useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { usePendingCounts, type PendingCounts } from '../api/hooks/useAdminPending';
import type { Me } from '../auth/AuthContext';
import { OfflineNotice } from '../components/OfflineNotice';
import { SiteFooter } from '../components/SiteFooter';
import { ADMIN_MENU, adminCurrentOf, pendingOf } from './adminMenu';
import { NARROW_SCREEN } from './narrowScreen';
import { ScreenJump } from './ScreenJump';
import { SkipLink } from './SkipLink';
import { NameMenu } from './TopBar';

const JUMP_KEYS = 'mod+k';

function AdminNav({ counts, onMove }: { counts: PendingCounts | undefined; onMove: () => void }) {
  const { pathname } = useLocation();
  return (
    <nav className="admin-menu" aria-label="관리자 메뉴">
      {ADMIN_MENU.map(({ title, items }) => (
        <section key={title} aria-label={title}>
          <p>{title}</p>
          {items.map((item) => {
            const count = pendingOf(item, counts);
            return (
              <Link
                key={item.to}
                to={item.to}
                onClick={onMove}
                aria-current={adminCurrentOf(item.to, pathname)}
                aria-label={count > 0 ? `${item.label}, 처리할 일 ${count}건` : undefined}
              >
                {item.label}
                {count > 0 && <b>{count}</b>}
              </Link>
            );
          })}
        </section>
      ))}
    </nav>
  );
}

function Account({ me }: { me: Me }) {
  return (
    <nav className="admin-account" aria-label="주 메뉴">
      <NameMenu me={me} />
    </nav>
  );
}

export function AdminFrame({ me, children }: { me: Me | null; children: ReactNode }) {
  const main = useRef<HTMLElement>(null);
  const toggle = useRef<HTMLButtonElement>(null);
  const narrow = useMediaQuery(NARROW_SCREEN);
  const { key } = useLocation();
  const [openedAt, setOpenedAt] = useState<string | null>(null);
  const [jumping, setJumping] = useState(false);
  const counts = usePendingCounts(me !== null).data;
  const open = narrow && openedAt === key;
  const close = () => setOpenedAt(null);

  useHotkeys([
    {
      keys: JUMP_KEYS,
      allowInInputs: true,
      onPress: () => {
        if (me !== null && document.querySelector('dialog[open]') === null) {
          setJumping(true);
        }
      },
    },
  ]);

  return (
    <div className="admin-frame">
      <SkipLink main={main} />
      <header
        className="admin-side"
        onKeyDown={(event) => {
          if (event.key === 'Escape' && open) {
            close();
            toggle.current?.focus();
          }
        }}
        onBlur={({ currentTarget, relatedTarget }) => {
          if (relatedTarget !== null && !currentTarget.contains(relatedTarget)) {
            close();
          }
        }}
      >
        <div className="admin-bar">
          <Link className="logo" to="/admin">
            farmlink <small>관리자</small>
          </Link>
          {narrow && me !== null && <Account me={me} />}
          {narrow && me !== null && (
            <button
              ref={toggle}
              type="button"
              aria-label="메뉴"
              aria-expanded={open}
              onClick={() => setOpenedAt(open ? null : key)}
            >
              {open ? <X size={24} aria-hidden="true" /> : <Menu size={24} aria-hidden="true" />}
            </button>
          )}
        </div>
        {me !== null && (!narrow || open) && <AdminNav counts={counts} onMove={close} />}
        {!narrow && me !== null && (
          <div className="admin-side-end">
            <button
              type="button"
              className="jump-button"
              aria-label="화면 이동"
              aria-keyshortcuts="Meta+K Control+K"
              onClick={() => setJumping(true)}
            >
              <Search size={17} aria-hidden="true" />
              화면 이동
              <Kbd keys={JUMP_KEYS} />
            </button>
            <Account me={me} />
          </div>
        )}
      </header>
      <div className="admin-content">
        <OfflineNotice />
        <main ref={main} id="main" role="main" tabIndex={0} className="site-main">
          <div className="admin-body">
            <div>{children}</div>
            <SiteFooter />
          </div>
        </main>
      </div>
      <ScreenJump isOpen={jumping} counts={counts} onOpenChange={setJumping} />
    </div>
  );
}
