import { Button } from '@astryxdesign/core/Button';
import { EmptyState as AstryxEmptyState } from '@astryxdesign/core/EmptyState';
import { HStack } from '@astryxdesign/core/HStack';
import type { MouseEvent } from 'react';

type EmptyLink = { to: string; label: string; onClick?: () => void };

type EmptyStateProps = {
  message: string;
  link?: EmptyLink;
  secondaryLink?: EmptyLink;
};

function opensInPlace(event: MouseEvent): boolean {
  return (
    !event.defaultPrevented &&
    event.button === 0 &&
    !event.metaKey &&
    !event.ctrlKey &&
    !event.shiftKey &&
    !event.altKey
  );
}

function EmptyAction({ link, variant }: { link: EmptyLink; variant: 'primary' | 'secondary' }) {
  return (
    <Button
      href={link.to}
      label={link.label}
      variant={variant}
      onClick={(event) => {
        if (link.onClick && opensInPlace(event)) {
          link.onClick();
        }
      }}
    />
  );
}

export function EmptyState({ message, link, secondaryLink }: EmptyStateProps) {
  return (
    <AstryxEmptyState
      title={message}
      headingLevel={2}
      actions={
        link === undefined ? undefined : (
          <HStack gap={2}>
            <EmptyAction link={link} variant="primary" />
            {secondaryLink && <EmptyAction link={secondaryLink} variant="secondary" />}
          </HStack>
        )
      }
    />
  );
}
