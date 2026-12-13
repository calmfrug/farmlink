import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  useCloseSeekerPost,
  useMySeekerPosts,
  type MySeekerPostsParams,
  type SeekerPostSummary,
} from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { formatDate } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { SEEKER_POST_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const SCHEMA: ListSchema = { fields: {} };

const COLUMNS = ['제목', '상태', '날짜', '희망 일당', '올린 날', '관리'] as const;

function CloseModal({ postId, onClose }: { postId: number; onClose: () => void }) {
  const close = useCloseSeekerPost();
  return (
    <GlassModal
      title="구직 글을 마감할까요?"
      description="마감해도 이미 받은 제안에는 응답할 수 있어요."
      closeDisabled={close.isPending}
      onClose={onClose}
      actions={
        <Button
          variant="danger"
          className="flex-1"
          disabled={close.isPending}
          onClick={() => close.mutate(postId, { onSettled: onClose })}
        >
          {close.isPending ? '처리 중...' : '마감'}
        </Button>
      }
    />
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
      <tr>
        <Td>
          <Link to={`/seekers/${post.id}`} className={LINK}>
            {post.title}
          </Link>
        </Td>
        <Td>
          <Badge {...SEEKER_POST_STATUS[post.status]} />
        </Td>
        <Td>{`${post.firstAvailableDate} ~ ${post.lastAvailableDate}`}</Td>
        <Td>{formatWon(post.desiredWage)}</Td>
        <Td>{formatDate(post.createdAt)}</Td>
        <Td>
          {post.status === 'OPEN' && (
            <div className="flex flex-wrap items-center gap-2">
              <Link to={`/seekers/${post.id}/edit`} className={LINK}>
                수정
              </Link>
              <Button variant="secondary" onClick={() => onClose(post.id)}>
                마감
              </Button>
            </div>
          )}
        </Td>
      </tr>
      {post.status === 'HIDDEN' && (
        <tr>
          <Td colSpan={COLUMNS.length}>
            <p className="text-sm text-danger">{`관리자가 내렸어요. 사유: ${post.hiddenReason ?? ''}`}</p>
          </Td>
        </tr>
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
        message="올린 구직 글이 없어요. 구직 글을 올리면 구인자가 일을 제안할 수 있어요."
        link={{ to: '/seekers/new', label: '구직 글 쓰기' }}
      />
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <Table columns={COLUMNS}>
        {posts.data.content.map((post) => (
          <SeekerPostRow key={post.id} post={post} onClose={setClosing} />
        ))}
      </Table>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={posts.data.totalPages} onChange={onPage} />
      </div>
      {closing !== null && <CloseModal postId={closing} onClose={() => setClosing(null)} />}
    </div>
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
    <div className="flex flex-col gap-6 pb-10 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">내 구직 글</h1>
      {request.kind === 'ready' && (
        <SeekerPostList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </div>
  );
}
