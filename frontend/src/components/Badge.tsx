import type { BadgeLabel, Tone } from '../lib/labels';
import { Badge as SeedBadge } from '../../seed-design/ui/badge';

const TONE = {
  accent: 'brand',
  success: 'positive',
  warning: 'warning',
  danger: 'critical',
  neutral: 'neutral',
} as const satisfies Record<Tone, string>;

export function Badge({ label, tone }: BadgeLabel) {
  return (
    <SeedBadge variant="weak" size="large" tone={TONE[tone]}>
      {label}
    </SeedBadge>
  );
}
