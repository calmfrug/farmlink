import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Input } from './Input';

describe('Input', () => {
  it('(ID 없음) Given Input에 오류, When 렌더, Then aria-invalid="true"이고 오류 문구가 aria-describedby로 연결된다', () => {
    render(<Input label="제목" error="제목은 2~100자로 입력하세요." />);
    const input = screen.getByLabelText('제목');

    expect(input).toHaveAttribute('aria-invalid', 'true');
    expect(input).toHaveAccessibleDescription('제목은 2~100자로 입력하세요.');
  });

  it('(ID 없음) Given 오류 없는 Input, When 렌더, Then aria-invalid가 없고 라벨로 찾을 수 있다', () => {
    render(<Input label="이메일" />);

    expect(screen.getByLabelText('이메일')).not.toHaveAttribute('aria-invalid');
  });
});
