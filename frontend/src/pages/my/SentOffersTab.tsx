import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useCancelOffer, useJobOffers, type JobOffer } from '../../api/hooks/useOffers';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDays } from '../../lib/date';
import { formatRating, ratingDetail } from '../../lib/format';
import { CANCELED_BY, OFFER_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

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

function WorkerName({ item }: { item: JobOffer }) {
  const { worker } = item;
  if (worker === null || worker === undefined) {
    return <>-</>;
  }
  return <Link href={`/members/${worker.id}`}>{worker.name}</Link>;
}

function SentOfferStatus({ item }: { item: JobOffer }) {
  return (
    <VStack gap={1}>
      <Badge {...OFFER_STATUS[item.status]} />
      {item.status === 'CANCELED' && item.canceledBy != null && (
        <Text as="p" color="secondary">
          {CANCELED_BY[item.canceledBy]}
        </Text>
      )}
    </VStack>
  );
}

function CancelOfferAction({
  item,
  onCancel,
}: {
  item: JobOffer;
  onCancel: (item: JobOffer) => void;
}) {
  if (item.status !== 'OFFERED') {
    return null;
  }
  return (
    <Button variant="outline" size="sm" onClick={() => onCancel(item)}>
      철회
    </Button>
  );
}

function OfferRow({ item, onCancel }: { item: JobOffer; onCancel: (item: JobOffer) => void }) {
  const { worker } = item;
  return (
    <TableRow>
      <Td>
        <WorkerName item={item} />
      </Td>
      <Td>
        <GradeToken code={worker?.gradeCode} />
      </Td>
      <Td numeric>{formatRating(worker?.avgRating)}</Td>
      <Td align="end">{worker?.completedCount ?? 0}</Td>
      <Td align="end">{worker?.noShowCount90d ?? 0}</Td>
      <Td wrap>
        <Lines text={item.message ?? '-'} />
      </Td>
      <Td>{formatMonthDays(item.workDates)}</Td>
      <Td numeric>{formatDateTime(item.offeredAt)}</Td>
      <Td>
        <SentOfferStatus item={item} />
      </Td>
      <Td>
        <CancelOfferAction item={item} onCancel={onCancel} />
      </Td>
    </TableRow>
  );
}

function OfferItem({ item, onCancel }: { item: JobOffer; onCancel: (item: JobOffer) => void }) {
  const { worker } = item;
  return (
    <MobileListItem
      title={
        worker == null ? null : (
          <>
            <Link href={`/members/${worker.id}`} color="primary" weight="bold">
              {worker.name}
            </Link>
            <GradeToken code={worker.gradeCode} />
          </>
        )
      }
      status={<Badge {...OFFER_STATUS[item.status]} />}
      details={[
        ratingDetail(worker?.avgRating),
        `완료 ${worker?.completedCount ?? 0}`,
        `노쇼 ${worker?.noShowCount90d ?? 0}`,
        formatMonthDays(item.workDates),
        item.message == null ? null : (
          <Lines text={item.message} type="body" size="sm" color="secondary" />
        ),
        item.status === 'CANCELED' && item.canceledBy != null
          ? `${CANCELED_BY[item.canceledBy]} 취소`
          : null,
      ]}
      actions={
        item.status === 'OFFERED' ? <CancelOfferAction item={item} onCancel={onCancel} /> : null
      }
    />
  );
}

export function SentOffersTab({ jobId, label }: { jobId: number; label: string }) {
  const [search] = useSearchParams();
  const query = parseListQuery(search, { fields: {} });
  const request = toApiRequest(query, { fields: {} });
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const offers = useJobOffers(jobId, params);
  const narrow = useMediaQuery('(max-width: 820px)');
  const [canceling, setCanceling] = useState<JobOffer | null>(null);
  const changePage = usePageChange();

  return (
    <QueryArea query={offers} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return (
            <EmptyState
              message="보낸 제안이 없어요."
              link={{ to: '/seekers', label: '작업자 찾기' }}
            />
          );
        }
        return (
          <ListBusy busy={offers.isPlaceholderData}>
            <VStack gap={4}>
              {narrow ? (
                <MobileList label={label}>
                  {data.content.map((item) => (
                    <OfferItem key={item.id} item={item} onCancel={setCanceling} />
                  ))}
                </MobileList>
              ) : (
                <Table columns={COLUMNS}>
                  {data.content.map((item) => (
                    <OfferRow key={item.id} item={item} onCancel={setCanceling} />
                  ))}
                </Table>
              )}
              <HStack justify="center">
                <Pagination page={query.page} totalPages={data.totalPages} onChange={changePage} />
              </HStack>
              {canceling !== null && (
                <CancelModal item={canceling} onClose={() => setCanceling(null)} />
              )}
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}
