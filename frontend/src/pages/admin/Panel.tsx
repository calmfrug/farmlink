import { Card } from '@astryxdesign/core/Card';
import { VStack } from '@astryxdesign/core/Layout';
import { MetadataList, MetadataListItem } from '@astryxdesign/core/MetadataList';
import type { ReactNode } from 'react';

export function Panel({ label, children }: { label: string; children: ReactNode }) {
  return (
    <Card role="region" aria-label={label}>
      <VStack gap={4}>{children}</VStack>
    </Card>
  );
}

export function Fields({
  items,
}: {
  items: readonly (readonly [label: string, value: ReactNode])[];
}) {
  return (
    <MetadataList columns="multi">
      {items.map(([label, value]) => (
        <MetadataListItem key={label} label={label}>
          {value}
        </MetadataListItem>
      ))}
    </MetadataList>
  );
}
