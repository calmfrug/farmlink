import type { QueryKey } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import {
  useAdminSeekerPosts,
  useHideSeekerPost,
  useUnblindSeekerPost,
} from '../../api/hooks/useAdminSeekerPosts';
import type { SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge, BlindedBadge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { UnblindButton } from '../../components/UnblindButton';
import { formatDate } from '../../lib/date';
import { SEEKER_POST_STATUS, isBlinded } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const ALL = '';

const SCHEMA: ListSchema = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: Object.keys(SEEKER_POST_STATUS) },
    blinded: { kind: 'oneOf', values: ['true'] },
  },
};

const COLUMNS = ['제목', '작성자', '상태', '날짜', '올린 날', '관리'] as const;

type FilterValues = { keyword: string; status: string };

function FilterForm({
  initial,
  blinded,
  onSearch,
  onBlinded,
}: {
  initial: FilterValues;
  blinded: boolean;
  onSearch: (values: FilterValues) => void;
  onBlinded: (checked: boolean) => void;
}) {
  const [values, setValues] = useState(initial);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    onSearch(values);
  }

  return (
    <form aria-label="구직 글 검색" noValidate onSubmit={submit}>
      <PagePanel label="검색 조건">
        <HStack gap={3} align="end" wrap="wrap">
          <Input
            label="검색어"
            name="keyword"
            size="medium"
            placeholder="제목"
            value={values.keyword}
            onChange={(event) => setValues({ ...values, keyword: event.target.value })}
          />
          <Select
            label="상태"
            name="status"
            size="medium"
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
          <CheckboxInput
            label="신고로 가려진 구직 글만"
            htmlName="blinded"
            value={blinded}
            onChange={onBlinded}
          />
          <Button type="submit">검색</Button>
        </HStack>
      </PagePanel>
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

export function UnblindSeekerPostButton({
  postId,
  refreshKeys,
}: {
  postId: number;
  refreshKeys?: readonly QueryKey[];
}) {
  return <UnblindButton unblind={useUnblindSeekerPost(postId, refreshKeys)} />;
}

function PostRow({ post, onHide }: { post: SeekerPostSummary; onHide: (id: number) => void }) {
  return (
    <TableRow>
      <Td wrap>
        <Link href={`/seekers/${post.id}`}>{post.title}</Link>
      </Td>
      <Td>{post.seeker.name}</Td>
      <Td>
        <HStack gap={2} align="center" wrap="wrap">
          <Badge {...SEEKER_POST_STATUS[post.status]} />
          <BlindedBadge post={post} />
        </HStack>
      </Td>
      <Td>{`${post.firstAvailableDate} ~ ${post.lastAvailableDate}`}</Td>
      <Td>{formatDate(post.createdAt)}</Td>
      <Td>
        <HStack gap={2} wrap="wrap">
          {post.status !== 'HIDDEN' && (
            <Button variant="outline" size="sm" onClick={() => onHide(post.id)}>
              내리기
            </Button>
          )}
          {isBlinded(post) && <UnblindSeekerPostButton postId={post.id} />}
        </HStack>
      </Td>
    </TableRow>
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
    <ListBusy busy={posts.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {posts.data.content.map((post) => (
            <PostRow key={post.id} post={post} onHide={onHide} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={posts.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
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
    <Page>
      <PageHeader title="구직 글 목록" />
      <FilterForm
        key={`${query.values['status'] ?? ''}|${query.values['keyword'] ?? ''}`}
        initial={{ keyword: query.values['keyword'] ?? '', status: query.values['status'] ?? ALL }}
        blinded={query.values['blinded'] === 'true'}
        onSearch={(values) => setSearch(changeFilters(search, values))}
        onBlinded={(checked) =>
          setSearch(changeFilters(search, { blinded: checked ? 'true' : null }))
        }
      />
      <PostList params={Object.fromEntries(params)} page={query.page} onPage={changePage} />
    </Page>
  );
}
