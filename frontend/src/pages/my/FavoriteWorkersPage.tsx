import { HStack, VStack } from '@astryxdesign/core/Layout';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useFavoriteWorkers,
  useRefreshFavoriteWorkers,
  useRemoveFavoriteWorker,
  type FavoriteWorker,
} from '../../api/hooks/useFavoriteWorkers';
import type { QueryValues } from '../../api/paths';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { GradeToken } from '../../components/GradeToken';
import { ListBusy } from '../../components/ListBusy';
import { Modal } from '../../components/Modal';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { QueryArea } from '../../components/QueryArea';
import { Row, RowList } from '../../components/RowList';
import { OfferModal } from '../../components/seeker/OfferModal';
import { formatPastDay } from '../../lib/date';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { PersonName, personNotesOf } from './personRow';

const SCHEMA: ListSchema<'/api/favorite-workers'> = { fields: {} };

type OfferWorker = { workerId: number; workerName: string };

const BLOCKED_REASON: Readonly<Record<FavoriteWorker['workerStatus'], string>> = {
  ACTIVE: '',
  SUSPENDED: ' (정지)',
  WITHDRAWN: ' (탈퇴)',
};

function RemoveModal({ item, onClose }: { item: FavoriteWorker; onClose: () => void }) {
  const remove = useRemoveFavoriteWorker();
  return (
    <Modal
      title="다시 부르기에서 뺄까요?"
      description="빼도 작업자에게 알림이 가지 않아요. 나중에 다시 담을 수 있어요."
      cancelLabel="닫기"
      closeDisabled={remove.isPending}
      onClose={onClose}
      action={{
        label: '빼기',
        destructive: true,
        pending: remove.isPending,
        onAction: () => remove.mutate(item.worker.id, { onSettled: onClose }),
      }}
    />
  );
}

function FavoriteWorkerRow({
  item,
  onOffer,
  onRemove,
}: {
  item: FavoriteWorker;
  onOffer: (worker: OfferWorker) => void;
  onRemove: (item: FavoriteWorker) => void;
}) {
  const { worker, workerStatus, offerable } = item;
  const blockedId = `favorite-blocked-${worker.id}`;
  return (
    <Row
      start={
        <p className="together">
          <VisuallyHidden>함께 일한 횟수 </VisuallyHidden>
          <strong>{item.togetherCount}</strong>회
        </p>
      }
      title={
        workerStatus === 'WITHDRAWN' ? (
          <>
            {worker.name} <GradeToken code={worker.gradeCode} />
          </>
        ) : (
          <PersonName person={worker} />
        )
      }
      note={[
        ...personNotesOf(worker),
        `마지막으로 ${formatPastDay(item.lastWorkedOn)}에 함께 일함`,
      ]}
      detail={
        !offerable && (
          <p id={blockedId}>{`지금은 제안할 수 없어요.${BLOCKED_REASON[workerStatus]}`}</p>
        )
      }
      end={
        <>
          <Button variant="ghost" size="lg" onClick={() => onRemove(item)}>
            빼기
          </Button>
          <Button
            size="lg"
            disabled={!offerable}
            aria-describedby={offerable ? undefined : blockedId}
            onClick={() => onOffer({ workerId: worker.id, workerName: worker.name })}
          >
            일 제안 보내기
          </Button>
        </>
      }
    />
  );
}

function FavoriteWorkerList({
  params,
  page,
  onPage,
  onOffer,
  onRemove,
}: {
  params: QueryValues<'/api/favorite-workers'>;
  page: number;
  onPage: (page: number) => void;
  onOffer: (worker: OfferWorker) => void;
  onRemove: (item: FavoriteWorker) => void;
}) {
  const workers = useFavoriteWorkers(params);
  return (
    <QueryArea query={workers} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return (
            <EmptyState message="담은 작업자가 없어요. 함께 일을 마친 작업자의 프로필에서 담을 수 있어요." />
          );
        }
        return (
          <ListBusy busy={workers.isPlaceholderData}>
            <VStack gap={4}>
              <RowList label="다시 부르기">
                {data.content.map((item) => (
                  <FavoriteWorkerRow
                    key={item.worker.id}
                    item={item}
                    onOffer={onOffer}
                    onRemove={onRemove}
                  />
                ))}
              </RowList>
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

export function FavoriteWorkersPage() {
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const [offer, setOffer] = useState<OfferWorker | null>(null);
  const [removing, setRemoving] = useState<FavoriteWorker | null>(null);
  const refresh = useRefreshFavoriteWorkers();
  const changePage = usePageChange();

  function closeOffer(): void {
    setOffer(null);
    refresh();
  }

  return (
    <Page>
      <PageHeader title="다시 부르기" />
      {request.kind === 'ready' && (
        <FavoriteWorkerList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
          onOffer={setOffer}
          onRemove={setRemoving}
        />
      )}
      {removing !== null && <RemoveModal item={removing} onClose={() => setRemoving(null)} />}
      {offer !== null && (
        <OfferModal
          target={{
            kind: 'worker',
            workerId: offer.workerId,
            workerName: offer.workerName,
          }}
          onClose={closeOffer}
        />
      )}
    </Page>
  );
}
