import type { ReactNode } from 'react';

export type Fact = readonly [label: string, value: ReactNode];

export function FactList({
  items,
  layout = 'rows',
}: {
  items: readonly Fact[];
  layout?: 'rows' | 'totals' | 'stacked';
}) {
  return (
    <dl className={`facts facts-${layout}`}>
      {items.map(([label, value]) => (
        <div key={label}>
          <dt>{label}</dt>
          <dd>{value}</dd>
        </div>
      ))}
    </dl>
  );
}
