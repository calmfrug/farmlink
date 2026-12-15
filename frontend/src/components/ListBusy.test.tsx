import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { ListBusy } from './ListBusy';

describe('ListBusy', () => {
  it('(ID 없음) Given 같은 목록을 다시 받는 중, When 렌더, Then aria-busy와 불러오는 중 문구가 목록 위에 보인다', () => {
    render(
      <ListBusy busy>
        <ul aria-label="목록">
          <li>행</li>
        </ul>
      </ListBusy>,
    );

    const message = screen.getByText('불러오는 중이에요.');
    const list = screen.getByRole('list', { name: '목록' });
    expect(list.closest('[aria-busy="true"]')).not.toBeNull();
    expect(message.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('(ID 없음) Given 받기가 끝남, When 렌더, Then 문구와 aria-busy가 없다', () => {
    render(
      <ListBusy busy={false}>
        <p>행</p>
      </ListBusy>,
    );

    expect(screen.queryByText('불러오는 중이에요.')).not.toBeInTheDocument();
    expect(document.querySelector('[aria-busy="true"]')).toBeNull();
  });
});
