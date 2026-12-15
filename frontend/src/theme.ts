import { defineTheme } from '@astryxdesign/core/theme';
import { defaultThemeSlug, themes } from './astryx-themes';

export const farmlinkTheme = defineTheme({
  name: 'farmlink',
  extends: themes[defaultThemeSlug],
  tokens: {
    '--color-accent': ['#2f7d32', '#2f7d32'],
    '--color-on-accent': ['#ffffff', '#ffffff'],
    '--color-accent-muted': ['#dcefdc', '#1f3d21'],
    '--color-text-accent': ['#256428', '#8fd093'],
    '--color-icon-accent': ['#256428', '#8fd093'],
  },
});
