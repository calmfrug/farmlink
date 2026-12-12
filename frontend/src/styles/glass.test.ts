import { describe, expect, it } from 'vitest';
import glassCss from './glass.css?raw';

describe('glass.css', () => {
  it.each([
    '@media (prefers-reduced-transparency: reduce)',
    '@supports not (backdrop-filter: blur(1px))',
    '@media (prefers-reduced-motion: reduce)',
  ])(
    '(ID 없음) Given glass.css, When 파일 내용 확인, Then UI_GUIDE 접근성 대체 규칙 %s가 있다',
    (rule) => {
      expect(glassCss).toContain(rule);
    },
  );

  it('(ID 없음) Given glass.css, When 파일 내용 확인, Then .glass와 .glass-strong 유틸이 있다', () => {
    expect(glassCss).toMatch(/\.glass\s*\{/);
    expect(glassCss).toMatch(/\.glass-strong\s*\{/);
  });
});
