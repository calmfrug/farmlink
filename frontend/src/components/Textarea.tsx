import { TextField } from '@seed-design/react';
import { useState, type ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';

type TextareaProps = Omit<ComponentPropsWithoutRef<'textarea'>, 'id' | 'className'> & {
  label: string;
  error?: string | null;
  hint?: string;
  className?: string;
  mark?: 'required' | 'optional';
};

export function Textarea({
  label,
  error,
  hint,
  className,
  mark,
  value,
  defaultValue,
  onChange,
  'aria-describedby': describedBy,
  ...rest
}: TextareaProps) {
  const [typed, setTyped] = useState(String(defaultValue ?? ''));
  const current = value === undefined ? typed : String(value);
  return (
    <Field
      label={label}
      error={error}
      hint={hint}
      className={className}
      mark={mark}
      describedBy={describedBy}
      count={
        rest.maxLength === undefined ? undefined : { current: current.length, max: rest.maxLength }
      }
    >
      {(control) => (
        <TextField.Root size="large" variant="outline">
          <TextField.Textarea
            {...rest}
            {...control}
            value={value}
            defaultValue={defaultValue}
            onChange={(event) => {
              setTyped(event.target.value);
              onChange?.(event);
            }}
          />
        </TextField.Root>
      )}
    </Field>
  );
}
