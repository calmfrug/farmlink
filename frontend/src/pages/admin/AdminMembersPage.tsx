import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Section } from '@astryxdesign/core/Section';
import { TableRow } from '@astryxdesign/core/Table';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  useAdminMembers,
  type AdminListParams,
  type AdminMember,
} from '../../api/hooks/useAdminMembers';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { DownloadButton } from '../../components/DownloadButton';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { formatDate, formatDateTime } from '../../lib/date';
import { isTooManyRows } from '../../lib/errors';
import { GRADE, MEMBER_STATUS, MEMBER_TYPE, gradeBadge } from '../../lib/labels';
import {
  changeFilters,
  parseListQuery,
  toApiRequest,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { CreateMemberModal } from './CreateMemberModal';

const SCHEMA: ListSchema = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: Object.keys(MEMBER_STATUS) },
    gradeCode: { kind: 'oneOf', values: Object.keys(GRADE) },
    memberType: { kind: 'oneOf', values: Object.keys(MEMBER_TYPE) },
    resetRequested: { kind: 'oneOf', values: ['true'] },
  },
};

const COLUMNS = ['ID', '이메일', '이름', '유형', '상태', '등급', '가입일', '재설정 요청'] as const;

type Option = { value: string; label: string };

function optionsOf(labels: Readonly<Record<string, { label: string } | string>>): Option[] {
  return Object.entries(labels).map(([value, label]) => ({
    value,
    label: typeof label === 'string' ? label : label.label,
  }));
}

const SELECT_FILTERS = [
  { key: 'status', label: '상태', options: optionsOf(MEMBER_STATUS) },
  { key: 'gradeCode', label: '등급', options: optionsOf(GRADE) },
  { key: 'memberType', label: '회원 유형', options: optionsOf(MEMBER_TYPE) },
] as const;

type FilterValues = Record<
  'keyword' | 'status' | 'gradeCode' | 'memberType' | 'resetRequested',
  string
>;

function filterValuesOf(query: ListQuery): FilterValues {
  const value = (key: keyof FilterValues) => query.values[key] ?? '';
  return {
    keyword: value('keyword'),
    status: value('status'),
    gradeCode: value('gradeCode'),
    memberType: value('memberType'),
    resetRequested: value('resetRequested'),
  };
}

function FilterForm({
  initial,
  highlighted,
  onSearch,
}: {
  initial: FilterValues;
  highlighted: boolean;
  onSearch: (values: FilterValues) => void;
}) {
  const [values, setValues] = useState(initial);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    onSearch(values);
  }

  return (
    <form
      aria-label="회원 검색"
      noValidate
      onSubmit={submit}
      data-highlighted={highlighted ? 'true' : undefined}
    >
      <Section variant={highlighted ? 'muted' : 'transparent'} padding={highlighted ? 2 : 0}>
        <PagePanel label="검색 조건">
          <HStack gap={3} align="end" wrap="wrap">
            <Input
              label="검색어"
              name="keyword"
              size="medium"
              placeholder="이름 또는 이메일"
              value={values.keyword}
              onChange={(event) => setValues({ ...values, keyword: event.target.value })}
            />
            {SELECT_FILTERS.map((filter) => (
              <Select
                key={filter.key}
                label={filter.label}
                name={filter.key}
                size="medium"
                value={values[filter.key]}
                onChange={(event) => setValues({ ...values, [filter.key]: event.target.value })}
              >
                <option value="">전체</option>
                {filter.options.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </Select>
            ))}
            <CheckboxInput
              label="재설정 요청만 보기"
              htmlName="resetRequested"
              value={values.resetRequested === 'true'}
              onChange={(checked) =>
                setValues({ ...values, resetRequested: checked ? 'true' : '' })
              }
            />
            <Button type="submit" variant="secondary">
              검색
            </Button>
          </HStack>
        </PagePanel>
      </Section>
    </form>
  );
}

function MemberRow({ member }: { member: AdminMember }) {
  return (
    <TableRow>
      <Td>{member.id}</Td>
      <Td>{member.email ?? '-'}</Td>
      <Td>
        <Link href={`/admin/members/${member.id}`}>{member.name ?? '-'}</Link>
      </Td>
      <Td>{MEMBER_TYPE[member.memberType]}</Td>
      <Td>
        <Badge {...MEMBER_STATUS[member.status]} />
      </Td>
      <Td>
        {member.gradeCode === undefined || member.gradeCode === null ? (
          '-'
        ) : (
          <Badge {...gradeBadge(member.gradeCode)} />
        )}
      </Td>
      <Td>{member.createdAt === undefined ? '-' : formatDate(member.createdAt)}</Td>
      <Td>
        {member.passwordResetRequestedAt === undefined ||
        member.passwordResetRequestedAt === null ? (
          '-'
        ) : (
          <HStack gap={2} align="center">
            <Badge label="요청" tone="warning" />
            {formatDateTime(member.passwordResetRequestedAt)}
          </HStack>
        )}
      </Td>
    </TableRow>
  );
}

function MemberList({
  params,
  page,
  onPage,
}: {
  params: AdminListParams;
  page: number;
  onPage: (page: number) => void;
}) {
  const members = useAdminMembers(params);
  if (members.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (members.isError) {
    return <AreaError error={members.error} onRetry={() => void members.refetch()} />;
  }
  if (members.data.totalElements === 0) {
    return <EmptyState message="조건에 맞는 회원이 없어요." />;
  }
  return (
    <ListBusy busy={members.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {members.data.content.map((member) => (
            <MemberRow key={member.id} member={member} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={members.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
  );
}

export function AdminMembersPage() {
  const [search, setSearch] = useSearchParams();
  const navigate = useNavigate();
  const [creating, setCreating] = useState(false);
  const [highlightedFor, setHighlightedFor] = useState<string | null>(null);
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const filters = filterValuesOf(query);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <Page>
      <PageHeader
        title="회원 목록"
        action={
          <HStack gap={2}>
            <DownloadButton
              label="엑셀"
              request={{
                path: '/api/admin/members/excel',
                params: query.values,
              }}
              onStart={() => setHighlightedFor(null)}
              onError={(error) =>
                setHighlightedFor(isTooManyRows(error) ? search.toString() : null)
              }
            />
            <Button onClick={() => setCreating(true)}>회원 등록</Button>
          </HStack>
        }
      />
      <FilterForm
        key={JSON.stringify(filters)}
        initial={filters}
        highlighted={highlightedFor === search.toString()}
        onSearch={(values) => {
          setHighlightedFor(null);
          setSearch(changeFilters(search, values));
        }}
      />
      {request.kind === 'ready' && (
        <MemberList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
      {creating && (
        <CreateMemberModal
          onClose={() => setCreating(false)}
          onCreated={(id) => {
            setCreating(false);
            void navigate(`/admin/members/${id}`);
          }}
        />
      )}
    </Page>
  );
}
