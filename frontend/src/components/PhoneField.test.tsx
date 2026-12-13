import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { PhoneField } from './PhoneField';

function Harness({ initial = '' }: { initial?: string }) {
  const [value, setValue] = useState(initial);
  return <PhoneField label="연락처" value={value} onValueChange={setValue} />;
}

describe('PhoneField', () => {
  it('(ID 없음) Given 연락처 입력, When 01012345678을 차례로 침, Then 값이 010-1234-5678이고 커서가 끝에 있다', async () => {
    render(<Harness />);
    const input = screen.getByLabelText<HTMLInputElement>('연락처');
    await userEvent.type(input, '01012345678');

    expect(input).toHaveValue('010-1234-5678');
    expect(input.selectionStart).toBe(13);
    expect(input.selectionEnd).toBe(13);
  });

  it('(ID 없음) Given 연락처 입력, When 010 1234 5678을 붙여넣음, Then 값이 010-1234-5678이다', async () => {
    render(<Harness />);
    const input = screen.getByLabelText('연락처');
    await userEvent.click(input);
    await userEvent.paste('010 1234 5678');

    expect(input).toHaveValue('010-1234-5678');
  });

  it('(ID 없음) Given 값 010-1234-5678과 둘째 하이픈 바로 뒤 커서, When 지우기, Then 값이 010-1235-678이고 커서는 같은 숫자 뒤다', async () => {
    render(<Harness initial="010-1234-5678" />);
    const input = screen.getByLabelText<HTMLInputElement>('연락처');
    input.focus();
    input.setSelectionRange(9, 9);
    await userEvent.keyboard('{Backspace}');

    expect(input).toHaveValue('010-1235-678');
    expect(input.selectionStart).toBe(7);
  });

  it('(ID 없음) Given 값 010-1234-5678, When 숫자를 더 침, Then 값이 그대로다. When 문자를 침, Then 문자가 들어가지 않는다', async () => {
    render(<Harness initial="010-1234-5678" />);
    const input = screen.getByLabelText('연락처');
    await userEvent.type(input, '9');
    expect(input).toHaveValue('010-1234-5678');

    await userEvent.clear(input);
    await userEvent.type(input, 'a010b');
    expect(input).toHaveValue('010');
  });

  it('(ID 없음) Given 연락처 입력, When 렌더, Then 전화 입력 속성이 붙는다', () => {
    render(<Harness />);
    const input = screen.getByLabelText('연락처');

    expect(input).toHaveAttribute('type', 'tel');
    expect(input).toHaveAttribute('inputmode', 'numeric');
    expect(input).toHaveAttribute('autocomplete', 'tel');
    expect(input).toHaveAttribute('placeholder', '010-0000-0000');
  });
});
