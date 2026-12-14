import { Link } from 'react-router-dom';
import type { Me } from '../../auth/AuthContext';

export type Tone = 'dark' | 'light';

const GUEST_MENU = [
  { to: '/jobs', label: '일자리 찾기' },
  { to: '/login', label: '로그인' },
  { to: '/signup', label: '가입' },
] as const;

const MY_PAGE = { to: '/my', label: '마이페이지' } as const;

function menuOf(member: Me | undefined) {
  if (member === undefined) {
    return GUEST_MENU;
  }
  return member.memberType === 'ADMIN'
    ? ([{ to: '/admin', label: '관리자' }, MY_PAGE] as const)
    : ([{ to: '/jobs', label: '일자리 찾기' }, MY_PAGE] as const);
}

const TONE_CLASS: Record<Tone, string> = {
  dark: 'bg-bg-brand-solid-pressed text-fg-on-brand-solid',
  light: 'bg-bg-layer-basement text-fg-brand shadow-[0_1px_0_rgb(64_79_29/0.14)]',
};

const FOCUS_CLASS: Record<Tone, string> = {
  dark: 'focus-visible:outline-[#d4de72]',
  light: 'focus-visible:outline-[var(--seed-color-bg-brand-solid)]',
};

const LEAF_CLASS: Record<Tone, string> = {
  dark: 'bg-[#d4de72]',
  light: 'bg-[#889e39]',
};

export function LandingTopBar({ tone, member }: { tone: Tone; member?: Me }) {
  return (
    <header
      className={`sticky top-0 z-30 flex h-14 items-center justify-between gap-4 px-4 transition-[color,background-color,box-shadow] duration-300 ease-[cubic-bezier(0.35,0,0.35,1)] motion-reduce:transition-none md:h-16 md:px-8 ${TONE_CLASS[tone]}`}
    >
      <Link
        to="/"
        className={`inline-flex items-center gap-2 rounded-lg text-xl font-bold focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 ${FOCUS_CLASS[tone]}`}
      >
        farmlink
        <i
          aria-hidden="true"
          className={`size-2.5 rounded-[999px_0_999px_0] ${LEAF_CLASS[tone]}`}
        />
      </Link>
      <nav aria-label="주 메뉴" className="flex gap-1">
        {menuOf(member).map((item) => (
          <Link
            key={item.to}
            to={item.to}
            className={`inline-flex h-10 items-center rounded-lg px-4 text-[15px] font-medium hover:bg-[rgb(128_128_128/0.14)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 ${FOCUS_CLASS[tone]}`}
          >
            {item.label}
          </Link>
        ))}
      </nav>
    </header>
  );
}
