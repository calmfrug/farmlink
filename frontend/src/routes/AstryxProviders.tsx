import { InternationalizationProvider } from '@astryxdesign/core/i18n';
import { LinkProvider } from '@astryxdesign/core/Link';
import koKR from '@astryxdesign/core/locales/ko-KR.generated.js';
import type { ReactNode } from 'react';
import { RouterLink } from './RouterLink';

export function AstryxLocale({ children }: { children: ReactNode }) {
  return (
    <InternationalizationProvider locale="ko-KR" messages={{ 'ko-KR': koKR }}>
      {children}
    </InternationalizationProvider>
  );
}

export function AstryxProviders({ children }: { children: ReactNode }) {
  return (
    <AstryxLocale>
      <LinkProvider component={RouterLink}>{children}</LinkProvider>
    </AstryxLocale>
  );
}
