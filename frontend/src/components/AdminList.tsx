import { Center } from '@astryxdesign/core/Center';
import type { ReactNode } from 'react';
import { usePageChange } from '../lib/usePageChange';
import { EmptyState } from './EmptyState';
import { ListBusy } from './ListBusy';
import { Pagination } from './Pagination';
import { QueryArea } from './QueryArea';

type PageOf<Item> = { content: readonly Item[]; totalElements: number; totalPages: number };

export function AdminList<Item>({
  query,
  rows = 5,
  empty,
  page,
  children,
}: {
  query: Parameters<typeof QueryArea<PageOf<Item>>>[0]['query'] & { isPlaceholderData: boolean };
  rows?: number;
  empty: string;
  page: number;
  children: (items: readonly Item[]) => ReactNode;
}) {
  const changePage = usePageChange();
  return (
    <QueryArea query={query} rows={rows}>
      {(data) =>
        data.totalElements === 0 ? (
          <EmptyState message={empty} />
        ) : (
          <ListBusy busy={query.isPlaceholderData}>
            {children(data.content)}
            <Center axis="horizontal">
              <Pagination page={page} totalPages={data.totalPages} onChange={changePage} />
            </Center>
          </ListBusy>
        )
      }
    </QueryArea>
  );
}
