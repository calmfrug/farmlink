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

  it('(ID 없음) Given hint가 있고 오류 없음, When 렌더, Then 안내 문구가 aria-describedby로 연결된다', () => {
    render(<Input label="비밀번호" hint="8~64자로 입력하세요." />);

    expect(screen.getByLabelText('비밀번호')).toHaveAccessibleDescription('8~64자로 입력하세요.');
  });

  it('(ID 없음) Given hint가 있고 오류가 있음, When 렌더, Then 안내 문구는 감추고 오류 문구만 연결된다', () => {
    render(<Input label="비밀번호" hint="8~64자로 입력하세요." error="형식이 맞지 않습니다." />);

    expect(screen.queryByText('8~64자로 입력하세요.')).not.toBeInTheDocument();
    expect(screen.getByLabelText('비밀번호')).toHaveAccessibleDescription('형식이 맞지 않습니다.');
  });

  it('(ID 없음) Given hint가 빈 문자열, When 렌더, Then 안내 문구 요소와 aria-describedby가 없다', () => {
    render(<Input label="비밀번호" hint="" />);

    expect(screen.getByLabelText('비밀번호')).not.toHaveAttribute('aria-describedby');
    expect(document.querySelector('p')).toBeNull();
  });
});
