import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { useState } from 'react';
import userEvent from '@testing-library/user-event';
import { Input } from './Input';
import { Textarea } from './Textarea';

describe('Input', () => {
  it('(ID 없음) Given maxLength=3, When 5자를 입력, Then 3자까지만 들어간다', async () => {
    function Controlled() {
      const [value, setValue] = useState('');
      return (
        <Input
          label="검색어"
          maxLength={3}
          value={value}
          onChange={(e) => setValue(e.target.value)}
        />
      );
    }
    render(<Controlled />);

    await userEvent.type(screen.getByLabelText('검색어'), '가나다라마');

    expect(screen.getByLabelText('검색어')).toHaveValue('가나다');
  });

  it('(ID 없음) Given 오류와 suffix, When 렌더, Then suffix가 계속 보인다', () => {
    render(<Input label="희망 일당" suffix="원 이하" error="숫자만 입력하세요." />);

    expect(screen.getByText('원 이하')).toBeVisible();
  });

  it('(ID 없음) Given type=date와 min, When 날짜 입력, Then onChange가 ISO 값을 받는다', async () => {
    const onChange = vi.fn();
    render(<Input label="시작일" type="date" min="2026-05-10" value="" onChange={onChange} />);

    await userEvent.type(screen.getByRole('combobox', { name: '시작일' }), '2026-05-15{Enter}');

    expect(onChange).toHaveBeenLastCalledWith(
      expect.objectContaining({ target: { value: '2026-05-15' } }),
    );
  });

  it('(ID 없음) Given type=time, When 시간 입력, Then onChange가 HH:mm 값을 받는다', async () => {
    const onChange = vi.fn();
    render(<Input label="시작 시간" type="time" value="" onChange={onChange} />);

    await userEvent.type(screen.getByLabelText('시작 시간'), '09:30{Enter}');

    expect(onChange).toHaveBeenLastCalledWith(
      expect.objectContaining({ target: { value: '09:30' } }),
    );
  });

  it.each([
    ['date', '정지 해제일', 'combobox'],
    ['time', '시작 시간', 'textbox'],
  ] as const)(
    '(ID 없음) Given type=%s에 name과 onBlur, When 포커스가 빠짐, Then name이 붙고 onBlur가 호출된다',
    async (type, label, role) => {
      const onBlur = vi.fn();
      render(<Input label={label} type={type} name="field" value="" onBlur={onBlur} />);
      const control = screen.getByRole(role, { name: label });

      await userEvent.click(control);
      await userEvent.tab();

      expect(control).toHaveAttribute('name', 'field');
      expect(onBlur).toHaveBeenCalledTimes(1);
    },
  );

  it('(ID 없음) Given onSelect, When 선택이 바뀜, Then 핸들러가 호출된다', () => {
    const onSelect = vi.fn();
    render(<Input label="연락처" value="010" onSelect={onSelect} />);

    fireEvent.select(screen.getByLabelText('연락처'));

    expect(onSelect).toHaveBeenCalled();
  });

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
    expect(screen.getByLabelText('비밀번호')).toHaveAccessibleDescription('');
  });

  it('(ID 없음) Given 길이 제한이 있는 Textarea, When 글자를 침, Then 아래 줄 오른쪽에 {길이}/{최대}가 보인다', async () => {
    render(<Textarea label="사유" maxLength={10} />);

    expect(screen.getByText('0/10')).toBeVisible();
    await userEvent.type(screen.getByLabelText('사유'), '가나다');

    expect(screen.getByText('3/10')).toBeVisible();
  });

  it('(ID 없음) Given 길이 제한이 없는 Textarea, When 렌더, Then 글자 수가 보이지 않는다', () => {
    render(<Textarea label="사유" />);

    expect(screen.queryByText(/^\/\d+$/)).not.toBeInTheDocument();
  });
});
