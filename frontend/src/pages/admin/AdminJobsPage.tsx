import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import { useAdminJobs } from '../../api/hooks/useAdminJobs';
import type { QueryValues } from '../../api/paths';
import type { JobCard } from '../../api/hooks/useJobs';
import { QueryArea } from '../../components/QueryArea';
import { Badge, BlindedBadge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { Table, Td } from '../../components/Table';
import { formatDate } from '../../lib/date';
import { JOB_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';

const ALL = 'ALL';
const DEFAULT_STATUS = ALL;

const SCHEMA: ListSchema<'/api/admin/jobs'> = {
  fields: {
    keyword: { kind: 'text' },
    status: { kind: 'oneOf', values: [ALL, ...Object.keys(JOB_STATUS)] },
    blinded: { kind: 'oneOf', values: ['true'] },
  },
};

const COLUMNS = ['제목', '상태', '구인자', '첫 작업일', '등록일'] as const;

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
  onBlinded: (checked: boolean, values: FilterValues) => void;
}) {
  const [values, setValues] = useState(initial);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    onSearch(values);
  }

  return (
    <form aria-label="공고 검색" noValidate onSubmit={submit}>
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
            {Object.entries(JOB_STATUS).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <CheckboxInput
            label="신고로 가려진 공고만"
            htmlName="blinded"
            value={blinded}
            onChange={(checked) => onBlinded(checked, values)}
          />
          <Button type="submit">검색</Button>
        </HStack>
      </PagePanel>
    </form>
  );
}

function JobRow({ job }: { job: JobCard }) {
  return (
    <TableRow>
      <Td wrap>
        <Link href={`/admin/jobs/${job.id}`}>{job.title ?? '-'}</Link>
      </Td>
      <Td>
        <HStack gap={2} align="center" wrap="wrap">
          <Badge {...JOB_STATUS[job.status]} />
          <BlindedBadge post={job} />
        </HStack>
      </Td>
      <Td>{job.posterName ?? '-'}</Td>
      <Td>{job.firstWorkDate ?? '-'}</Td>
      <Td>{job.createdAt === undefined ? '-' : formatDate(job.createdAt)}</Td>
    </TableRow>
  );
}

function JobList({
  params,
  page,
  onPage,
}: {
  params: QueryValues<'/api/admin/jobs'>;
  page: number;
  onPage: (page: number) => void;
}) {
  const jobs = useAdminJobs(params);
  return (
    <QueryArea query={jobs} rows={5}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="조건에 맞는 공고가 없어요." />;
        }
        return (
          <ListBusy busy={jobs.isPlaceholderData}>
            <VStack gap={4}>
              <Table columns={COLUMNS}>
                {data.content.map((job) => (
                  <JobRow key={job.id} job={job} />
                ))}
              </Table>
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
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

  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader title="공고 목록" />
      <FilterForm
        key={`${status}|${query.values['keyword'] ?? ''}`}
        initial={{ keyword: query.values['keyword'] ?? '', status }}
        blinded={query.values['blinded'] === 'true'}
        onSearch={(values) => setSearch(changeFilters(search, values))}
        onBlinded={(checked, values) =>
          setSearch(
            changeFilters(search, {
              keyword: values.keyword,
              status: values.status === DEFAULT_STATUS ? null : values.status,
              blinded: checked ? 'true' : null,
            }),
          )
        }
      />
      <JobList params={Object.fromEntries(params)} page={query.page} onPage={changePage} />
    </Page>
  );
}
