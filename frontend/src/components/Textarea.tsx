import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';
import { fieldClass } from './styles';

type TextareaProps = Omit<ComponentPropsWithoutRef<'textarea'>, 'id' | 'className'> & {
  label: string;
  error?: string | null;
  className?: string;
};

export function Textarea({
  label,
  error,
  className,
  'aria-describedby': describedBy,
  ...rest
}: TextareaProps) {
  return (
    <Field label={label} error={error} className={className} describedBy={describedBy}>
      {({ invalid, ...control }) => (
        <textarea
          {...rest}
          {...control}
          className={`${fieldClass(invalid)} min-h-32 resize-y py-3`}
        />
      )}
    </Field>
  );
}
