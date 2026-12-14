import { TextField } from '@seed-design/react';
import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';

type InputProps = Omit<ComponentPropsWithoutRef<'input'>, 'id' | 'className' | 'size'> & {
  label: string;
  error?: string | null;
  hint?: string;
  className?: string;
  size?: 'medium' | 'large';
  mark?: 'required' | 'optional';
  suffix?: string;
};

export function Input({
  label,
  error,
  hint,
  className,
  size = 'large',
  mark,
  suffix,
  'aria-describedby': describedBy,
  ...rest
}: InputProps) {
  return (
    <Field
      label={label}
      error={error}
      hint={hint}
      className={className}
      mark={mark}
      describedBy={describedBy}
    >
      {(control) => (
        <TextField.Root size={size} variant="outline">
          <TextField.Input
            {...rest}
            {...control}
            aria-describedby={
              suffix === undefined
                ? control['aria-describedby']
                : [control['aria-describedby'], `${control.id}-suffix`].filter(Boolean).join(' ')
            }
          />
          {suffix !== undefined && (
            <TextField.SuffixText id={`${control.id}-suffix`}>{suffix}</TextField.SuffixText>
          )}
        </TextField.Root>
      )}
    </Field>
  );
}
