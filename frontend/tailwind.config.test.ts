// @vitest-environment node
import { describe, expect, it } from 'vitest';
import config from './tailwind.config';

const COLOR_TOKENS = {
  bg: '#f2f4f6',
  surface: '#ffffff',
  'surface-hover': '#f9fafb',
  border: '#e5e8eb',
  text: '#191f28',
  'text-sub': '#4e5968',
  'text-muted': '#646d7a',
  tint: 'rgb(7 25 76 / 0.05)',
  'tint-strong': 'rgb(7 25 76 / 0.10)',
  accent: '#2f7d32',
  'accent-hover': '#256428',
  'accent-soft': '#edf6ed',
  success: '#1f7a3d',
  'success-soft': '#e6f4ea',
  warning: '#8a5a00',
  'warning-soft': '#fdf1d6',
  danger: '#b3261e',
  'danger-soft': '#fbe9e7',
  neutral: '#4e5968',
  'neutral-soft': '#eef1f4',
};

const SANS_FONTS = [
  '"Pretendard Variable"',
  '"Pretendard"',
  '-apple-system',
  'BlinkMacSystemFont',
  '"Apple SD Gothic Neo"',
  'sans-serif',
];

describe('tailwind.config', () => {
  it('(ID 없음) Given tailwind.config, When theme.extend.colors를 읽으면, Then UI_GUIDE 색 토큰 표의 토큰 이름과 값이 모두 같다', () => {
    expect(config.theme.extend).toHaveProperty('colors', COLOR_TOKENS);
  });

  it('(ID 없음) Given tailwind.config, When fontFamily.sans를 읽으면, Then UI_GUIDE 타이포그래피의 목록과 순서까지 같다', () => {
    expect(config.theme.extend).toHaveProperty('fontFamily.sans', SANS_FONTS);
  });

  it('(ID 없음) Given tailwind.config, When letterSpacing.tight를 읽으면, Then UI_GUIDE 타이포그래피의 -0.02em이다', () => {
    expect(config.theme.extend).toHaveProperty('letterSpacing.tight', '-0.02em');
  });
});
