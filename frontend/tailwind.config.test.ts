// @vitest-environment node
import { describe, expect, it } from 'vitest';
import config from './tailwind.config';

// docs는 저장소에 없으므로 UI_GUIDE의 값을 여기에 옮겨 적는다. 문서를 바꾸면 함께 바꾼다.
const COLOR_TOKENS = {
  bg: '#f8faf8',
  surface: '#ffffff',
  border: '#dde3dd',
  text: '#1c2420',
  'text-muted': '#55625a',
  accent: '#2f7d32',
  'accent-hover': '#256428',
  'accent-soft': '#e8f3e8',
  success: '#1f7a3d',
  'success-soft': '#e6f4ea',
  warning: '#8a5a00',
  'warning-soft': '#fdf1d6',
  danger: '#b3261e',
  'danger-soft': '#fbe9e7',
  neutral: '#4b5563',
  'neutral-soft': '#eef0ee',
};

const SANS_FONTS = [
  '-apple-system',
  '"SF Pro"',
  '"Apple SD Gothic Neo"',
  '"Pretendard"',
  'sans-serif',
];

describe('tailwind.config', () => {
  it('Given tailwind.config, When theme.extend.colors를 읽으면, Then UI_GUIDE 색 토큰 표의 토큰 이름과 값이 모두 같다', () => {
    expect(config.theme.extend).toHaveProperty('colors', COLOR_TOKENS);
  });

  it('Given tailwind.config, When fontFamily.sans를 읽으면, Then UI_GUIDE 타이포그래피의 목록과 순서까지 같다', () => {
    expect(config.theme.extend).toHaveProperty('fontFamily.sans', SANS_FONTS);
  });
});
