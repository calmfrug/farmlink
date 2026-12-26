import { MetadataList, MetadataListItem } from '@astryxdesign/core/MetadataList';
import type { ReactNode } from 'react';
import { PagePanel } from '../../components/Page';

export function Panel({ label, children }: { label: string; children: ReactNode }) {
  return <PagePanel label={label}>{children}</PagePanel>;
}

export function Facts({ rows }: { rows: readonly (readonly [label: string, value: ReactNode])[] }) {
  return (
    <MetadataList label={{ width: 96 }}>
      {rows.map(([label, value]) => (
        <MetadataListItem key={label} label={label}>
          {value}
        </MetadataListItem>
      ))}
    </MetadataList>
  );
}
