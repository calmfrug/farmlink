import { Card } from '@astryxdesign/core/Card';
import { Grid } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';
import { Badge } from '../../components/Badge';
import { APPLICATION_STATUS, JOB_STATUS } from '../../lib/labels';

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'] as const;
const SELECTED = new Set([16, 17, 18]);
const MONTH_CELLS = [
  ...['b1', 'b2'],
  ...Array.from({ length: 26 }, (_, index) => index + 1),
] as const;
const WEEK_CELLS = Array.from({ length: 14 }, (_, index) => index + 13);

export function Stage({
  isCompact,
  isRoomy = false,
  children,
}: {
  isCompact: boolean;
  isRoomy?: boolean;
  children: ReactNode;
}) {
  return (
    <Card
      aria-hidden="true"
      variant="muted"
      padding={isCompact ? 5 : isRoomy ? 10 : 8}
      width="100%"
    >
      {children}
    </Card>
  );
}

export function JobCard() {
  return (
    <Card>
      <VStack gap={3}>
        <HStack justify="between" align="center" gap={2}>
          <Text weight="bold" type="large">
            사과 수확 일손 구합니다
          </Text>
          <Badge {...JOB_STATUS.OPEN} />
        </HStack>
        <Text color="secondary">경북 청송, 사과, 수확, 12/16 외 2일</Text>
        <HStack justify="between" align="center" gap={2}>
          <Text weight="bold" type="large" hasTabularNumbers>
            130,000원
          </Text>
          <Text color="secondary" hasTabularNumbers>
            남은 2/3명
          </Text>
        </HStack>
        <Card variant="green" padding={2}>
          <Text weight="bold" display="block" justify="center">
            지원하기
          </Text>
        </Card>
      </VStack>
    </Card>
  );
}

export function CalendarCard({ hasWholeMonth }: { hasWholeMonth: boolean }) {
  const cells = hasWholeMonth ? MONTH_CELLS : WEEK_CELLS;
  return (
    <Card>
      <VStack gap={3}>
        <HStack justify="between" align="center" gap={2}>
          <Text weight="bold">2026년 12월</Text>
          <Text color="secondary">작업일 선택</Text>
        </HStack>
        <Grid columns={7} gap={1} justify="center">
          {WEEKDAYS.map((weekday) => (
            <Text key={weekday} color="secondary" weight="bold">
              {weekday}
            </Text>
          ))}
          {cells.map((cell) =>
            typeof cell === 'string' ? (
              <Text key={cell}> </Text>
            ) : (
              <Text
                key={cell}
                hasTabularNumbers
                {...(SELECTED.has(cell) ? { weight: 'bold', color: 'accent' } : {})}
              >
                {cell}
              </Text>
            ),
          )}
        </Grid>
        {!hasWholeMonth && <Text color="secondary">고른 날 3일 (12/16, 12/17, 12/18)</Text>}
      </VStack>
    </Card>
  );
}

function PreviewRow({ label, value }: { label: string; value: string }) {
  return (
    <HStack justify="between" align="center" gap={2}>
      <Text color="secondary">{label}</Text>
      <Text weight="bold" hasTabularNumbers>
        {value}
      </Text>
    </HStack>
  );
}

function RowsCard({
  rows,
  notice,
}: {
  rows: readonly (readonly [string, string])[];
  notice: string;
}) {
  return (
    <Card>
      <VStack gap={3}>
        {rows.map(([label, value]) => (
          <PreviewRow key={label} label={label} value={value} />
        ))}
        <Card variant="green" padding={2}>
          <Text weight="bold" color="accent">
            {notice}
          </Text>
        </Card>
      </VStack>
    </Card>
  );
}

export function PostCard() {
  return (
    <RowsCard
      notice="공고가 게시됐어요"
      rows={[
        ['작업일', '12/16, 12/17, 12/18'],
        ['일당', '130,000원'],
        ['모집 인원', '3명'],
      ]}
    />
  );
}

export function SettlementCard() {
  return (
    <RowsCard
      notice="정산을 확인했어요"
      rows={[
        ['출근 기록', '12/16 확인'],
        ['정산 금액', '130,000원'],
        ['지급일', '2026-12-19'],
      ]}
    />
  );
}

export function AppliedCard() {
  return (
    <Card>
      <HStack justify="between" align="center" gap={2}>
        <Text weight="bold">지원했어요</Text>
        <Badge {...APPLICATION_STATUS.APPLIED} />
      </HStack>
    </Card>
  );
}
