import type { MouseEvent, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { LINK, SURFACE_PANEL } from './styles';

type EmptyStateProps = {
  message: string;
  link?: { to: string; label: string; onClick?: () => void };
  children?: ReactNode;
};

function opensInPlace(event: MouseEvent<HTMLAnchorElement>): boolean {
  return (
    !event.defaultPrevented &&
    event.button === 0 &&
    !event.metaKey &&
    !event.ctrlKey &&
    !event.shiftKey &&
    !event.altKey
  );
}

export function EmptyState({ message, link, children }: EmptyStateProps) {
  const onClick = link?.onClick;
  return (
    <div className={SURFACE_PANEL}>
      <p>{message}</p>
      {link && (
        <Link
          to={link.to}
          onClick={(event) => {
            if (onClick && opensInPlace(event)) {
              onClick();
            }
          }}
          className={`mt-4 inline-block ${LINK}`}
        >
          {link.label}
        </Link>
      )}
      {children}
    </div>
  );
}
