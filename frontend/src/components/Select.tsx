import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';
import { fieldClass } from './styles';

type SelectProps = Omit<ComponentPropsWithoutRef<'select'>, 'id' | 'className'> & {
  label: string;
  error?: string | null;
  className?: string;
};

export function Select({
  label,
  error,
  className,
  'aria-describedby': describedBy,
  ...rest
}: SelectProps) {
  return (
    <Field label={label} error={error} className={className} describedBy={describedBy}>
      {({ invalid, ...control }) => (
        <select {...rest} {...control} className={`${fieldClass(invalid)} h-12 pr-10`} />
      )}
    </Field>
  );
}
