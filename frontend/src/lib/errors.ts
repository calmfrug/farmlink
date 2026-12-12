import type { FieldError } from '../api/client';

export type ErrorTrigger = 'query' | 'action' | 'form';

export type ErrorDisplay =
  'field' | 'form' | 'toast' | 'area' | 'forbidden' | 'notFound' | 'redirect';

export type ErrorView = {
  message: string;
  display: ErrorDisplay;
  fieldErrors: readonly FieldError[];
};

export function errorView(error: unknown, trigger: ErrorTrigger): ErrorView {
  void error;
  void trigger;
  return { message: '', display: 'toast', fieldErrors: [] };
}
