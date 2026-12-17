import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useMySeekerPosts,
  type MySeekerPostsParams,
  type SeekerPostSummary,
} from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge, BlindedBadge } from '../../components/Badge';
import { LinkButton } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { RowMenu } from '../../components/RowMenu';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { formatDate } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { SEEKER_POST_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const SCHEMA: ListSchema = { fields: {} };

const COLUMNS = [
  '제목',
  '상태',
  '날짜',
  { label: '희망 일당', align: 'end' },
  '올린 날',
  '관리',
] as const;

function SeekerPostRow({
  post,
  onClose,
}: {
  post: SeekerPostSummary;
  onClose: (postId: number) => void;
}) {
  return (
    <>
      <TableRow>
        <Td wrap>
          <Link href={`/seekers/${post.id}`}>{post.title}</Link>
        </Td>
        <Td>
          <HStack gap={2} align="center" wrap="wrap">
            <Badge {...SEEKER_POST_STATUS[post.status]} />
            <BlindedBadge post={post} />
          </HStack>
        </Td>
        <Td numeric>{`${post.firstAvailableDate} ~ ${post.lastAvailableDate}`}</Td>
        <Td align="end">{formatWon(post.desiredWage)}</Td>
        <Td numeric>{formatDate(post.createdAt)}</Td>
        <Td>
          {post.status === 'OPEN' && (
            <HStack gap={2} align="center">
              <LinkButton variant="secondary" size="sm" to={`/seekers/${post.id}/edit`}>
                수정
              </LinkButton>
              <RowMenu items={[{ label: '마감', onSelect: () => onClose(post.id) }]} />
            </HStack>
          )}
        </Td>
      </TableRow>
      {post.status === 'HIDDEN' && (
        <TableRow>
          <Td colSpan={COLUMNS.length}>
            <Text
              type="body"
              size="sm"
              color="secondary"
            >{`관리자가 내렸어요. 사유: ${post.hiddenReason ?? ''}`}</Text>
          </Td>
        </TableRow>
      )}
    </>
  );
}

function SeekerPostList({
  params,
  page,
  onPage,
}: {
  params: MySeekerPostsParams;
  page: number;
  onPage: (page: number) => void;
}) {
  const posts = useMySeekerPosts(params);
  const [closing, setClosing] = useState<number | null>(null);
  if (posts.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (posts.isError) {
    return <AreaError error={posts.error} onRetry={() => void posts.refetch()} />;
  }
  if (posts.data.totalElements === 0) {
    return (
      <EmptyState
        message="올린 구직 글이 없어요."
        link={{ to: '/seekers/new', label: '구직 글 쓰기' }}
      />
    );
  }
  return (
    <ListBusy busy={posts.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {posts.data.content.map((post) => (
            <SeekerPostRow key={post.id} post={post} onClose={setClosing} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={posts.data.totalPages} onChange={onPage} />
        </HStack>
        {closing !== null && (
          <CloseSeekerPostModal postId={closing} onClose={() => setClosing(null)} />
        )}
      </VStack>
    </ListBusy>
  );
}

export function MySeekerPostsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <Page>
      <PageHeader title="내 구직 글" />
      {request.kind === 'ready' && (
        <SeekerPostList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
