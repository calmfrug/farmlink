import { Link, useSearchParams } from 'react-router-dom';
import { useAdminDisputes, type DisputeRow } from '../../api/hooks/useAdminDisputes';
import type { QueryValues } from '../../api/paths';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Chips } from '../../components/Chips';
import { DataTable } from '../../components/DataTable';
import { StatusTag } from '../../components/StatusTag';
import { formatDate, formatDateTime } from '../../lib/date';
import { filterOptions } from '../../lib/filterOptions';
import { DISPUTE_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useStatusFilter } from './useStatusFilter';

const COLUMNS = [
  '번호',
  { label: '공고', kind: 'text' },
  '작업일',
  '작업자',
  '구인자',
  '상태',
  '접수 일시',
] as const;
const STATUS_OPTIONS = filterOptions(DISPUTE_STATUS);
const SCHEMA: ListSchema<'/api/admin/attendance-disputes'> = {
  fields: { status: { kind: 'oneOf', values: Object.keys(DISPUTE_STATUS) } },
};

function rowOf(dispute: DisputeRow) {
  return {
    key: dispute.id,
    cells: [
      <Link to={`/admin/disputes/${dispute.id}`}>{`#${dispute.id}`}</Link>,
      dispute.job.title,
      formatDate(dispute.workDate),
      dispute.worker.name,
      dispute.poster.name,
      <StatusTag {...DISPUTE_STATUS[dispute.status]} />,
      formatDateTime(dispute.createdAt),
    ],
  };
}

function DisputeList({
  params,
  page,
}: {
  params: QueryValues<'/api/admin/attendance-disputes'>;
  page: number;
}) {
  return (
    <AdminList query={useAdminDisputes(params)} empty="조건에 맞는 이의가 없어요." page={page}>
      {(disputes) => (
        <DataTable caption="출근 이의 목록" columns={COLUMNS} rows={disputes.map(rowOf)} />
      )}
    </AdminList>
  );
}

export function DisputesPage() {
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const [status, changeStatus] = useStatusFilter(query.values.status, 'RECEIVED');
  const request = toApiRequest(
    { page: query.page, values: status === '' ? {} : { status } },
    SCHEMA,
  );

  return (
    <AdminPage title="출근 이의">
      <Chips label="상태" options={STATUS_OPTIONS} value={status} onChange={changeStatus} />
      {request.kind === 'ready' && (
        <DisputeList params={Object.fromEntries(request.params)} page={query.page} />
      )}
    </AdminPage>
  );
}
