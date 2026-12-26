import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMySeekerPosts, type SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import type { QueryValues } from '../../api/paths';
import { Button } from '../../components/Button';
import { ButtonLink } from '../../components/ButtonLink';
import { EmptyState } from '../../components/EmptyState';
import { Lines } from '../../components/Lines';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { QueryArea } from '../../components/QueryArea';
import { Row, RowList } from '../../components/RowList';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { StatusTag } from '../../components/StatusTag';
import { formatDate, formatDayRange, formatPastDay } from '../../lib/date';
import { BLINDED, isBlinded, SEEKER_POST_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { desiredPayText } from '../../lib/workTime';

const SCHEMA: ListSchema<'/api/seeker-posts/mine'> = { fields: {} };

function MySeekerPostRow({
  post,
  onClose,
}: {
  post: SeekerPostSummary;
  onClose: (postId: number) => void;
}) {
  return (
    <Row
      title={post.title}
      to={`/seekers/${post.id}`}
      note={[
        formatDayRange(post.firstAvailableDate, post.lastAvailableDate),
        desiredPayText(post),
        `${formatPastDay(formatDate(post.createdAt))}에 올림`,
      ]}
      detail={
        post.status === 'HIDDEN' && (
          <Lines
            text={`관리자가 내렸어요. 사유: ${post.hiddenReason ?? ''}`}
            type="body"
            color="secondary"
          />
        )
      }
      end={
        <>
          <p className="post-tags">
            <StatusTag {...SEEKER_POST_STATUS[post.status]} />
            {isBlinded(post) && <StatusTag {...BLINDED} />}
          </p>
          {post.status === 'OPEN' && (
            <>
              <ButtonLink to={`/seekers/${post.id}/edit`} variant="secondary">
                수정
              </ButtonLink>
              <Button variant="ghost" size="lg" onClick={() => onClose(post.id)}>
                마감
              </Button>
            </>
          )}
        </>
      }
    />
  );
}

function SeekerPostList({
  params,
  page,
  onPage,
}: {
  params: QueryValues<'/api/seeker-posts/mine'>;
  page: number;
  onPage: (page: number) => void;
}) {
  const posts = useMySeekerPosts(params);
  const [closing, setClosing] = useState<number | null>(null);
  return (
    <QueryArea query={posts} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="올린 구직 글이 없어요." />;
        }
        return (
          <ListBusy busy={posts.isPlaceholderData}>
            <VStack gap={4}>
              <RowList label="내 구직 글">
                {data.content.map((post) => (
                  <MySeekerPostRow key={post.id} post={post} onClose={setClosing} />
                ))}
              </RowList>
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
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader
        title="내 구직 글"
        action={<ButtonLink to="/seekers/new">구직 글 쓰기</ButtonLink>}
      />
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
