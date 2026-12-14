import type { QueryKey } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { PageHeader } from '../../components/PageHeader';
import { Link, useSearchParams } from 'react-router-dom';
import { useAdminSeekerPosts, useHideSeekerPost } from '../../api/hooks/useAdminSeekerPosts';
import type { SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK, PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { formatDate } from '../../lib/date';
import { SEEKER_POST_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const ALL = '';

const SCHEMA: ListSchema = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: Object.keys(SEEKER_POST_STATUS) },
  },
};

const COLUMNS = ['제목', '작성자', '상태', '날짜', '올린 날', '관리'] as const;

type FilterValues = { keyword: string; status: string };

function FilterForm({
  initial,
  onSearch,
}: {
  initial: FilterValues;
  onSearch: (values: FilterValues) => void;
}) {
  const [values, setValues] = useState(initial);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    onSearch(values);
  }

  return (
    <form
      aria-label="구직 글 검색"
      noValidate
      onSubmit={submit}
      className="flex flex-wrap items-end gap-3"
    >
      <Input
        label="검색어"
        name="keyword"
        size="medium"
        className="w-56"
        placeholder="제목"
        value={values.keyword}
        onChange={(event) => setValues({ ...values, keyword: event.target.value })}
      />
      <Select
        label="상태"
        name="status"
        size="medium"
        className="w-40"
        value={values.status}
        onChange={(event) => setValues({ ...values, status: event.target.value })}
      >
        <option value={ALL}>전체</option>
        {Object.entries(SEEKER_POST_STATUS).map(([value, { label }]) => (
          <option key={value} value={value}>
            {label}
          </option>
        ))}
      </Select>
      <Button type="submit">검색</Button>
    </form>
  );
}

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

function PostRow({ post, onHide }: { post: SeekerPostSummary; onHide: (id: number) => void }) {
  return (
    <tr>
      <Td>
        <Link to={`/seekers/${post.id}`} className={LINK}>
          {post.title}
        </Link>
      </Td>
      <Td>{post.seeker.name}</Td>
      <Td>
        <Badge {...SEEKER_POST_STATUS[post.status]} />
      </Td>
      <Td>{`${post.firstAvailableDate} ~ ${post.lastAvailableDate}`}</Td>
      <Td>{formatDate(post.createdAt)}</Td>
      <Td>
        {post.status !== 'HIDDEN' && (
          <Button variant="outline" size="sm" onClick={() => onHide(post.id)}>
            내리기
          </Button>
        )}
      </Td>
    </tr>
  );
}

function PostList({
  params,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  page: number;
  onPage: (page: number) => void;
}) {
  const posts = useAdminSeekerPosts(params);
  const [hiding, setHiding] = useState<number | null>(null);
  return (
    <>
      <PostTable posts={posts} page={page} onPage={onPage} onHide={setHiding} />
      {hiding !== null && <HideModal postId={hiding} onClose={() => setHiding(null)} />}
    </>
  );
}

function PostTable({
  posts,
  page,
  onPage,
  onHide,
}: {
  posts: ReturnType<typeof useAdminSeekerPosts>;
  page: number;
  onPage: (page: number) => void;
  onHide: (id: number) => void;
}) {
  if (posts.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (posts.isError) {
    return <AreaError error={posts.error} onRetry={() => void posts.refetch()} />;
  }
  if (posts.data.totalElements === 0) {
    return <EmptyState message="조건에 맞는 구직 글이 없어요." />;
  }
  return (
    <div className="flex flex-col gap-4">
      <Table columns={COLUMNS}>
        {posts.data.content.map((post) => (
          <PostRow key={post.id} post={post} onHide={onHide} />
        ))}
      </Table>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={posts.data.totalPages} onChange={onPage} />
      </div>
    </div>
  );
}

export function AdminSeekerPostsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? request.params : new URLSearchParams();

  function changePage(next: number): void {
    setSearch((current) => {
      const nextParams = new URLSearchParams(current);
      nextParams.set('page', String(next));
      return nextParams;
    });
  }

  return (
    <div className={PAGE}>
      <PageHeader title="구직 글 목록" />
      <FilterForm
        key={`${query.values['status'] ?? ''}|${query.values['keyword'] ?? ''}`}
        initial={{ keyword: query.values['keyword'] ?? '', status: query.values['status'] ?? ALL }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <PostList params={Object.fromEntries(params)} page={query.page} onPage={changePage} />
    </div>
  );
}
