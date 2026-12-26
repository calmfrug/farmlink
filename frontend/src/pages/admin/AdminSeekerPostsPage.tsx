import type { QueryKey } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  useAdminSeekerPosts,
  useHideSeekerPost,
  useUnblindSeekerPost,
} from '../../api/hooks/useAdminSeekerPosts';
import type { SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import type { QueryValues } from '../../api/paths';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Actions } from '../../components/AskBox';
import { Button } from '../../components/Button';
import { DataTable } from '../../components/DataTable';
import { PostTags } from '../../components/PostTags';
import { ReasonModal } from '../../components/ReasonModal';
import { UnblindButton } from '../../components/UnblindButton';
import { formatDate } from '../../lib/date';
import { filterOptions } from '../../lib/filterOptions';
import { SEEKER_POST_STATUS, isBlinded } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { PostFilter } from './PostFilter';

const SCHEMA: ListSchema<'/api/admin/seeker-posts'> = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: Object.keys(SEEKER_POST_STATUS) },
    blinded: { kind: 'oneOf', values: ['true'] },
  },
};

const COLUMNS = [
  { label: '제목', kind: 'text' },
  '상태',
  '관리',
  '작성자',
  '날짜',
  '올린 날',
] as const;
const STATUS_OPTIONS = filterOptions(SEEKER_POST_STATUS);

export function HideModal({
  postId,
  refreshKeys,
  onClose,
}: {
  postId: number;
  refreshKeys?: readonly QueryKey[];
  onClose: () => void;
}) {
  const hide = useHideSeekerPost(postId, refreshKeys);
  return (
    <ReasonModal
      title="구직 글을 내릴까요?"
      description="내리면 검색과 상세에서 빠져요. 이미 보낸 제안은 그대로 남아요. 되돌릴 수 없어요."
      label="내리는 사유"
      mode="required"
      confirmLabel="내리기"
      pending={hide.isPending}
      onConfirm={(reason, options) =>
        void hide.mutateAsync(reason).then(options.onSuccess, options.onError)
      }
      onClose={onClose}
    />
  );
}

export function UnblindSeekerPostButton({
  postId,
  refreshKeys,
}: {
  postId: number;
  refreshKeys?: readonly QueryKey[];
}) {
  return <UnblindButton unblind={useUnblindSeekerPost(postId, refreshKeys)} />;
}

function rowOf(post: SeekerPostSummary, onHide: (id: number) => void) {
  return {
    key: post.id,
    cells: [
      <Link to={`/seekers/${post.id}`}>{post.title}</Link>,
      <PostTags badge={SEEKER_POST_STATUS[post.status]} post={post} />,
      post.status === 'HIDDEN' ? (
        '-'
      ) : (
        <Actions>
          {isBlinded(post) && <UnblindSeekerPostButton postId={post.id} />}
          <Button variant="secondary" size="sm" onClick={() => onHide(post.id)}>
            내리기
          </Button>
        </Actions>
      ),
      post.seeker.name,
      `${post.firstAvailableDate} ~ ${post.lastAvailableDate}`,
      formatDate(post.createdAt),
    ],
  };
}

function PostList({
  params,
  page,
}: {
  params: QueryValues<'/api/admin/seeker-posts'>;
  page: number;
}) {
  const posts = useAdminSeekerPosts(params);
  const [hiding, setHiding] = useState<number | null>(null);
  return (
    <>
      <AdminList query={posts} empty="조건에 맞는 구직 글이 없어요." page={page}>
        {(items) => (
          <DataTable
            caption="구직 글 목록"
            columns={COLUMNS}
            rows={items.map((post) => rowOf(post, setHiding))}
          />
        )}
      </AdminList>
      {hiding !== null && <HideModal postId={hiding} onClose={() => setHiding(null)} />}
    </>
  );
}

export function AdminSeekerPostsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? request.params : new URLSearchParams();

  return (
    <AdminPage title="구직 글">
      <PostFilter
        key={`${query.values['status'] ?? ''}|${query.values['keyword'] ?? ''}`}
        label="구직 글 검색"
        blindedLabel="신고로 가려진 구직 글만"
        statusOptions={STATUS_OPTIONS}
        initial={{
          keyword: query.values['keyword'] ?? '',
          status: query.values['status'] ?? '',
          blinded: query.values['blinded'] ?? '',
        }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <PostList params={Object.fromEntries(params)} page={query.page} />
    </AdminPage>
  );
}
