import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useFavoriteWorkers,
  useRefreshFavoriteWorkers,
  useRemoveFavoriteWorker,
  type FavoriteWorker,
  type FavoriteWorkersParams,
} from '../../api/hooks/useFavoriteWorkers';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { GradeToken } from '../../components/GradeToken';
import { ListBusy } from '../../components/ListBusy';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { Modal } from '../../components/Modal';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { Table, Td } from '../../components/Table';
import { OfferModal } from '../../components/seeker/OfferModal';
import { formatRating, ratingDetail } from '../../lib/format';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const SCHEMA: ListSchema = { fields: {} };

const COLUMNS = [
  '이름',
  '등급',
  '평점',
  { label: '완료', align: 'end' },
  { label: '노쇼', align: 'end' },
  { label: '함께 일한 횟수', align: 'end' },
  '마지막으로 일한 날',
  '상태',
  '관리',
] as const;

type OfferWorker = { workerId: number; workerName: string };

function statusText(status: FavoriteWorker['workerStatus']): string | null {
  if (status === 'SUSPENDED') {
    return '정지';
  }
  if (status === 'WITHDRAWN') {
    return '탈퇴';
  }
  return null;
}

function WorkerName({ item, weight }: { item: FavoriteWorker; weight?: 'bold' }) {
  if (item.workerStatus === 'WITHDRAWN') {
    return <Text weight={weight}>{item.worker.name}</Text>;
  }
  return (
    <Link
      href={`/members/${item.worker.id}`}
      color={weight === 'bold' ? 'primary' : undefined}
      weight={weight}
    >
      {item.worker.name}
    </Link>
  );
}

function WorkerActions({
  item,
  onOffer,
  onRemove,
}: {
  item: FavoriteWorker;
  onOffer: (worker: OfferWorker) => void;
  onRemove: (item: FavoriteWorker) => void;
}) {
  return (
    <>
      <Button
        variant="secondary"
        size="sm"
        disabled={!item.offerable}
        onClick={() => onOffer({ workerId: item.worker.id, workerName: item.worker.name })}
      >
        일 제안 보내기
      </Button>
      {!item.offerable && (
        <Text type="body" size="sm" color="secondary">
          지금은 제안할 수 없어요.
        </Text>
      )}
      <Button variant="outline" size="sm" onClick={() => onRemove(item)}>
        빼기
      </Button>
    </>
  );
}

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
  const status = statusText(item.workerStatus);
  return (
    <TableRow>
      <Td>
        <WorkerName item={item} />
      </Td>
      <Td>
        <GradeToken code={item.worker.gradeCode} />
      </Td>
      <Td numeric>{formatRating(item.worker.avgRating)}</Td>
      <Td align="end">{item.worker.completedCount}</Td>
      <Td align="end">{item.worker.noShowCount90d}</Td>
      <Td align="end">{`${item.togetherCount}회`}</Td>
      <Td>{item.lastWorkedOn}</Td>
      <Td>{status}</Td>
      <Td>
        <HStack gap={2} align="center" wrap="wrap">
          <WorkerActions item={item} onOffer={onOffer} onRemove={onRemove} />
        </HStack>
      </Td>
    </TableRow>
  );
}

function FavoriteWorkerItem({
  item,
  onOffer,
  onRemove,
}: {
  item: FavoriteWorker;
  onOffer: (worker: OfferWorker) => void;
  onRemove: (item: FavoriteWorker) => void;
}) {
  const status = statusText(item.workerStatus);
  return (
    <MobileListItem
      title={
        <>
          <WorkerName item={item} weight="bold" />
          <GradeToken code={item.worker.gradeCode} />
        </>
      }
      status={
        status === null ? undefined : (
          <Text type="body" size="sm">
            {status}
          </Text>
        )
      }
      details={[
        ratingDetail(item.worker.avgRating),
        `완료 ${item.worker.completedCount}`,
        `노쇼 ${item.worker.noShowCount90d}`,
        `함께 일한 횟수 ${item.togetherCount}회`,
        `마지막으로 일한 날 ${item.lastWorkedOn}`,
      ]}
      actions={<WorkerActions item={item} onOffer={onOffer} onRemove={onRemove} />}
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
  params: FavoriteWorkersParams;
  page: number;
  onPage: (page: number) => void;
  onOffer: (worker: OfferWorker) => void;
  onRemove: (item: FavoriteWorker) => void;
}) {
  const workers = useFavoriteWorkers(params);
  const narrow = useMediaQuery('(max-width: 820px)');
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
              {narrow ? (
                <MobileList label="다시 부르기">
                  {data.content.map((item) => (
                    <FavoriteWorkerItem
                      key={item.worker.id}
                      item={item}
                      onOffer={onOffer}
                      onRemove={onRemove}
                    />
                  ))}
                </MobileList>
              ) : (
                <Table columns={COLUMNS}>
                  {data.content.map((item) => (
                    <FavoriteWorkerRow
                      key={item.worker.id}
                      item={item}
                      onOffer={onOffer}
                      onRemove={onRemove}
                    />
                  ))}
                </Table>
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

export function FavoriteWorkersPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const [offer, setOffer] = useState<OfferWorker | null>(null);
  const [removing, setRemoving] = useState<FavoriteWorker | null>(null);
  const refresh = useRefreshFavoriteWorkers();

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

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
