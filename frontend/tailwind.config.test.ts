// @vitest-environment node
import { describe, expect, it } from 'vitest';
import config from './tailwind.config';

const SANS_FONTS = [
  '"Pretendard Variable"',
  '"Pretendard"',
  '-apple-system',
  'BlinkMacSystemFont',
  '"Apple SD Gothic Neo"',
  'sans-serif',
];

describe('tailwind.config', () => {
  it('(ID 없음) Given tailwind.config, When fontFamily.sans를 읽으면, Then UI_GUIDE 타이포그래피의 목록과 순서까지 같다', () => {
    expect(config.theme.extend).toHaveProperty('fontFamily.sans', SANS_FONTS);
  });

  it('(ID 없음) Given tailwind.config, When letterSpacing.tight를 읽으면, Then UI_GUIDE 타이포그래피의 -0.02em이다', () => {
    expect(config.theme.extend).toHaveProperty('letterSpacing.tight', '-0.02em');
  });
});
