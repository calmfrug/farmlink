import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';
import { fieldClass } from './styles';

type InputProps = Omit<ComponentPropsWithoutRef<'input'>, 'id' | 'className'> & {
  label: string;
  error?: string | null;
  className?: string;
};

export function Input({
  label,
  error,
  className,
  'aria-describedby': describedBy,
  ...rest
}: InputProps) {
  return (
    <Field label={label} error={error} className={className} describedBy={describedBy}>
      {({ invalid, ...control }) => (
        <input {...rest} {...control} className={`${fieldClass(invalid)} h-12`} />
      )}
    </Field>
  );
}
