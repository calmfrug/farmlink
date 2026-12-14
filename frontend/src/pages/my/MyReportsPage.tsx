import { useSearchParams } from 'react-router-dom';
import { useMyReports, type MyReportsParams, type MyReportView } from '../../api/hooks/useReports';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { PageHeader } from '../../components/PageHeader';
import { PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { formatDateTime } from '../../lib/date';
import { REPORT_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const SCHEMA: ListSchema = { fields: {} };

const COLUMNS = [
  '피신고자',
  '사유 유형',
  '공고·구직 글',
  '상태',
  '접수 일시',
  '처리 사유',
  '처리 일시',
] as const;

function ReportRow({ item }: { item: MyReportView }) {
  return (
    <tr>
      <Td>{item.target.name}</Td>
      <Td>{item.reasonName}</Td>
      <Td>{item.jobTitle ?? item.seekerPostTitle ?? '-'}</Td>
      <Td>
        <Badge {...REPORT_STATUS[item.status]} />
      </Td>
      <Td>{formatDateTime(item.createdAt)}</Td>
      <Td>{item.adminComment ?? '-'}</Td>
      <Td>{item.processedAt === null ? '-' : formatDateTime(item.processedAt)}</Td>
    </tr>
  );
}

function ReportList({
  params,
  page,
  onPage,
}: {
  params: MyReportsParams;
  page: number;
  onPage: (page: number) => void;
}) {
  const reports = useMyReports(params);
  if (reports.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (reports.isError) {
    return <AreaError error={reports.error} onRetry={() => void reports.refetch()} />;
  }
  if (reports.data.totalElements === 0) {
    return <EmptyState message="접수한 신고가 없어요." />;
  }
  return (
    <div className="flex flex-col gap-4">
      {reports.data.content.length > 0 && (
        <Table columns={COLUMNS}>
          {reports.data.content.map((item) => (
            <ReportRow key={item.id} item={item} />
          ))}
        </Table>
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={reports.data.totalPages} onChange={onPage} />
      </div>
    </div>
  );
}

export function MyReportsPage() {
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
    <div className={PAGE}>
      <PageHeader title="내 신고" />
      {request.kind === 'ready' && (
        <ReportList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </div>
  );
}
