import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useCancelOffer, useJobOffers, type JobOffer } from '../../api/hooks/useOffers';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { NoteLine, Row, RowList } from '../../components/RowList';
import { StatusTag } from '../../components/StatusTag';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Modal } from '../../components/Modal';
import { formatMonthDays, formatRecentTime } from '../../lib/date';
import { CANCELED_BY, OFFER_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { PersonName, personNotesOf } from './personRow';
import { Lines } from '../../components/Lines';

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
    <Row
      level={3}
      title={worker == null ? '-' : <PersonName person={worker} />}
      note={worker == null ? undefined : personNotesOf(worker)}
      detail={
        <>
          <NoteLine
            notes={[
              `${formatMonthDays(item.workDates)}에 와 달라고 했어요`,
              formatRecentTime(item.offeredAt),
              ...(item.status === 'CANCELED' && item.canceledBy != null
                ? [`${CANCELED_BY[item.canceledBy]} 취소`]
                : []),
            ]}
          />
          {item.message != null && <Lines text={item.message} color="secondary" />}
        </>
      }
      end={
        <>
          <StatusTag {...OFFER_STATUS[item.status]} />
          {item.status === 'OFFERED' && (
            <Button variant="secondary" onClick={() => onCancel(item)}>
              철회
            </Button>
          )}
        </>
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
              <RowList label={label}>
                {data.content.map((item) => (
                  <OfferRow key={item.id} item={item} onCancel={setCanceling} />
                ))}
              </RowList>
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
