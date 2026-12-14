import { Fieldset } from '@seed-design/react';
import type { ReactNode } from 'react';

export function RequiredGroup({
  label,
  className,
  children,
}: {
  label: string;
  className?: string;
  children: ReactNode;
}) {
  return (
    <Fieldset.Root className={className}>
      <Fieldset.Header className="px-0">
        <Fieldset.Label>
          {label}
          <Fieldset.RequiredIndicator />
        </Fieldset.Label>
      </Fieldset.Header>
      {children}
    </Fieldset.Root>
  );
}
