import type { ReactNode } from 'react';
import { Page } from '../../components/Page';

export function FormColumn({ children }: { children: ReactNode }) {
  return <Page width="form">{children}</Page>;
}
