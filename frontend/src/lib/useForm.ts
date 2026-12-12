import { useState } from 'react';
import type { FieldError } from '../api/client';
import { useToast } from '../components/Toast';
import { errorView } from './errors';
import { validate, type FieldErrors, type Rules } from './validation';

export type Form<T> = {
  values: T;
  errors: FieldErrors<T>;
  formError: string | null;
  change: <K extends keyof T>(key: K, value: T[K]) => void;
  blur: (key: keyof T) => void;
  validateForSubmit: (element: HTMLFormElement) => boolean;
  showError: (error: unknown, element: HTMLFormElement) => void;
  showFormError: (message: string) => void;
  reset: () => void;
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
  const toast = useToast();
  const [values, setValues] = useState(initial);
  const [errors, setErrors] = useState<FieldErrors<T>>({});
  const [formError, setFormError] = useState<string | null>(null);

  function check<K extends keyof T>(key: K, value: T[K], all: T): string | undefined {
    for (const rule of rules[key] ?? []) {
      const message = rule(value, all);
      if (message !== null) {
        return message;
      }
    }
    return undefined;
  }

  function change<K extends keyof T>(key: K, value: T[K]): void {
    setValues((current) => ({ ...current, [key]: value }));
    if (errors[key] !== undefined) {
      setErrors((current) => ({
        ...current,
        [key]: check(key, value, { ...values, [key]: value }),
      }));
    }
  }

  function blur(key: keyof T): void {
    setErrors((current) => ({ ...current, [key]: check(key, values[key], values) }));
  }

  function validateForSubmit(element: HTMLFormElement): boolean {
    const next = validate(values, rules);
    setErrors(next);
    setFormError(null);
    focusFirstInvalid(element, next);
    return Object.keys(next).length === 0;
  }

  function showFieldErrors(fieldErrors: readonly FieldError[], element: HTMLFormElement): boolean {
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

  function showError(error: unknown, element: HTMLFormElement): void {
    const view = errorView(error, 'form');
    switch (view.display) {
      case 'field':
        if (!showFieldErrors(view.fieldErrors, element)) {
          setFormError(view.message);
        }
        return;
      case 'form':
        setFormError(view.message);
        return;
      case 'toast':
      case 'area':
      case 'forbidden':
      case 'notFound':
      case 'redirect':
        toast.show(view.message, 'error');
    }
  }

  function reset(): void {
    setValues(initial);
    setErrors({});
    setFormError(null);
  }

  return {
    values,
    errors,
    formError,
    change,
    blur,
    validateForSubmit,
    showError,
    showFormError: setFormError,
    reset,
  };
}
