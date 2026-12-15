import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AstryxProviders } from '../routes/AstryxProviders';
import { Badge } from './Badge';

describe('Badge', () => {
  it('(ID 없음) Given 상태 배지, When 렌더, Then 상태 글자는 한 번만 읽히고 점은 읽히지 않는다', () => {
    render(
      <AstryxProviders>
        <Badge label="모집중" tone="success" />
      </AstryxProviders>,
    );

    expect(screen.getByText('모집중')).toBeVisible();
    expect(screen.queryByRole('img', { name: '모집중' })).not.toBeInTheDocument();
  });
});
