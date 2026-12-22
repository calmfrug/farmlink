import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { errorView } from '../lib/errors';
import { Button } from './Button';

type LoadMoreQuery = {
  hasNextPage: boolean;
  isFetchingNextPage: boolean;
  isFetchNextPageError: boolean;
  error: unknown;
  fetchNextPage: () => Promise<unknown>;
};

export function LoadMore({ query, loaded }: { query: LoadMoreQuery; loaded: string }) {
  return (
    <Center axis="horizontal">
      <VStack gap={2} hAlign="center">
        <VisuallyHidden role="status">{loaded}</VisuallyHidden>
        {query.isFetchNextPageError && (
          <Text role="alert" color="secondary">
            {errorView(query.error, 'query').message}
          </Text>
        )}
        {query.hasNextPage && (
          <Button
            variant="secondary"
            pending={query.isFetchingNextPage}
            onClick={() => void query.fetchNextPage()}
          >
            더 보기
          </Button>
        )}
      </VStack>
    </Center>
  );
}
