import { DateInput } from '@astryxdesign/core/DateInput';
import { TextInput } from '@astryxdesign/core/TextInput';
import { TimeInput } from '@astryxdesign/core/TimeInput';
import type { HTMLAttributes } from 'react';
import { fieldLabel } from './Field';
import { isISODate } from './isoDate';

type TextInputProps = Parameters<typeof TextInput>[0];
type ISOTimeString = NonNullable<Parameters<typeof TimeInput>[0]['value']>;

type ValueChange = { target: { value: string } };

function isISOTime(value: string | undefined): value is ISOTimeString {
  return value !== undefined && /^\d{2}:\d{2}$/.test(value);
}

type InputProps = Pick<
  HTMLAttributes<HTMLInputElement>,
  'onBlur' | 'onFocus' | 'onKeyDown' | 'onSelect' | 'aria-describedby'
> & {
  label: string;
  type?: 'text' | 'password' | 'email' | 'search' | 'tel' | 'url' | 'date' | 'time';
  name?: string;
  value?: string;
  onChange?(this: void, event: ValueChange): void;
  error?: string | null;
  hint?: string;
  size?: 'medium' | 'large';
  mark?: 'required' | 'optional';
  suffix?: string;
  className?: string;
  disabled?: boolean;
  readOnly?: boolean;
  placeholder?: string;
  autoComplete?: string;
  inputMode?: TextInputProps['inputMode'];
  maxLength?: number;
  min?: string;
};

export function Input({
  label,
  type = 'text',
  error,
  hint,
  size = 'large',
  mark,
  suffix,
  className,
  name,
  value,
  disabled,
  readOnly,
  maxLength,
  min,
  onChange,
  ...rest
}: InputProps) {
  const invalid = error !== undefined && error !== null && error !== '';
  const hintShown = hint !== undefined && hint !== '' && !invalid;
  const description =
    [hintShown ? hint : undefined, suffix]
      .filter((part) => part !== undefined && part !== '')
      .join(' ') || undefined;
  const common = {
    label: fieldLabel(label, mark),
    size: size === 'large' ? ('lg' as const) : ('md' as const),
    isRequired: mark === 'required',
    isDisabled: disabled,
    description,
    status: invalid ? { type: 'error' as const, message: error } : undefined,
  };
  const named = { name };
  if (type === 'date') {
    return (
      <DateInput
        {...rest}
        {...common}
        {...named}
        containerClassName={className}
        value={isISODate(value) ? value : undefined}
        min={isISODate(min) ? min : undefined}
        onChange={(next) => onChange?.({ target: { value: next ?? '' } })}
      />
    );
  }
  if (type === 'time') {
    return (
      <TimeInput
        {...rest}
        {...common}
        {...named}
        containerClassName={className}
        value={isISOTime(value) ? value : undefined}
        min={isISOTime(min) ? min : undefined}
        onChange={(next) => onChange?.({ target: { value: next ?? '' } })}
      />
    );
  }
  return (
    <TextInput
      {...rest}
      {...common}
      ref={(element) => {
        if (element !== null && maxLength !== undefined) {
          element.maxLength = maxLength;
        }
      }}
      type={type}
      containerClassName={className}
      htmlName={name}
      value={value ?? ''}
      isReadOnly={readOnly}
      onChange={(_, event) => onChange?.(event)}
    />
  );
}
