import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { toggleOption } from '../testing/multiSelect';
import { MultiChips } from './FilterChips';

const options = [
  { code: 'A', codeName: '사과' },
  { code: 'B', codeName: '배' },
  { code: 'C', codeName: '포도' },
];

describe('MultiChips', () => {
  it('(ID 없음) Given 다중 선택, When 옵션을 고름, Then 옵션 순서대로 선택 목록을 알린다', async () => {
    const onChange = vi.fn();
    render(<MultiChips label="품목" options={options} selected={['C']} onChange={onChange} />);

    await toggleOption(userEvent.setup(), '품목', '사과');

    expect(onChange).toHaveBeenCalledWith(['A', 'C']);
  });

  it('(ID 없음) Given 선택 2개, When 렌더, Then 선택 수가 트리거에 보인다', () => {
    render(<MultiChips label="지역" options={options} selected={['A', 'B']} onChange={() => {}} />);

    expect(screen.getByRole('combobox', { name: /^지역/ })).toHaveTextContent('지역 2');
  });
});
