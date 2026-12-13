import {
  useLayoutEffect,
  useRef,
  type ChangeEvent,
  type ComponentPropsWithoutRef,
  type KeyboardEvent,
  type SyntheticEvent,
} from 'react';
import {
  caretAfterDigits,
  digitCount,
  digitsBefore,
  eraseDigitAfter,
  eraseDigitBefore,
  formatPhone,
  MAX_DIGITS,
} from '../lib/phone';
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
  const before = useRef({ start: 0 });

  useLayoutEffect(() => {
    if (pending.current !== null && input.current !== null) {
      const caret = caretAfterDigits(value, pending.current);
      input.current.setSelectionRange(caret, caret);
    }
    pending.current = null;
  });

  function change(event: ChangeEvent<HTMLInputElement>) {
    const target = event.target;
    input.current = target;
    const raw = target.value;
    const overflow = digitCount(value) === MAX_DIGITS && digitCount(raw) > MAX_DIGITS;
    const formatted = overflow ? value : formatPhone(raw);
    if (formatted === value) {
      pending.current = null;
      target.value = value;
      target.setSelectionRange(before.current.start, before.current.start);
      return;
    }
    pending.current = digitsBefore(raw, target.selectionStart ?? raw.length);
    onValueChange(formatted);
  }

  function keyDown(event: KeyboardEvent<HTMLInputElement>) {
    onKeyDown?.(event);
    const target = event.currentTarget;
    const caret = target.selectionStart ?? 0;
    if (caret !== target.selectionEnd) {
      return;
    }
    const erased =
      event.key === 'Backspace' && value[caret - 1] === '-'
        ? eraseDigitBefore(value, caret)
        : event.key === 'Delete' && value[caret] === '-'
          ? eraseDigitAfter(value, caret)
          : null;
    if (erased !== null) {
      event.preventDefault();
      input.current = target;
      pending.current = erased.digits;
      onValueChange(erased.value);
    }
  }

  function select(event: SyntheticEvent<HTMLInputElement>) {
    before.current = {
      start: event.currentTarget.selectionStart ?? 0,
    };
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
      onSelect={select}
    />
  );
}
