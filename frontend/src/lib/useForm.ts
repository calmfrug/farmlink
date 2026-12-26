import { useEffect, useState } from 'react';
import type { FieldError } from '../api/client';
import { useToast } from '../components/Toast';
import { trackOpenForm } from './draft';
import { errorView } from './errors';
import type { FormDraft } from './useDraft';
import { required, validate, type FieldErrors, type Rules } from './validation';

export type Dependents<T> = { [K in keyof T]?: readonly (keyof T)[] };

export type Form<T> = {
  values: T;
  errors: FieldErrors<T>;
  formError: string | null;
  restored: boolean;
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

function changedValues<T extends object>(values: T, initial: T): Partial<T> {
  const changed: Partial<T> = {};
  for (const key in values) {
    if (JSON.stringify(values[key]) !== JSON.stringify(initial[key])) {
      changed[key] = values[key];
    }
  }
  return changed;
}

function fits<V>(value: unknown, initial: V): value is V {
  if (initial === null) {
    return typeof value === 'number';
  }
  return typeof value === typeof initial && Array.isArray(value) === Array.isArray(initial);
}

function withDraft<T extends object>(initial: T, draft: FormDraft | null): T {
  const start = { ...initial };
  for (const key in initial) {
    const saved = draft?.values[key];
    if (saved !== undefined && fits(saved, initial[key])) {
      start[key] = saved;
    }
  }
  return start;
}

function focusFirstInvalid<T>(element: HTMLFormElement, errors: FieldErrors<T>): void {
  const invalid = new Set(
    Object.entries(errors)
      .filter(([, message]) => message !== undefined)
      .map(([field]) => field),
  );
  for (const control of element.elements) {
    if (
      (control instanceof HTMLInputElement ||
        control instanceof HTMLButtonElement ||
        control instanceof HTMLSelectElement ||
        control instanceof HTMLTextAreaElement ||
        control instanceof HTMLFieldSetElement) &&
      invalid.has(control.name)
    ) {
      control.focus();
      return;
    }
  }
}

export function useForm<T extends object>(
  initial: T,
  rules: Rules<T>,
  dependents: Dependents<T> = {},
  draft: FormDraft | null = null,
): Form<T> {
  const toast = useToast();
  const [values, setValues] = useState(() => withDraft(initial, draft));
  const [restored] = useState(() => Object.keys(changedValues(values, initial)).length > 0);
  const [errors, setErrors] = useState<FieldErrors<T>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [serverFocus, setServerFocus] = useState<{
    element: HTMLFormElement;
    errors: FieldErrors<T>;
  } | null>(null);

  useEffect(() => {
    const changed = changedValues(values, initial);
    if (draft === null || draft.memberId === null || Object.keys(changed).length === 0) {
      return;
    }
    const { name, memberId, requestKey } = draft;
    return trackOpenForm(name, { memberId, requestKey, values: changed });
  }, [draft, values, initial]);

  useEffect(() => {
    if (serverFocus !== null) {
      focusFirstInvalid(serverFocus.element, serverFocus.errors);
    }
  }, [serverFocus]);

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
    const next = { ...values, [key]: value };
    setValues((current) => ({ ...current, [key]: value }));
    const rechecked: FieldErrors<T> = {};
    if (errors[key] !== undefined) {
      rechecked[key] = check(key, value, next);
    }
    for (const dependent of dependents[key] ?? []) {
      if (errors[dependent] !== undefined || required(next[dependent]) === null) {
        rechecked[dependent] = check(dependent, next[dependent], next);
      }
    }
    if (Object.keys(rechecked).length > 0) {
      setErrors((current) => ({ ...current, ...rechecked }));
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
    setServerFocus({ element, errors: next });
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
    restored,
    change,
    blur,
    validateForSubmit,
    showError,
    showFormError: setFormError,
    reset,
  };
}
