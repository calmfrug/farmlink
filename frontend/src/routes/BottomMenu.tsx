import { useMediaQuery } from '@astryxdesign/core/hooks';
import { CalendarDays, House, SquarePen, UserRound } from 'lucide-react';
import { Link, useLocation } from 'react-router-dom';
import { useAuth } from '../auth/useAuth';
import { currentOf, sectionOf, SECTIONS } from './menu';
import { NARROW_SCREEN } from './narrowScreen';

const ICON = { jobs: House, schedule: CalendarDays, posts: SquarePen, me: UserRound } as const;

export function BottomMenu() {
  const auth = useAuth();
  const isNarrow = useMediaQuery(NARROW_SCREEN);
  const { pathname, search } = useLocation();
  if (!isNarrow || auth.status !== 'member' || auth.me.memberType === 'ADMIN') {
    return null;
  }
  const section = sectionOf(pathname, search);
  return (
    <nav className="bottom-menu" aria-label="아래 메뉴">
      {SECTIONS.map((item) => {
        const Icon = ICON[item.key];
        return (
          <Link
            key={item.key}
            to={item.to}
            aria-current={
              section === item.key ? (currentOf(item.to, pathname) ?? 'true') : undefined
            }
          >
            <Icon size={24} aria-hidden="true" />
            {item.label}
          </Link>
        );
      })}
    </nav>
  );
}
