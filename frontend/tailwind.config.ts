import type { Config } from 'tailwindcss';

// docs/UI_GUIDE.md 색 토큰 (라이트 테마)
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        bg: '#f8faf8',
        surface: '#ffffff',
        border: '#dde3dd',
        text: '#1c2420',
        'text-muted': '#55625a',
        accent: {
          DEFAULT: '#2f7d32',
          hover: '#256428',
          soft: '#e8f3e8',
        },
        success: { DEFAULT: '#1f7a3d', bg: '#e6f4ea' },
        warning: { DEFAULT: '#8a5a00', bg: '#fdf1d6' },
        danger: { DEFAULT: '#b3261e', bg: '#fbe9e7' },
        neutral: { DEFAULT: '#4b5563', bg: '#eef0ee' },
      },
      fontFamily: {
        sans: ['-apple-system', '"SF Pro"', '"Apple SD Gothic Neo"', '"Pretendard"', 'sans-serif'],
      },
    },
  },
  plugins: [],
} satisfies Config;
