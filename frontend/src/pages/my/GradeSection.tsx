import { useSearchParams } from 'react-router-dom';
import { useGradeHistory, type GradeHistoryItem } from '../../api/hooks/useMe';
import type { Me } from '../../auth/AuthContext';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { formatDateTime, todayKst } from '../../lib/date';
import { GRADE_CHANGE_TYPE, gradeBadge } from '../../lib/labels';
import { parseListQuery, type ListSchema } from '../../lib/listParams';

const HISTORY_LIST: ListSchema = { fields: {} };
const HISTORY_COLUMNS = ['변경 일시', '등급 변경', '구분', '사유'] as const;

function HistoryRow({ item }: { item: GradeHistoryItem }) {
  return (
    <tr>
      <Td>{item.createdAt === undefined ? '-' : formatDateTime(item.createdAt)}</Td>
      <Td>
        {gradeBadge(item.beforeGrade).label} → {gradeBadge(item.afterGrade).label}
      </Td>
      <Td>{item.changeType === undefined ? '-' : GRADE_CHANGE_TYPE[item.changeType]}</Td>
      <Td>{item.reason ?? '-'}</Td>
    </tr>
  );
}

function GradeHistory() {
  const [search, setSearch] = useSearchParams();
  const { page } = parseListQuery(search, HISTORY_LIST);
  const history = useGradeHistory({ page: page - 1 });

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  if (history.isPending) {
    return <SkeletonRows />;
  }
  if (history.isError) {
    return <AreaError error={history.error} onRetry={() => void history.refetch()} />;
  }
  const items = history.data.content ?? [];
  if ((history.data.totalElements ?? items.length) === 0) {
    return <EmptyState message="등급 변경 이력이 없습니다." />;
  }
  return (
    <div className="flex flex-col gap-4">
      <Table columns={HISTORY_COLUMNS}>
        {items.map((item, index) => (
          <HistoryRow key={item.id ?? index} item={item} />
        ))}
      </Table>
      <Pagination page={page} totalPages={history.data.totalPages ?? 0} onChange={changePage} />
    </div>
  );
}

export function GradeSection({ me }: { me: Me }) {
  const lockedUntil = me.gradeLockedUntil;
  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-center gap-3">
        <Badge {...gradeBadge(me.gradeCode)} />
        {typeof lockedUntil === 'string' && lockedUntil >= todayKst() && (
          <span className="text-sm text-fg-neutral-muted">{lockedUntil}까지 관리자 지정</span>
        )}
      </div>
      <GradeHistory />
    </div>
  );
}
