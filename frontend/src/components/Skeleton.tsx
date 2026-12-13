import { Skeleton as SeedSkeleton } from '@seed-design/react';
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

export function Skeleton({ className = '' }: { className?: string }) {
  return <SeedSkeleton className={className} width="100%" height="16px" radius="8" />;
}

export function SkeletonRows({ rows = 3 }: { rows?: number }) {
  const visible = useAfterDelay();
  if (!visible) {
    return null;
  }
  return (
    <div role="status" aria-label="불러오는 중" className="flex flex-col gap-4">
      {Array.from({ length: rows }, (_, index) => (
        <Skeleton key={index} />
      ))}
    </div>
  );
}
