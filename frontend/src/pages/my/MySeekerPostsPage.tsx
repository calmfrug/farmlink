import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useMySeekerPosts,
  type MySeekerPostsParams,
  type SeekerPostSummary,
} from '../../api/hooks/useSeekerPosts';
import { QueryArea } from '../../components/QueryArea';
import { Badge, BlindedBadge } from '../../components/Badge';
import { LinkButton } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { RowMenu } from '../../components/RowMenu';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { ListBusy } from '../../components/ListBusy';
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

function SeekerPostStatus({ post }: { post: SeekerPostSummary }) {
  return (
    <HStack gap={2} align="center" wrap="wrap">
      <Badge {...SEEKER_POST_STATUS[post.status]} />
      <BlindedBadge post={post} />
    </HStack>
  );
}

function SeekerPostNotice({ post }: { post: SeekerPostSummary }) {
  return (
    <Text
      type="body"
      size="sm"
      color="secondary"
    >{`관리자가 내렸어요. 사유: ${post.hiddenReason ?? ''}`}</Text>
  );
}

function SeekerPostActions({
  post,
  onClose,
}: {
  post: SeekerPostSummary;
  onClose: (postId: number) => void;
}) {
  return (
    <>
      <LinkButton variant="secondary" size="sm" to={`/seekers/${post.id}/edit`}>
        수정
      </LinkButton>
      <RowMenu items={[{ label: '마감', onSelect: () => onClose(post.id) }]} />
    </>
  );
}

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
          <SeekerPostStatus post={post} />
        </Td>
        <Td numeric>{`${post.firstAvailableDate} ~ ${post.lastAvailableDate}`}</Td>
        <Td align="end">{formatWon(post.desiredWage)}</Td>
        <Td numeric>{formatDate(post.createdAt)}</Td>
        <Td>
          {post.status === 'OPEN' && (
            <HStack gap={2} align="center">
              <SeekerPostActions post={post} onClose={onClose} />
            </HStack>
          )}
        </Td>
      </TableRow>
      {post.status === 'HIDDEN' && (
        <TableRow>
          <Td colSpan={COLUMNS.length}>
            <SeekerPostNotice post={post} />
          </Td>
        </TableRow>
      )}
    </>
  );
}

function SeekerPostItem({
  post,
  onClose,
}: {
  post: SeekerPostSummary;
  onClose: (postId: number) => void;
}) {
  return (
    <MobileListItem
      title={
        <Link href={`/seekers/${post.id}`} color="primary" weight="bold">
          {post.title}
        </Link>
      }
      status={<SeekerPostStatus post={post} />}
      amount={`희망 ${formatWon(post.desiredWage)}`}
      details={[`${post.firstAvailableDate} ~ ${post.lastAvailableDate}`]}
      actions={post.status === 'OPEN' ? <SeekerPostActions post={post} onClose={onClose} /> : null}
    >
      {post.status === 'HIDDEN' && <SeekerPostNotice post={post} />}
    </MobileListItem>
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
  const narrow = useMediaQuery('(max-width: 820px)');
  const [closing, setClosing] = useState<number | null>(null);
  return (
    <QueryArea query={posts} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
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
              {narrow ? (
                <MobileList label="내 구직 글">
                  {data.content.map((post) => (
                    <SeekerPostItem key={post.id} post={post} onClose={setClosing} />
                  ))}
                </MobileList>
              ) : (
                <Table columns={COLUMNS}>
                  {data.content.map((post) => (
                    <SeekerPostRow key={post.id} post={post} onClose={setClosing} />
                  ))}
                </Table>
              )}
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
              {closing !== null && (
                <CloseSeekerPostModal postId={closing} onClose={() => setClosing(null)} />
              )}
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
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
