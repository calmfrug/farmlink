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
    ['SPROUT', '새싹'],
    ['NORMAL', '일반'],
    ['GOOD', '우수'],
    ['BEST', '최우수'],
    ['UNKNOWN', 'UNKNOWN'],
  ])('[GRD-10] Given 등급 %s, When 렌더, Then 글자 "%s"가 등급 칩 하나로 보인다', (code, label) => {
    renderToken(code);

    expect(screen.getByText(label)).toBeVisible();
    expect(screen.getByText(label)).toHaveClass('grade-token', { exact: true });
  });

  it('[GRD-10] Given 등급 코드가 null, When 렌더, Then 칩 없이 "-" 글자만 있다', () => {
    renderToken(null);

    expect(screen.getByText('-')).toBeVisible();
    expect(screen.getByText('-')).not.toHaveClass('grade-token');
  });
});
