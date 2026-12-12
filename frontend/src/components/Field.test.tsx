import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Input } from './Input';
import { Select } from './Select';
import { Textarea } from './Textarea';

const controls = [
  ['Input', Input],
  ['Select', Select],
  ['Textarea', Textarea],
] as const;

describe('입력 컨트롤의 aria-describedby', () => {
  it.each(controls)(
    '(ID 없음) Given %s에 호출자 aria-describedby와 오류, When 렌더, Then 설명이 도움말과 오류 문구를 모두 가리킨다',
    (_name, Control) => {
      render(
        <>
          <p id="hint">숫자만 입력하세요.</p>
          <Control label="일당" aria-describedby="hint" error="일당을 입력하세요." />
        </>,
      );

      expect(screen.getByLabelText('일당')).toHaveAccessibleDescription(
        '숫자만 입력하세요. 일당을 입력하세요.',
      );
    },
  );

  it.each(controls)(
    '(ID 없음) Given %s에 호출자 aria-describedby만, When 렌더, Then 호출자 값 그대로다',
    (_name, Control) => {
      render(<Control label="일당" aria-describedby="hint" />);

      expect(screen.getByLabelText('일당')).toHaveAttribute('aria-describedby', 'hint');
    },
  );
});
