import { screen, waitFor } from '@testing-library/react';
import { expect } from 'vitest';
import type { UserEvent } from '@testing-library/user-event';

export async function pickOption(user: UserEvent, label: string, option: string): Promise<void> {
  const combobox = await screen.findByRole('combobox', { name: label });
  await waitFor(async () => {
    if (screen.queryByRole('option', { name: option }) === null) {
      await user.click(combobox);
    }
    expect(screen.getByRole('option', { name: option })).toBeInTheDocument();
  });
  await user.click(screen.getByRole('option', { name: option }));
}

export function queryAlert(): HTMLElement | null {
  return (
    screen
      .queryAllByRole('alert')
      .find((alert) => !alert.hasAttribute('data-astryx-live-region')) ?? null
  );
}
