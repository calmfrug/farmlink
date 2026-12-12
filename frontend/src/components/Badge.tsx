import type { BadgeLabel, Tone } from '../lib/labels';

const TONE: Record<Tone, string> = {
  accent: 'bg-accent-soft text-accent',
  success: 'bg-success-soft text-success',
  warning: 'bg-warning-soft text-warning',
  danger: 'bg-danger-soft text-danger',
  neutral: 'bg-neutral-soft text-neutral',
};

export function Badge({ label, tone }: BadgeLabel) {
  return (
    <span
      className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-semibold ${TONE[tone]}`}
    >
      {label}
    </span>
  );
}
