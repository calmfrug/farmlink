import userEvent from '@testing-library/user-event';
import { render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { FieldAction } from './Field';
import { Input } from './Input';
import { Select } from './Select';
import { Textarea } from './Textarea';

const controls = [
  ['Input', Input, 'textbox'],
  ['Select', Select, 'combobox'],
  ['Textarea', Textarea, 'textbox'],
] as const;

describe('선택 입력 표시', () => {
  it.each(controls)(
    '(ID 없음) Given mark="optional"인 %s, When 렌더, Then 라벨 옆에 "(선택)"이 붙는다',
    (_name, Control, role) => {
      render(<Control label="설명" mark="optional" />);

      expect(screen.getByRole(role, { name: '설명(선택)' })).toBeVisible();
    },
  );
});

describe('입력 컨트롤의 aria-describedby', () => {
  it.each(controls)(
    '(ID 없음) Given %s에 호출자 aria-describedby와 오류, When 렌더, Then 설명이 도움말과 오류 문구를 모두 가리킨다',
    (_name, Control, role) => {
      render(
        <>
          <p id="hint">숫자만 입력하세요.</p>
          <Control label="일당" aria-describedby="hint" error="일당을 입력하세요." />
        </>,
      );

      expect(screen.getByRole(role, { name: '일당' })).toHaveAccessibleDescription(
        '숫자만 입력하세요. 일당을 입력하세요.',
      );
    },
  );

  it.each(controls)(
    '(ID 없음) Given %s에 호출자 aria-describedby만, When 렌더, Then 호출자 값 그대로다',
    (_name, Control, role) => {
      render(<Control label="일당" aria-describedby="hint" />);

      expect(screen.getByRole(role, { name: '일당' })).toHaveAttribute('aria-describedby', 'hint');
    },
  );
});

describe('Select', () => {
  it('(ID 없음) Given Select, When 항목을 고름, Then onChange가 값을 받고 포커스가 빠지면 onBlur가 불린다', async () => {
    const onChange = vi.fn();
    const onBlur = vi.fn();
    render(
      <Select
        label="지역"
        value=""
        onChange={(event) => {
          onChange(event.target.value);
        }}
        onBlur={onBlur}
      >
        <option value="">선택하세요</option>
        <option value="11">서울</option>
      </Select>,
    );

    await userEvent.click(screen.getByRole('combobox', { name: '지역' }));
    await userEvent.click(screen.getByRole('option', { name: '서울' }));
    expect(onChange).toHaveBeenCalledWith('11');

    screen.getByRole('combobox', { name: '지역' }).focus();
    screen.getByRole('combobox', { name: '지역' }).blur();
    expect(onBlur).toHaveBeenCalled();
  });

  it('(ID 없음) Given form 안의 name이 있는 Select, When form.elements를 봄, Then 같은 name의 포커스 가능한 컨트롤이 있다', () => {
    render(
      <form aria-label="폼">
        <Select label="지역" name="regionCode" value="">
          <option value="">선택하세요</option>
        </Select>
      </form>,
    );
    const form = screen.getByRole<HTMLFormElement>('form', { name: '폼' });
    const control = Array.from(form.elements).find(
      (element) => element instanceof HTMLButtonElement && element.name === 'regionCode',
    );

    expect(control).toBe(screen.getByRole('combobox', { name: '지역' }));
  });
});

describe('FieldAction', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it.each([
    ['넓은 화면', false, 1],
    ['폭 820px 이하', true, 0],
  ])(
    '(ID 없음) Given %s, When 렌더, Then 라벨 높이 자리 표시는 넓은 화면에만 있다',
    (_name, isNarrow, spacers) => {
      vi.stubGlobal('matchMedia', (query: string) => ({
        matches: isNarrow && query.includes('max-width'),
        media: query,
        addEventListener: () => {},
        removeEventListener: () => {},
      }));
      const { container } = render(
        <FieldAction>
          <button type="button">검색</button>
        </FieldAction>,
      );

      expect(screen.getByRole('button', { name: '검색' })).toBeVisible();
      expect(container.querySelectorAll('[aria-hidden="true"]')).toHaveLength(spacers);
    },
  );
});
