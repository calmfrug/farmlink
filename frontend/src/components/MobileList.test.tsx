import { render, screen, within } from '@testing-library/react';
import type { ReactNode } from 'react';
import { describe, expect, it } from 'vitest';
import { AstryxProviders } from '../routes/AstryxProviders';
import { Button } from './Button';
import { MobileList, MobileListItem } from './MobileList';

function renderItem(node: ReactNode) {
  render(
    <AstryxProviders>
      <MobileList label="목록">{node}</MobileList>
    </AstryxProviders>,
  );
  return screen.getByRole('list', { name: '목록' });
}

describe('MobileList', () => {
  it('(ID 없음) Given 빈 details와 actions, When 항목을 그림, Then 빈 줄과 버튼이 없다', () => {
    const list = renderItem(
      <MobileListItem title="제목" amount="10,000원" details={[null, undefined]} actions={[]} />,
    );
    const item = within(list).getByRole('listitem');

    expect(item).toHaveTextContent('제목');
    expect(item).toHaveTextContent('10,000원');
    expect(within(item).queryByRole('button')).not.toBeInTheDocument();
    expect(item.textContent).toBe('제목10,000원');
  });

  it('(ID 없음) Given 보조 글자와 처리 버튼, When 항목을 그림, Then 값 사이에 쉼표 없이 보이고 버튼이 보인다', () => {
    const list = renderItem(
      <MobileListItem
        title="제목"
        status="상태"
        amount="10,000원"
        details={['첫째', null, '둘째']}
        actions={[<Button key="a">처리</Button>]}
      />,
    );
    const item = within(list).getByRole('listitem');

    expect(item).toHaveTextContent('첫째');
    expect(item).toHaveTextContent('둘째');
    expect(item.textContent).not.toContain('첫째, 둘째');
    expect(within(item).getByRole('button', { name: '처리' })).toBeVisible();
  });
});
