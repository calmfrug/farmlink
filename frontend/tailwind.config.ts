import type { Config } from 'tailwindcss';

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      // UI_GUIDE의 색 토큰과 글꼴 목록이다. 값을 바꾸면 문서도 바꾼다.
      colors: {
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
      },
      fontFamily: {
        sans: ['-apple-system', '"SF Pro"', '"Apple SD Gothic Neo"', '"Pretendard"', 'sans-serif'],
      },
    },
  },
} satisfies Config;
