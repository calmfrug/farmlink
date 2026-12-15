import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';

export function ListBusy({ busy, children }: { busy: boolean; children: ReactNode }) {
  return (
    <VStack gap={2} aria-busy={busy}>
      {busy && (
        <Text type="body" size="sm" color="secondary">
          불러오는 중이에요.
        </Text>
      )}
      {children}
    </VStack>
  );
}
