import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useSearchParams } from 'react-router-dom';
import { useMyReports, type MyReportView } from '../../api/hooks/useReports';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Row, RowList } from '../../components/RowList';
import { StatusTag } from '../../components/StatusTag';
import { formatDateTime } from '../../lib/date';
import { REPORT_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema<'/api/reports/mine'> = { fields: {} };

function ReportRow({ item }: { item: MyReportView }) {
  return (
    <Row
      title={`${item.target.name} 님, ${item.reasonName}`}
      note={[
        item.jobTitle ?? item.seekerPostTitle,
        `${formatDateTime(item.createdAt)}에 접수`,
        item.processedAt == null ? null : `${formatDateTime(item.processedAt)}에 처리`,
      ].filter((text) => typeof text === 'string')}
      detail={
        typeof item.adminComment === 'string' && <Lines text={`처리 사유: ${item.adminComment}`} />
      }
      end={<StatusTag {...REPORT_STATUS[item.status]} />}
    />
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
                <RowList label="내 신고">
                  {data.content.map((item) => (
                    <ReportRow key={item.id} item={item} />
                  ))}
                </RowList>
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
