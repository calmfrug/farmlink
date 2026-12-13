import type { MouseEvent, ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { ResultSection } from '../../seed-design/ui/result-section';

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
    <div className="rounded-2xl bg-bg-layer-default py-6">
      <ResultSection
        size="medium"
        title={message}
        titleAs="h2"
        primaryActionProps={
          link && {
            asChild: true,
            children: (
              <Link
                to={link.to}
                onClick={(event) => {
                  if (onClick && opensInPlace(event)) {
                    onClick();
                  }
                }}
              >
                {link.label}
              </Link>
            ),
          }
        }
      />
      {children}
    </div>
  );
}
