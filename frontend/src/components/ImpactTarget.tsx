import { HStack } from '@astryxdesign/core/HStack';
import { useRef, type ReactNode } from 'react';
import { useImpactPulse } from '../lib/impact';

export function ImpactTarget({
  active,
  onDone,
  width = 'fit-content',
  children,
}: {
  active: boolean;
  onDone: () => void;
  width?: 'fit-content' | '100%';
  children: ReactNode;
}) {
  const ref = useRef<HTMLElement>(null);
  useImpactPulse(ref, active, onDone);
  return (
    <HStack ref={ref} width={width}>
      {children}
    </HStack>
  );
}
