import {
  useLayoutEffect,
  useRef,
  type ChangeEvent,
  type ComponentPropsWithoutRef,
  type KeyboardEvent,
} from 'react';
import { caretAfterDigits, digitsBefore, eraseDigitBefore, formatPhone } from '../lib/phone';
import { Input } from './Input';

type PhoneFieldProps = Omit<
  ComponentPropsWithoutRef<typeof Input>,
  'value' | 'onChange' | 'type' | 'inputMode' | 'autoComplete' | 'placeholder'
> & {
  value: string;
  onValueChange: (value: string) => void;
};

export function PhoneField({ value, onValueChange, onKeyDown, ...rest }: PhoneFieldProps) {
  const input = useRef<HTMLInputElement | null>(null);
  const pending = useRef<number | null>(null);

  useLayoutEffect(() => {
    if (pending.current !== null && input.current !== null) {
      const caret = caretAfterDigits(value, pending.current);
      input.current.setSelectionRange(caret, caret);
    }
    pending.current = null;
  });

  function change(event: ChangeEvent<HTMLInputElement>) {
    input.current = event.target;
    const raw = event.target.value;
    const formatted = formatPhone(raw);
    pending.current =
      formatted === value ? null : digitsBefore(raw, event.target.selectionStart ?? raw.length);
    onValueChange(formatted);
  }

  function keyDown(event: KeyboardEvent<HTMLInputElement>) {
    onKeyDown?.(event);
    const target = event.currentTarget;
    const caret = target.selectionStart ?? 0;
    if (event.key === 'Backspace' && caret === target.selectionEnd && value[caret - 1] === '-') {
      event.preventDefault();
      input.current = target;
      const erased = eraseDigitBefore(value, caret);
      pending.current = erased.digits;
      onValueChange(erased.value);
    }
  }

  return (
    <Input
      {...rest}
      type="tel"
      inputMode="numeric"
      autoComplete="tel"
      placeholder="010-0000-0000"
      value={value}
      onChange={change}
      onKeyDown={keyDown}
    />
  );
}
