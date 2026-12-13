import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Button, buttonClass } from './Button';

describe('Button', () => {
  it('(ID 없음) Given Button, When size="lg"와 기본으로 렌더, Then 큰 버튼은 h-14, 기본은 h-10이고 둘 다 누름 축소와 reduced-motion 해제가 있다', () => {
    render(
      <>
        <Button size="lg">지원하기</Button>
        <Button>저장</Button>
      </>,
    );
    const large = screen.getByRole('button', { name: '지원하기' });
    const normal = screen.getByRole('button', { name: '저장' });

    expect(large).toHaveClass('h-14', 'active:scale-[0.98]', 'motion-reduce:active:scale-100');
    expect(normal).toHaveClass('h-10', 'active:scale-[0.98]', 'motion-reduce:active:scale-100');
    expect(large).not.toHaveClass('h-10');
  });

  it('(ID 없음) Given buttonClass, When primary lg 요청, Then Button과 같은 클래스 문자열이다', () => {
    render(<Button size="lg">지원하기</Button>);

    expect(buttonClass('primary', 'lg')).toContain('bg-accent');
    expect(buttonClass('primary', 'lg')).toContain('h-14');
    expect(screen.getByRole('button', { name: '지원하기' })).toHaveClass(
      ...buttonClass('primary', 'lg').split(' '),
    );
  });

  it.each(['primary', 'secondary', 'danger'] as const)(
    '(ID 없음) Given buttonClass, When %s 요청, Then 기본 outline을 끄고 ring만 보인다',
    (variant) => {
      expect(buttonClass(variant)).toContain('focus-visible:outline-none');
    },
  );
});
