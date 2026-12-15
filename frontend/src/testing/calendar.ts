import { screen } from '@testing-library/react';

export function dateButton(iso: string): HTMLElement {
  const [year = 0, month = 1, date = 1] = iso.split('-').map(Number);
  const weekday = new Intl.DateTimeFormat('ko-KR', { weekday: 'long' }).format(
    new Date(year, month - 1, date),
  );
  return screen.getByRole('button', {
    name: new RegExp(`^${year}년 ${month}월 ${date}일 ${weekday}(, 선택됨)?$`),
  });
}
