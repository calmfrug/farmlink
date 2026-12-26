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
    '--color-accent': ['#0a7a3d', '#0a7a3d'],
    '--color-on-accent': ['#ffffff', '#ffffff'],
    '--color-accent-muted': ['#e9f4ec', '#e9f4ec'],
    '--color-text-accent': ['#0a7a3d', '#0a7a3d'],
    '--color-icon-accent': ['#0a7a3d', '#0a7a3d'],
    '--color-background-body': ['#fbfaf6', '#fbfaf6'],
    '--color-background-surface': ['#ffffff', '#ffffff'],
    '--color-background-card': ['#ffffff', '#ffffff'],
    '--color-background-popover': ['#ffffff', '#ffffff'],
    '--color-background-muted': ['#f7f4eb', '#f7f4eb'],
    '--color-background-green': ['#e9f4ec', '#e9f4ec'],
    '--color-border': ['#ebe7dc', '#ebe7dc'],
    '--color-border-emphasized': ['#dcd7ca', '#dcd7ca'],
    '--color-border-control': ['#dcd7ca', '#dcd7ca'],
    '--color-text-primary': ['#191919', '#191919'],
    '--color-text-secondary': ['#66635b', '#66635b'],
    '--radius-element': '0.875rem',
    '--radius-container': '1.25rem',
    '--size-element-sm': '2.75rem',
    '--size-element-md': '3rem',
    '--size-element-lg': '3.375rem',
    '--text-heading-1-weight': 'var(--font-weight-bold)',
    '--text-heading-2-weight': 'var(--font-weight-bold)',
    '--text-heading-5-weight': 'var(--font-weight-bold)',
    '--text-heading-6-weight': 'var(--font-weight-bold)',
  },
  typography: {
    scale: { base: 16, ratio: 1.2 },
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
    tokens: { '--color-on-accent': '#0a7a3d' },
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
    'side-nav-item': {
      selected: {
        color: 'var(--color-text-primary)',
        backgroundColor: '#f1eee5',
      },
    },
    heading: { base: { letterSpacing: '-0.03em' } },
    button: { base: { paddingInline: '1.125rem', fontWeight: '600' } },
    'segmented-control-item': { base: { paddingInline: '0.5rem', fontSize: '0.875rem' } },
    'side-nav': {
      base: {
        backgroundColor: 'var(--color-background-card)',
        borderInlineEnd: '1px solid var(--color-border)',
      },
    },
    'field-label': { base: { color: 'var(--color-text-secondary)' } },
    'text-input': { base: { paddingInline: '1rem' } },
    'text-area': { base: { paddingInline: '1rem', paddingBlock: '0.75rem' } },
    'number-input': { base: { paddingInline: '1rem' } },
    'date-input': { base: { paddingInline: '1rem' } },
    'time-input': { base: { paddingInline: '1rem' } },
    selector: { base: { paddingInline: '1rem' } },
    'multi-selector': { base: { paddingInline: '1rem' } },
    'checkbox-indicator': { base: { borderRadius: '0.5rem' } },
    dialog: { base: { borderRadius: '1.5rem' } },
    'table-header-cell': {
      base: { backgroundColor: 'var(--color-background-muted)' },
    },
  },
});
