import { HStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';
import { errorView } from '../lib/errors';
import { AreaError } from './AreaError';
import { Button } from './Button';
import { SkeletonRows } from './Skeleton';

type RefetchQuery = {
  isRefetchError: boolean;
  isFetching: boolean;
  refetch: () => Promise<unknown>;
};

type AreaQuery<TData> = RefetchQuery & {
  data: TData | undefined;
  error: unknown;
  isPending: boolean;
  isError: boolean;
};

export function RefetchNotice({ query }: { query: RefetchQuery }) {
  if (!query.isRefetchError) {
    return null;
  }
  return (
    <HStack gap={2} align="center" wrap="wrap">
      <Text role="status" size="sm" color="secondary">
        새 내용을 불러오지 못했어요. 지금 보이는 건 전에 받은 내용이에요.
      </Text>
      <Button
        variant="ghost"
        size="sm"
        pending={query.isFetching}
        onClick={() => void query.refetch()}
      >
        다시 시도
      </Button>
    </HStack>
  );
}

export function QueryArea<TData>({
  query,
  rows,
  notFound,
  forbidden,
  children,
}: {
  query: AreaQuery<TData>;
  rows?: number;
  notFound?: ReactNode;
  forbidden?: ReactNode;
  children: (data: TData) => ReactNode;
}) {
  if (query.isPending) {
    return <SkeletonRows rows={rows} />;
  }
  const display = query.isError ? errorView(query.error, 'query').display : null;
  if (display === 'notFound' && notFound !== undefined) {
    return notFound;
  }
  if (display === 'forbidden' && forbidden !== undefined) {
    return forbidden;
  }
  if (query.data === undefined || display === 'notFound' || display === 'forbidden') {
    return <AreaError error={query.error} onRetry={() => void query.refetch()} />;
  }
  return (
    <>
      <RefetchNotice query={query} />
      {children(query.data)}
    </>
  );
}
