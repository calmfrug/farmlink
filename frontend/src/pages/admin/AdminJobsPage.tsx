import { useSearchParams, Link } from 'react-router-dom';
import { useAdminJobs } from '../../api/hooks/useAdminJobs';
import type { JobCard } from '../../api/hooks/useJobs';
import type { QueryValues } from '../../api/paths';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { DataTable } from '../../components/DataTable';
import { PostTags } from '../../components/PostTags';
import { formatDate } from '../../lib/date';
import { filterOptions } from '../../lib/filterOptions';
import { JOB_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { PostFilter } from './PostFilter';

const SCHEMA: ListSchema<'/api/admin/jobs'> = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: Object.keys(JOB_STATUS) },
    blinded: { kind: 'oneOf', values: ['true'] },
  },
};

const COLUMNS = [{ label: '제목', kind: 'text' }, '상태', '구인자', '첫 작업일', '등록일'] as const;
const STATUS_OPTIONS = filterOptions(JOB_STATUS);

function rowOf(job: JobCard) {
  return {
    key: job.id,
    cells: [
      <Link to={`/admin/jobs/${job.id}`}>{job.title}</Link>,
      <PostTags badge={JOB_STATUS[job.status]} post={job} />,
      job.posterName ?? '-',
      job.firstWorkDate ?? '-',
      formatDate(job.createdAt),
    ],
  };
}

function JobList({ params, page }: { params: QueryValues<'/api/admin/jobs'>; page: number }) {
  return (
    <AdminList query={useAdminJobs(params)} empty="조건에 맞는 공고가 없어요." page={page}>
      {(jobs) => <DataTable caption="공고 목록" columns={COLUMNS} rows={jobs.map(rowOf)} />}
    </AdminList>
  );
}

export function AdminJobsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? request.params : new URLSearchParams();
  const { keyword = '', status = '', blinded = '' } = query.values;

  return (
    <AdminPage title="공고">
      <PostFilter
        key={`${status}|${keyword}`}
        label="공고 검색"
        blindedLabel="신고로 가려진 공고만"
        statusOptions={STATUS_OPTIONS}
        initial={{ keyword, status, blinded }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <JobList params={Object.fromEntries(params)} page={query.page} />
    </AdminPage>
  );
}
