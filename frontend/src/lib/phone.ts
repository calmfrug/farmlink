export const MAX_DIGITS = 11;

function domesticDigits(value: string): string {
  return value.replace(/\D/g, '').replace(/^820?/, '0');
}

function digitsOf(value: string): string {
  return domesticDigits(value).slice(0, MAX_DIGITS);
}

function hyphenate(digits: string): string {
  if (digits.length <= 3) {
    return digits;
  }
  if (digits.length <= 7) {
    return `${digits.slice(0, 3)}-${digits.slice(3)}`;
  }
  return `${digits.slice(0, 3)}-${digits.slice(3, 7)}-${digits.slice(7)}`;
}

export function formatPhone(value: string): string {
  return hyphenate(digitsOf(value));
}

export function digitsBefore(value: string, caret: number): number {
  return digitsOf(value.slice(0, caret)).length;
}

export function caretAfterDigits(formatted: string, count: number): number {
  if (count === 0) {
    return 0;
  }
  let seen = 0;
  for (let index = 0; index < formatted.length; index += 1) {
    if (formatted[index] !== '-') {
      seen += 1;
    }
    if (seen === count) {
      return index + 1;
    }
  }
  return formatted.length;
}

export function eraseDigitAfter(value: string, caret: number): { value: string; digits: number } {
  const digits = digitsOf(value);
  const count = digitsBefore(value, caret);
  return { value: hyphenate(digits.slice(0, count) + digits.slice(count + 1)), digits: count };
}

export function digitCount(value: string): number {
  return domesticDigits(value).length;
}

export function eraseDigitBefore(value: string, caret: number): { value: string; digits: number } {
  const digits = digitsOf(value);
  const count = digitsBefore(value, caret);
  return { value: hyphenate(digits.slice(0, count - 1) + digits.slice(count)), digits: count - 1 };
}
