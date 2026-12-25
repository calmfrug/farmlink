import { DRAFT_RESTORED } from '../lib/draft';
import { PageNotice } from './PageNotice';

export function DraftNotice({ restored, more }: { restored: boolean; more?: string }) {
  if (!restored) {
    return null;
  }
  return (
    <PageNotice
      tone="neutral"
      message={more === undefined ? DRAFT_RESTORED : `${DRAFT_RESTORED} ${more}`}
    />
  );
}
