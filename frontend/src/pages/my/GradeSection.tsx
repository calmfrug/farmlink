import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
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
    <TableRow>
      <Td numeric>{item.createdAt === undefined ? '-' : formatDateTime(item.createdAt)}</Td>
      <Td>
        {gradeBadge(item.beforeGrade).label} → {gradeBadge(item.afterGrade).label}
      </Td>
      <Td>{item.changeType === undefined ? '-' : GRADE_CHANGE_TYPE[item.changeType]}</Td>
      <Td wrap>{item.reason ?? '-'}</Td>
    </TableRow>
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
    return <EmptyState message="등급 변경 이력이 없어요." />;
  }
  return (
    <VStack gap={4}>
      <Table columns={HISTORY_COLUMNS}>
        {items.map((item, index) => (
          <HistoryRow key={item.id ?? index} item={item} />
        ))}
      </Table>
      <Pagination page={page} totalPages={history.data.totalPages ?? 0} onChange={changePage} />
    </VStack>
  );
}

export function GradeSection({ me }: { me: Me }) {
  const lockedUntil = me.gradeLockedUntil;
  return (
    <VStack gap={6}>
      <HStack gap={3} align="center">
        <Badge {...gradeBadge(me.gradeCode)} />
        {typeof lockedUntil === 'string' && lockedUntil >= todayKst() && (
          <Text type="body" size="sm" color="secondary">{`${lockedUntil}까지 관리자 지정`}</Text>
        )}
      </HStack>
      <GradeHistory />
    </VStack>
  );
}
