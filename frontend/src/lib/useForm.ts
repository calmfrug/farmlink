import { useState } from 'react';
import type { FieldError } from '../api/client';
import { validate, type FieldErrors, type Rules } from './validation';

export type Form<T> = {
  values: T;
  errors: FieldErrors<T>;
  change: <K extends keyof T>(key: K, value: T[K]) => void;
  blur: (key: keyof T) => void;
  validateAll: (element: HTMLFormElement) => boolean;
  showServerErrors: (fieldErrors: readonly FieldError[], element: HTMLFormElement) => boolean;
};

function isFieldOf<T extends object>(values: T, field: string): field is Extract<keyof T, string> {
  return Object.hasOwn(values, field);
}

function focusFirstInvalid<T>(element: HTMLFormElement, errors: FieldErrors<T>): void {
  const invalid = new Set(
    Object.entries(errors)
      .filter(([, message]) => message !== undefined)
      .map(([field]) => field),
  );
  for (const control of element.elements) {
    if (
      (control instanceof HTMLInputElement || control instanceof HTMLSelectElement) &&
      invalid.has(control.name)
    ) {
      control.focus();
      return;
    }
  }
}

export function useForm<T extends object>(initial: T, rules: Rules<T>): Form<T> {
  const [values, setValues] = useState(initial);
  const [errors, setErrors] = useState<FieldErrors<T>>({});

  function check<K extends keyof T>(key: K, value: T[K]): string | undefined {
    for (const rule of rules[key] ?? []) {
      const message = rule(value);
      if (message !== null) {
        return message;
      }
    }
    return undefined;
  }

  function change<K extends keyof T>(key: K, value: T[K]): void {
    setValues((current) => ({ ...current, [key]: value }));
    if (errors[key] !== undefined) {
      setErrors((current) => ({ ...current, [key]: check(key, value) }));
    }
  }

  function blur(key: keyof T): void {
    setErrors((current) => ({ ...current, [key]: check(key, values[key]) }));
  }

  function validateAll(element: HTMLFormElement): boolean {
    const next = validate(values, rules);
    setErrors(next);
    focusFirstInvalid(element, next);
    return Object.keys(next).length === 0;
  }

  function showServerErrors(fieldErrors: readonly FieldError[], element: HTMLFormElement): boolean {
    const next: FieldErrors<T> = {};
    let allShown = fieldErrors.length > 0;
    for (const fieldError of fieldErrors) {
      if (isFieldOf(values, fieldError.field)) {
        next[fieldError.field] = fieldError.message;
      } else {
        allShown = false;
      }
    }
    setErrors(next);
    focusFirstInvalid(element, next);
    return allShown;
  }

  return { values, errors, change, blur, validateAll, showServerErrors };
}
