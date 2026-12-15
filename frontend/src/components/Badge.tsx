import { HStack } from '@astryxdesign/core/HStack';
import { StatusDot } from '@astryxdesign/core/StatusDot';
import { Text } from '@astryxdesign/core/Text';
import type { BadgeLabel, Tone } from '../lib/labels';

const VARIANT = {
  accent: 'accent',
  success: 'success',
  warning: 'warning',
  danger: 'error',
  neutral: 'neutral',
} as const satisfies Record<Tone, string>;

export function Badge({ label, tone }: BadgeLabel) {
  return (
    <HStack gap={1.5} vAlign="center">
      <StatusDot variant={VARIANT[tone]} label={label} aria-hidden />
      <Text>{label}</Text>
    </HStack>
  );
}
