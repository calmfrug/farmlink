export function Skeleton({ className = '' }: { className?: string }) {
  return (
    <div
      className={`h-4 animate-pulse rounded-xl bg-border motion-reduce:animate-none ${className}`.trim()}
    />
  );
}

export function SkeletonRows({ rows = 3 }: { rows?: number }) {
  return (
    <div role="status" aria-label="불러오는 중" className="flex flex-col gap-4">
      {Array.from({ length: rows }, (_, index) => (
        <Skeleton key={index} />
      ))}
    </div>
  );
}
