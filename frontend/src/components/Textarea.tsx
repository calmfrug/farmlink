import { TextArea } from '@astryxdesign/core/TextArea';
import { useState, type ChangeEvent, type FocusEvent } from 'react';
import { fieldLabel } from './Field';

type TextareaProps = {
  label: string;
  name?: string;
  value?: string;
  defaultValue?: string;
  onChange?: (event: ChangeEvent<HTMLTextAreaElement>) => void;
  onBlur?: (event: FocusEvent<HTMLTextAreaElement>) => void;
  error?: string | null;
  hint?: string;
  className?: string;
  mark?: 'required' | 'optional';
  disabled?: boolean;
  readOnly?: boolean;
  placeholder?: string;
  rows?: number;
  maxLength?: number;
  'aria-describedby'?: string;
};

export function Textarea({
  label,
  name,
  error,
  hint,
  className,
  mark,
  value,
  defaultValue,
  onChange,
  onBlur,
  disabled,
  readOnly,
  placeholder,
  rows,
  maxLength,
  'aria-describedby': describedBy,
}: TextareaProps) {
  const [typed, setTyped] = useState(defaultValue ?? '');
  const invalid = error !== undefined && error !== null && error !== '';
  return (
    <TextArea
      label={fieldLabel(label, mark)}
      htmlName={name}
      value={value ?? typed}
      onChange={(next, event) => {
        setTyped(next);
        onChange?.(event);
      }}
      onBlur={onBlur}
      description={hint !== undefined && hint !== '' && !invalid ? hint : undefined}
      status={invalid ? { type: 'error', message: error } : undefined}
      containerClassName={className}
      isRequired={mark === 'required'}
      isDisabled={disabled}
      isReadOnly={readOnly}
      placeholder={placeholder}
      rows={rows}
      maxLength={maxLength}
      htmlMaxLength={maxLength}
      aria-describedby={describedBy}
    />
  );
}
