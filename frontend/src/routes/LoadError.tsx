import { Center } from '@astryxdesign/core/Center';
import { EmptyState } from '@astryxdesign/core/EmptyState';
import { VStack } from '@astryxdesign/core/Layout';
import { Button } from '../components/Button';

export function LoadError() {
  return (
    <Center>
      <VStack paddingBlock={10}>
        <EmptyState
          title="화면을 불러오지 못했어요."
          headingLevel={1}
          actions={<Button onClick={() => window.location.reload()}>새로고침</Button>}
        />
      </VStack>
    </Center>
  );
}
