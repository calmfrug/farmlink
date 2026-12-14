import { useState, type FormEvent } from 'react';
import { PageHeader } from '../../components/PageHeader';
import { Link, useSearchParams } from 'react-router-dom';
import { useAdminJobs } from '../../api/hooks/useAdminJobs';
import type { JobCard } from '../../api/hooks/useJobs';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK, PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { formatDate } from '../../lib/date';
import { JOB_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const ALL = 'ALL';
const DEFAULT_STATUS = ALL;

const SCHEMA: ListSchema = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: [ALL, ...Object.keys(JOB_STATUS)] },
  },
};

const COLUMNS = ['제목', '상태', '구인자', '첫 작업일', '등록일'] as const;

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
      aria-label="공고 검색"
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
        {Object.entries(JOB_STATUS).map(([value, { label }]) => (
          <option key={value} value={value}>
            {label}
          </option>
        ))}
      </Select>
      <Button type="submit">검색</Button>
    </form>
  );
}

function JobRow({ job }: { job: JobCard }) {
  return (
    <tr>
      <Td>
        <Link to={`/admin/jobs/${job.id}`} className={LINK}>
          {job.title ?? '-'}
        </Link>
      </Td>
      <Td>
        <Badge {...JOB_STATUS[job.status]} />
      </Td>
      <Td>{job.posterName ?? '-'}</Td>
      <Td>{job.firstWorkDate ?? '-'}</Td>
      <Td>{job.createdAt === undefined ? '-' : formatDate(job.createdAt)}</Td>
    </tr>
  );
}

function JobList({
  params,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  page: number;
  onPage: (page: number) => void;
}) {
  const jobs = useAdminJobs(params);
  if (jobs.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (jobs.isError) {
    return <AreaError error={jobs.error} onRetry={() => void jobs.refetch()} />;
  }
  if (jobs.data.totalElements === 0) {
    return <EmptyState message="조건에 맞는 공고가 없어요." />;
  }
  return (
    <div className="flex flex-col gap-4">
      <Table columns={COLUMNS}>
        {jobs.data.content.map((job) => (
          <JobRow key={job.id} job={job} />
        ))}
      </Table>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={jobs.data.totalPages} onChange={onPage} />
      </div>
    </div>
  );
}

export function AdminJobsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const status = query.values['status'] ?? DEFAULT_STATUS;
  const params = request.kind === 'ready' ? request.params : new URLSearchParams();
  if (status === ALL) {
    params.delete('status');
  } else {
    params.set('status', status);
  }

  function changePage(next: number): void {
    setSearch((current) => {
      const nextParams = new URLSearchParams(current);
      nextParams.set('page', String(next));
      return nextParams;
    });
  }

  return (
    <div className={PAGE}>
      <PageHeader title="공고 목록" />
      <FilterForm
        key={`${status}|${query.values['keyword'] ?? ''}`}
        initial={{ keyword: query.values['keyword'] ?? '', status }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <JobList params={Object.fromEntries(params)} page={query.page} onPage={changePage} />
    </div>
  );
}
