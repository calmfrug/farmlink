import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import App from './App';

describe('App', () => {
  it('Given 앱, When App을 렌더하면, Then 제목 heading이 보인다', () => {
    render(<App />);

    expect(screen.getByRole('heading', { level: 1, name: 'farmlink' })).toBeVisible();
  });
});
