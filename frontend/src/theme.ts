import { defineTheme } from '@astryxdesign/core/theme';
import { defaultThemeSlug, themes } from './astryx-themes';

declare module '@astryxdesign/core/Section' {
  interface SectionVariantMap {
    green: true;
    accent: true;
  }
}

export const farmlinkTheme = defineTheme({
  name: 'farmlink',
  extends: themes[defaultThemeSlug],
  tokens: {
    '--color-accent': ['#2f7d32', '#2f7d32'],
    '--color-on-accent': ['#ffffff', '#ffffff'],
    '--color-accent-muted': ['#dcefdc', '#1f3d21'],
    '--color-text-accent': ['#256428', '#8fd093'],
    '--color-icon-accent': ['#256428', '#8fd093'],
    '--color-background-green': ['#dcefdc', '#1f3d21'],
  },
  typography: {
    heading: {
      family: 'Pretendard Variable',
      fallbacks: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif',
    },
    body: {
      family: 'Pretendard Variable',
      fallbacks: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif',
    },
  },
  onDark: {
    tokens: { '--color-on-accent': '#256428' },
  },
  components: {
    section: {
      'variant:green': {
        backgroundColor: 'var(--color-background-green)',
        borderRadius: 'var(--radius-inner)',
      },
      'variant:accent': {
        backgroundColor: 'var(--color-accent)',
        borderRadius: 'var(--radius-inner)',
      },
    },
    'top-nav-item': {
      selected: {
        color: 'var(--color-text-accent)',
        backgroundColor: 'var(--color-accent-muted)',
      },
    },
    'side-nav-item': {
      selected: {
        color: 'var(--color-text-accent)',
        backgroundColor: 'var(--color-accent-muted)',
      },
    },
    'table-header-cell': {
      base: { backgroundColor: 'var(--color-background-muted)' },
    },
  },
});
