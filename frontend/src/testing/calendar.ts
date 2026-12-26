import { screen } from '@testing-library/react';
import { formatDay } from '../lib/date';

export function dateButton(iso: string): HTMLElement {
  return screen.getByRole('button', { name: formatDay(iso) });
}

export function removeButton(iso: string): HTMLElement {
  return screen.getByRole('button', { name: `${formatDay(iso)} 빼기` });
}
