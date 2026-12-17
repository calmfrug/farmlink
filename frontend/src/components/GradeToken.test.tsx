import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AstryxProviders } from '../routes/AstryxProviders';
import { GradeToken } from './GradeToken';

function renderToken(code: string | null | undefined) {
  return render(
    <AstryxProviders>
      <GradeToken code={code} />
    </AstryxProviders>,
  );
}

describe('GradeToken', () => {
  it.each([
    ['SPROUT', '새싹', 'default'],
    ['NORMAL', '일반', 'default'],
    ['GOOD', '우수', 'green'],
    ['BEST', '최우수', 'yellow'],
  ])(
    '[GRD-10] Given 등급 %s, When 렌더, Then Token 라벨 "%s", 색 %s, size sm이다',
    (code, label, color) => {
      const { container } = renderToken(code);

      expect(screen.getByText(label)).toBeVisible();
      const token = container.querySelector('[data-color]');
      expect(token).toHaveAttribute('data-color', color);
      expect(token).toHaveAttribute('data-size', 'sm');
    },
  );

  it('[GRD-10] Given 등급 코드가 null, When 렌더, Then "-" 글자와 기본색 Token이다', () => {
    const { container } = renderToken(null);

    expect(screen.getByText('-')).toBeVisible();
    expect(container.querySelector('[data-color]')).toHaveAttribute('data-color', 'default');
  });

  it('[GRD-10] Given 모르는 등급 코드, When 렌더, Then 코드 글자 그대로와 기본색 Token이다', () => {
    const { container } = renderToken('UNKNOWN');

    expect(screen.getByText('UNKNOWN')).toBeVisible();
    expect(container.querySelector('[data-color]')).toHaveAttribute('data-color', 'default');
  });
});
