import { screen } from '@testing-library/react';
import type userEvent from '@testing-library/user-event';

type User = ReturnType<typeof userEvent.setup>;

export async function openOptions(user: User, combobox: HTMLElement): Promise<string[]> {
  await user.click(combobox);
  const options = await screen.findAllByRole('option');
  return options.map((option) => option.textContent ?? '');
}

export async function choose(user: User, combobox: HTMLElement, option: string): Promise<void> {
  await user.click(combobox);
  await user.click(await screen.findByRole('option', { name: option }));
}
