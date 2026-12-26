import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import { useMyReports, type MyReportView } from '../../api/hooks/useReports';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Table, Td } from '../../components/Table';
import { formatDateTime } from '../../lib/date';
import { REPORT_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema<'/api/reports/mine'> = { fields: {} };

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
    <TableRow>
      <Td>{item.target.name}</Td>
      <Td>{item.reasonName}</Td>
      <Td wrap>{item.jobTitle ?? item.seekerPostTitle ?? '-'}</Td>
      <Td>
        <Badge {...REPORT_STATUS[item.status]} />
      </Td>
      <Td numeric>{formatDateTime(item.createdAt)}</Td>
      <Td wrap>
        <Lines text={item.adminComment ?? '-'} />
      </Td>
      <Td numeric>{item.processedAt == null ? '-' : formatDateTime(item.processedAt)}</Td>
    </TableRow>
  );
}

function ReportList({
  params,
  page,
  onPage,
}: {
  params: QueryValues<'/api/reports/mine'>;
  page: number;
  onPage: (page: number) => void;
}) {
  const reports = useMyReports(params);
  return (
    <QueryArea query={reports} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="접수한 신고가 없어요." />;
        }
        return (
          <ListBusy busy={reports.isPlaceholderData}>
            <VStack gap={4}>
              {data.content.length > 0 && (
                <Table columns={COLUMNS}>
                  {data.content.map((item) => (
                    <ReportRow key={item.id} item={item} />
                  ))}
                </Table>
              )}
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

export function MyReportsPage() {
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader title="내 신고" />
      {request.kind === 'ready' && (
        <ReportList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
