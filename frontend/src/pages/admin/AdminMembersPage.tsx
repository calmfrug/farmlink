import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useAdminMembers, type AdminMember } from '../../api/hooks/useAdminMembers';
import type { QueryValues } from '../../api/paths';
import { AdminFilter } from '../../components/AdminFilter';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Actions } from '../../components/AskBox';
import { Button } from '../../components/Button';
import { Chips } from '../../components/Chips';
import { DataTable } from '../../components/DataTable';
import { DownloadButton } from '../../components/DownloadButton';
import { GradeToken } from '../../components/GradeToken';
import { Input } from '../../components/Input';
import { Select } from '../../components/Select';
import { StatusTag } from '../../components/StatusTag';
import { formatDate, formatDateTime } from '../../lib/date';
import { isTooManyRows } from '../../lib/errors';
import { filterOptions } from '../../lib/filterOptions';
import { GRADE, MEMBER_STATUS, MEMBER_TYPE } from '../../lib/labels';
import {
  changeFilters,
  parseListQuery,
  toApiRequest,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { CreateMemberModal } from './CreateMemberModal';

const SCHEMA: ListSchema<'/api/admin/members'> = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: Object.keys(MEMBER_STATUS) },
    gradeCode: { kind: 'oneOf', values: Object.keys(GRADE) },
    memberType: { kind: 'oneOf', values: Object.keys(MEMBER_TYPE) },
    resetRequested: { kind: 'oneOf', values: ['true'] },
  },
};

const COLUMNS = ['이름', '이메일', '상태', '등급', '재설정 요청', '유형', '가입일', 'ID'] as const;
const STATUS_OPTIONS = filterOptions(MEMBER_STATUS);
const SELECT_FILTERS = [
  { key: 'gradeCode', label: '등급', options: filterOptions(GRADE) },
  { key: 'memberType', label: '회원 유형', options: filterOptions(MEMBER_TYPE) },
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

  function change(next: Partial<FilterValues>): void {
    const changed = { ...values, ...next };
    setValues(changed);
    onSearch(changed);
  }

  return (
    <AdminFilter
      label="회원 검색"
      highlighted={highlighted}
      onSubmit={() => onSearch(values)}
      quick={
        <>
          <Chips
            label="상태"
            options={STATUS_OPTIONS}
            value={values.status}
            onChange={(status) => change({ status })}
          />
          <CheckboxInput
            label="재설정 요청만 보기"
            htmlName="resetRequested"
            value={values.resetRequested === 'true'}
            onChange={(checked) => change({ resetRequested: checked ? 'true' : '' })}
          />
        </>
      }
    >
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
          {filter.options.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </Select>
      ))}
    </AdminFilter>
  );
}

function rowOf(member: AdminMember) {
  const requestedAt = member.passwordResetRequestedAt;
  return {
    key: member.id,
    cells: [
      <Link to={`/admin/members/${member.id}`}>{member.name ?? '-'}</Link>,
      member.email ?? '-',
      <StatusTag {...MEMBER_STATUS[member.status]} />,
      <GradeToken code={member.gradeCode} />,
      requestedAt == null ? (
        '-'
      ) : (
        <strong className="waiting">{formatDateTime(requestedAt)}</strong>
      ),
      MEMBER_TYPE[member.memberType],
      member.createdAt === undefined ? '-' : formatDate(member.createdAt),
      member.id,
    ],
  };
}

function MemberList({ params, page }: { params: QueryValues<'/api/admin/members'>; page: number }) {
  return (
    <AdminList query={useAdminMembers(params)} empty="조건에 맞는 회원이 없어요." page={page}>
      {(members) => <DataTable caption="회원 목록" columns={COLUMNS} rows={members.map(rowOf)} />}
    </AdminList>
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

  return (
    <AdminPage
      title="회원"
      action={
        <Actions>
          <DownloadButton
            label="엑셀"
            request={{
              path: '/api/admin/members/excel',
              params: query.values,
            }}
            onStart={() => setHighlightedFor(null)}
            onError={(error) => setHighlightedFor(isTooManyRows(error) ? search.toString() : null)}
          />
          <Button onClick={() => setCreating(true)}>회원 등록</Button>
        </Actions>
      }
    >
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
        <MemberList params={Object.fromEntries(request.params)} page={query.page} />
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
    </AdminPage>
  );
}
