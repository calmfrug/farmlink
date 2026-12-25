import { HStack, VStack } from '@astryxdesign/core/Layout';
import { List, ListItem } from '@astryxdesign/core/List';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useSearchParams } from 'react-router-dom';
import {
  useGradeHistory,
  useGradeProgress,
  type GradeHistoryItem,
  type GradeProgress,
} from '../../api/hooks/useMe';
import type { Me } from '../../auth/AuthContext';
import { QueryArea } from '../../components/QueryArea';
import { GradeToken } from '../../components/GradeToken';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Table, Td } from '../../components/Table';
import { formatDateTime, todayKst } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { GRADE_CHANGE_TYPE, gradeLabel } from '../../lib/labels';
import { parseListQuery, type ListSchema } from '../../lib/listParams';

const HISTORY_LIST: ListSchema = { fields: {} };
const HISTORY_COLUMNS = ['변경 일시', '등급 변경', '구분', '사유'] as const;

function HistoryRow({ item }: { item: GradeHistoryItem }) {
  return (
    <TableRow>
      <Td numeric>{item.createdAt === undefined ? '-' : formatDateTime(item.createdAt)}</Td>
      <Td>
        {gradeLabel(item.beforeGrade)} → {gradeLabel(item.afterGrade)}
      </Td>
      <Td>{item.changeType === undefined ? '-' : GRADE_CHANGE_TYPE[item.changeType]}</Td>
      <Td wrap>{item.reason ?? '-'}</Td>
    </TableRow>
  );
}

function met(value: boolean | undefined): string {
  return value === true ? '충족' : '미충족';
}

function ProgressLines({ progress }: { progress: GradeProgress }) {
  const { next, nextMet } = progress;
  if (next === undefined || next === null) {
    return null;
  }
  const rating =
    progress.avgRating === null || progress.avgRating === undefined
      ? '평가 없음'
      : formatRating(progress.avgRating);
  return (
    <List>
      <ListItem
        label={`최근 1년 완료 ${progress.completedCount} / ${next.minCompleted}건 ${met(nextMet?.completed)}`}
      />
      {next.minRating !== undefined && next.minRating !== null && (
        <ListItem
          label={`최근 1년 평점 ${rating} / ${formatRating(next.minRating)} 이상 ${met(nextMet?.rating)}`}
        />
      )}
      {next.maxPenalty !== undefined && next.maxPenalty !== null && (
        <ListItem
          label={`최근 90일 감점 ${progress.penalty} / ${next.maxPenalty} 이하 ${met(nextMet?.penalty)}`}
        />
      )}
    </List>
  );
}

function GradeProgressArea() {
  const progress = useGradeProgress();
  return (
    <QueryArea query={progress}>
      {(data) => {
        const lockedUntil = data.gradeLockedUntil;
        return (
          <VStack gap={3}>
            <Text type="body" weight="bold">
              {data.next
                ? `다음 등급 ${gradeLabel(data.next.gradeCode)}까지`
                : '가장 높은 등급이에요.'}
            </Text>
            <ProgressLines progress={data} />
            <Text type="body" size="sm" color="secondary">
              등급은 매일 새벽에 다시 계산해요. 최근 1년 실적과 최근 90일 감점으로 정해요.
            </Text>
            <Text type="body" size="sm" color="secondary">
              완료는 함께 일한 회원 수로 세요. 가입한 지 7일이 안 된 회원과 한 일과 그 회원이 남긴
              평가는 빼요.
            </Text>
            {typeof lockedUntil === 'string' && lockedUntil >= todayKst() && (
              <Text type="body" size="sm" color="secondary">
                {`관리자가 지정한 등급이라 ${lockedUntil}까지 바뀌지 않아요.`}
              </Text>
            )}
          </VStack>
        );
      }}
    </QueryArea>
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

  return (
    <QueryArea query={history}>
      {(data) => {
        const items = data.content ?? [];
        if ((data.totalElements ?? items.length) === 0) {
          return <EmptyState message="등급 변경 이력이 없어요." />;
        }
        return (
          <ListBusy busy={history.isPlaceholderData}>
            <VStack gap={4}>
              <Table columns={HISTORY_COLUMNS}>
                {items.map((item, index) => (
                  <HistoryRow key={item.id ?? index} item={item} />
                ))}
              </Table>
              <Pagination page={page} totalPages={data.totalPages ?? 0} onChange={changePage} />
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

export function GradeSection({ me }: { me: Me }) {
  const lockedUntil = me.gradeLockedUntil;
  return (
    <VStack gap={6}>
      <HStack gap={3} align="center">
        <GradeToken code={me.gradeCode} />
        {typeof lockedUntil === 'string' && lockedUntil >= todayKst() && (
          <Text type="body" size="sm" color="secondary">{`${lockedUntil}까지 관리자 지정`}</Text>
        )}
      </HStack>
      <GradeProgressArea />
      <GradeHistory />
    </VStack>
  );
}
