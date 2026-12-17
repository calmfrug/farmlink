import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useCancelOffer, useJobOffers, type JobOffer } from '../../api/hooks/useOffers';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDays } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { CANCELED_BY, OFFER_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest } from '../../lib/listParams';

const COLUMNS = [
  '이름',
  '등급',
  '평점',
  { label: '완료', align: 'end' },
  { label: '노쇼', align: 'end' },
  '남긴 말',
  '제안한 날짜',
  '제안 시각',
  '상태',
  '처리',
] as const;

function CancelModal({ item, onClose }: { item: JobOffer; onClose: () => void }) {
  const cancel = useCancelOffer();
  return (
    <Modal
      title="제안을 철회할까요?"
      description="철회한 제안은 되돌릴 수 없어요."
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      action={{
        label: '철회',
        destructive: true,
        pending: cancel.isPending,
        onAction: () => cancel.mutate(item.id, { onSettled: onClose }),
      }}
    />
  );
}

function OfferRow({ item, onCancel }: { item: JobOffer; onCancel: (item: JobOffer) => void }) {
  const { worker } = item;
  return (
    <TableRow>
      <Td>
        {worker === null || worker === undefined ? (
          '-'
        ) : (
          <Link href={`/members/${worker.id}`}>{worker.name}</Link>
        )}
      </Td>
      <Td>
        <GradeToken code={worker?.gradeCode} />
      </Td>
      <Td numeric>{formatRating(worker?.avgRating)}</Td>
      <Td align="end">{worker?.completedCount ?? 0}</Td>
      <Td align="end">{worker?.noShowCount90d ?? 0}</Td>
      <Td wrap>{item.message ?? '-'}</Td>
      <Td>{formatMonthDays(item.workDates)}</Td>
      <Td numeric>{formatDateTime(item.offeredAt)}</Td>
      <Td>
        <VStack gap={1}>
          <Badge {...OFFER_STATUS[item.status]} />
          {item.status === 'CANCELED' && item.canceledBy != null && (
            <Text as="p" color="secondary">
              {CANCELED_BY[item.canceledBy]}
            </Text>
          )}
        </VStack>
      </Td>
      <Td>
        {item.status === 'OFFERED' && (
          <Button variant="outline" size="sm" onClick={() => onCancel(item)}>
            철회
          </Button>
        )}
      </Td>
    </TableRow>
  );
}

export function SentOffersTab({ jobId }: { jobId: number }) {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, { fields: {} });
  const request = toApiRequest(query, { fields: {} });
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const offers = useJobOffers(jobId, params);
  const [canceling, setCanceling] = useState<JobOffer | null>(null);

  function changePage(next: number): void {
    setSearch((current) => {
      const updated = new URLSearchParams(current);
      updated.set('page', String(next));
      return updated;
    });
  }

  if (offers.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (offers.isError) {
    return <AreaError error={offers.error} onRetry={() => void offers.refetch()} />;
  }
  if (offers.data.totalElements === 0) {
    return (
      <EmptyState message="보낸 제안이 없어요." link={{ to: '/seekers', label: '작업자 찾기' }} />
    );
  }
  return (
    <ListBusy busy={offers.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {offers.data.content.map((item) => (
            <OfferRow key={item.id} item={item} onCancel={setCanceling} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={query.page} totalPages={offers.data.totalPages} onChange={changePage} />
        </HStack>
        {canceling !== null && <CancelModal item={canceling} onClose={() => setCanceling(null)} />}
      </VStack>
    </ListBusy>
  );
}
