import type { RefObject } from 'react';

export function SkipLink({ main }: { main: RefObject<HTMLElement | null> }) {
  return (
    <a
      className="skip-link"
      href="#main"
      onClick={(event) => {
        event.preventDefault();
        main.current?.focus();
      }}
    >
      본문으로 건너뛰기
    </a>
  );
}
