import { expect } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import type { UserEvent } from '@testing-library/user-event';

export async function toggleOption(user: UserEvent, label: string, option: string): Promise<void> {
  const combobox = await screen.findByRole('combobox', { name: new RegExp(`^${label}`) });
  await waitFor(async () => {
    if (screen.queryByRole('option', { name: option }) === null) {
      await user.click(combobox);
    }
    expect(screen.getByRole('option', { name: option })).toBeInTheDocument();
  });
  await user.click(screen.getByRole('option', { name: option }));
}
