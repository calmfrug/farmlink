import type { MouseEvent } from 'react';
import { Link } from 'react-router-dom';
import { ResultSection } from '../../seed-design/ui/result-section';

type EmptyLink = { to: string; label: string; onClick?: () => void };

type EmptyStateProps = {
  message: string;
  link?: EmptyLink;
  secondaryLink?: EmptyLink;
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

function actionOf(link: EmptyLink) {
  return {
    asChild: true,
    children: (
      <Link
        to={link.to}
        onClick={(event) => {
          if (link.onClick && opensInPlace(event)) {
            link.onClick();
          }
        }}
      >
        {link.label}
      </Link>
    ),
  } as const;
}

export function EmptyState({ message, link, secondaryLink }: EmptyStateProps) {
  return (
    <div className="rounded-2xl bg-bg-layer-default py-6">
      <ResultSection
        size="medium"
        title={message}
        titleAs="h2"
        primaryActionProps={link && actionOf(link)}
        secondaryActionProps={secondaryLink && actionOf(secondaryLink)}
      />
    </div>
  );
}
