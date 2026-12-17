import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AstryxProviders } from '../routes/AstryxProviders';
import { APPLICATION_STATUS, JOB_STATUS } from '../lib/labels';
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

  it('[UI-STATUS] Given 공고 완료와 근무완료 배지, When 렌더, Then 둘 다 neutral 점이다', () => {
    const { container } = render(
      <AstryxProviders>
        <Badge {...JOB_STATUS.COMPLETED} />
        <Badge {...APPLICATION_STATUS.COMPLETED} />
      </AstryxProviders>,
    );

    const variants = Array.from(container.querySelectorAll('[data-variant]')).map((dot) =>
      dot.getAttribute('data-variant'),
    );
    expect(variants).toEqual(['neutral', 'neutral']);
  });
});
