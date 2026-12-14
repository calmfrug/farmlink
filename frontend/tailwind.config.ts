import seedPlugin from '@seed-design/tailwind3-plugin';
import type { Config } from 'tailwindcss';

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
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
      },
      fontFamily: {
        sans: [
          '"Pretendard Variable"',
          '"Pretendard"',
          '-apple-system',
          'BlinkMacSystemFont',
          '"Apple SD Gothic Neo"',
          'sans-serif',
        ],
      },
      letterSpacing: {
        tight: '-0.02em',
      },
      keyframes: {
        'trail-in': {
          from: { opacity: '0' },
          to: { opacity: '1' },
        },
        'trail-out': {
          from: { opacity: '1' },
          to: { opacity: '0' },
        },
      },
      animation: {
        'trail-in': 'trail-in 200ms cubic-bezier(0.35, 0, 0.35, 1) forwards',
        'trail-out': 'trail-out 800ms cubic-bezier(0.35, 0, 0.35, 1) forwards',
      },
    },
  },
  plugins: [seedPlugin],
} satisfies Config;
