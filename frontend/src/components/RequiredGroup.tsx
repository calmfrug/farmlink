import { Field } from '@astryxdesign/core/Field';
import { VStack } from '@astryxdesign/core/Stack';
import { useId, type ReactNode } from 'react';

export function RequiredGroup({
  label,
  className,
  children,
}: {
  label: string;
  className?: string;
  children: ReactNode;
}) {
  const id = useId();
  const labelId = `${id}-label`;
  return (
    <Field
      label={label}
      inputID={id}
      labelID={labelId}
      isGroupLabel
      isRequired
      className={className}
    >
      <VStack gap={2} role="group" aria-labelledby={labelId}>
        {children}
      </VStack>
    </Field>
  );
}
