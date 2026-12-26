import type { BadgeLabel } from '../lib/labels';

export function StatusTag({ label, tone }: BadgeLabel) {
  return <span className={`tag tag-${tone}`}>{label}</span>;
}
