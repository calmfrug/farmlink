import { Skeleton as AstryxSkeleton } from '@astryxdesign/core/Skeleton';
import { VStack } from '@astryxdesign/core/VStack';
import { useEffect, useState } from 'react';

const SHOW_AFTER_MS = 1000;

function useAfterDelay(): boolean {
  const [elapsed, setElapsed] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => setElapsed(true), SHOW_AFTER_MS);
    return () => clearTimeout(timer);
  }, []);
  return elapsed;
}

export function Skeleton() {
  return <AstryxSkeleton width="100%" height="1lh" />;
}

export function SkeletonRows({ rows = 3 }: { rows?: number }) {
  const visible = useAfterDelay();
  if (!visible) {
    return null;
  }
  return (
    <VStack gap={4} role="status" aria-label="불러오는 중">
      {Array.from({ length: rows }, (_, index) => (
        <AstryxSkeleton key={index} index={index} width="100%" height="1lh" />
      ))}
    </VStack>
  );
}
