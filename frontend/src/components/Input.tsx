import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';
import { fieldClass } from './styles';

type InputProps = Omit<ComponentPropsWithoutRef<'input'>, 'id' | 'className'> & {
  label: string;
  error?: string | null;
  className?: string;
};

export function Input({ label, error, className, ...rest }: InputProps) {
  return (
    <Field label={label} error={error} className={className}>
      {({ invalid, ...control }) => (
        <input {...rest} {...control} className={`${fieldClass(invalid)} h-12`} />
      )}
    </Field>
  );
}
