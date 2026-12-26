import { useRef } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAdminAccessLogs, type AccessLog } from '../../api/hooks/useAdminAccessLogs';
import type { QueryValues } from '../../api/paths';
import { AdminFilter } from '../../components/AdminFilter';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Chips } from '../../components/Chips';
import { DataTable } from '../../components/DataTable';
import { Input } from '../../components/Input';
import { formatDateTime } from '../../lib/date';
import { filterOptions } from '../../lib/filterOptions';
import { ACCESS_ACTION } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { optionalNonNegativeIntRule, type Rules } from '../../lib/validation';

const SCHEMA: ListSchema<'/api/admin/access-logs'> = {
  fields: {
    action: { kind: 'oneOf', values: Object.keys(ACCESS_ACTION) },
    adminId: { kind: 'nonNegativeInt' },
  },
};

const COLUMNS = ['일시', '행위', '대상 회원', '관리자', { label: '내용', kind: 'text' }] as const;
const ACTION_OPTIONS = filterOptions(ACCESS_ACTION);

type FilterValues = { action: string; adminId: string };

const FILTER_RULES: Rules<FilterValues> = { adminId: [optionalNonNegativeIntRule] };

function FilterForm({
  initial,
  onSearch,
}: {
  initial: FilterValues;
  onSearch: (values: FilterValues) => void;
}) {
  const form = useForm(initial, FILTER_RULES);

  const formRef = useRef<HTMLFormElement>(null);

  function search(values: FilterValues): void {
    if (formRef.current !== null && form.validateForSubmit(formRef.current)) {
      onSearch(values);
    }
  }

  return (
    <AdminFilter
      ref={formRef}
      label="접근 기록 검색"
      onSubmit={() => search(form.values)}
      quick={
        <Chips
          label="행위"
          options={ACTION_OPTIONS}
          value={initial.action}
          onChange={(action) => search({ ...form.values, action })}
        />
      }
    >
      <Input
        label="관리자 번호"
        name="adminId"
        inputMode="numeric"
        size="medium"
        value={form.values.adminId}
        onChange={(event) => form.change('adminId', event.target.value)}
        onBlur={() => form.blur('adminId')}
        error={form.errors.adminId}
      />
    </AdminFilter>
  );
}

function rowOf(log: AccessLog) {
  return {
    key: log.id,
    cells: [
      formatDateTime(log.createdAt),
      ACCESS_ACTION[log.action],
      log.targetMemberId == null ? (
        '-'
      ) : (
        <Link to={`/admin/members/${log.targetMemberId}`}>{log.targetMemberId}</Link>
      ),
      log.adminName,
      log.summary == null || log.summary === '' ? '-' : log.summary,
    ],
  };
}

function AccessLogList({
  params,
  page,
  filtered,
}: {
  params: QueryValues<'/api/admin/access-logs'>;
  page: number;
  filtered: boolean;
}) {
  return (
    <AdminList
      query={useAdminAccessLogs(params)}
      empty={filtered ? '조건에 맞는 기록이 없어요.' : '접근 기록이 없어요.'}
      page={page}
    >
      {(logs) => <DataTable caption="접근 기록 목록" columns={COLUMNS} rows={logs.map(rowOf)} />}
    </AdminList>
  );
}

export function AdminAccessLogsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const filtered = query.values['action'] !== undefined || query.values['adminId'] !== undefined;

  return (
    <AdminPage
      title="접근 기록"
      description="관리자가 개인정보를 열어 보거나 내려받은 기록이에요. 지우거나 고칠 수 없어요."
    >
      <FilterForm
        key={`${query.values['action'] ?? ''}|${query.values['adminId'] ?? ''}`}
        initial={{ action: query.values['action'] ?? '', adminId: query.values['adminId'] ?? '' }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <AccessLogList params={params} page={query.page} filtered={filtered} />
    </AdminPage>
  );
}
