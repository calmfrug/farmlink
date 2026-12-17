import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useAcceptOffer,
  useDeclineOffer,
  useReceivedOffers,
  type JobOffer,
} from '../../api/hooks/useOffers';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { FilterChips } from '../../components/FilterChips';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDays } from '../../lib/date';
import { formatRating, formatWon } from '../../lib/format';
import { OFFER_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(OFFER_STATUS) } },
};

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(OFFER_STATUS).map(([value, { label }]) => ({ value, label })),
];

const COLUMNS = [
  '공고',
  '구인자',
  '작업 기간',
  { label: '일당', align: 'end' },
  '남긴 말',
  '상태',
  '받은 시각',
  '처리',
] as const;

type Pending = { kind: 'accept' | 'decline'; item: JobOffer } | null;

function AcceptModal({ item, onClose }: { item: JobOffer; onClose: () => void }) {
  const accept = useAcceptOffer();
  return (
    <Modal
      title="이 제안을 수락할까요?"
      description={`${formatMonthDays(item.workDates)} 근무가 바로 확정돼요. 확정되면 내 지원에서 구인자 연락처를 볼 수 있어요.`}
      cancelLabel="닫기"
      closeDisabled={accept.isPending}
      onClose={onClose}
      action={{
        label: '수락',
        pending: accept.isPending,
        onAction: () => accept.mutate(item.id, { onSettled: onClose }),
      }}
    />
  );
}

function DeclineModal({ item, onClose }: { item: JobOffer; onClose: () => void }) {
  const decline = useDeclineOffer();
  return (
    <Modal
      title="이 제안을 거절할까요?"
      description="거절하면 이 공고로는 다시 제안을 받지 않아요."
      cancelLabel="닫기"
      closeDisabled={decline.isPending}
      onClose={onClose}
      action={{
        label: '거절',
        destructive: true,
        pending: decline.isPending,
        onAction: () => decline.mutate(item.id, { onSettled: onClose }),
      }}
    />
  );
}

function OfferActions({
  item,
  onAction,
}: {
  item: JobOffer;
  onAction: (pending: Pending) => void;
}) {
  return (
    <>
      {item.status === 'OFFERED' && (
        <>
          <Button
            variant="secondary"
            size="sm"
            disabled={!item.acceptable}
            onClick={() => onAction({ kind: 'accept', item })}
          >
            수락
          </Button>
          {!item.acceptable && <Text color="secondary">지금은 수락할 수 없어요.</Text>}
          <Button variant="outline" size="sm" onClick={() => onAction({ kind: 'decline', item })}>
            거절
          </Button>
        </>
      )}
      {item.status === 'ACCEPTED' && <Link href="/my/applications">내 지원에서 보기</Link>}
    </>
  );
}

function OfferPoster({ item }: { item: JobOffer }) {
  const { poster } = item;
  if (poster === null || poster === undefined) {
    return <>-</>;
  }
  return (
    <>
      <Text>{poster.name}</Text>
      <GradeToken code={poster.gradeCode} />
    </>
  );
}

function OfferRow({ item, onAction }: { item: JobOffer; onAction: (pending: Pending) => void }) {
  const { job, poster } = item;
  return (
    <TableRow>
      <Td wrap>
        <VStack gap={1}>
          <Link href={`/jobs/${job.id}`}>{job.title}</Link>
          <Text as="p" color="secondary">
            {job.regionName}
          </Text>
        </VStack>
      </Td>
      <Td>
        {poster === null || poster === undefined ? (
          '-'
        ) : (
          <HStack gap={2} align="center">
            <Text>{poster.name}</Text>
            <GradeToken code={poster.gradeCode} />
            <Text>{formatRating(poster.avgRating)}</Text>
          </HStack>
        )}
      </Td>
      <Td>
        <VStack gap={1}>
          <Text as="p">{`${job.firstWorkDate}~${job.lastWorkDate}`}</Text>
          <Text as="p" color="secondary">{`제안한 날짜 ${formatMonthDays(item.workDates)}`}</Text>
          {item.workDates.join() !== job.workDates.join() && (
            <Text as="p" color="secondary">{`전체 작업일 ${formatMonthDays(job.workDates)}`}</Text>
          )}
        </VStack>
      </Td>
      <Td align="end">{formatWon(job.dailyWage)}</Td>
      <Td wrap>{item.message ?? '-'}</Td>
      <Td>
        <Badge {...OFFER_STATUS[item.status]} />
      </Td>
      <Td numeric>{formatDateTime(item.offeredAt)}</Td>
      <Td>
        <HStack gap={2} align="center">
          <OfferActions item={item} onAction={onAction} />
        </HStack>
      </Td>
    </TableRow>
  );
}

function OfferItem({ item, onAction }: { item: JobOffer; onAction: (pending: Pending) => void }) {
  const { job, poster } = item;
  return (
    <MobileListItem
      title={
        <Link href={`/jobs/${job.id}`} color="primary" weight="bold">
          {job.title}
        </Link>
      }
      status={<Badge {...OFFER_STATUS[item.status]} />}
      amount={`일당 ${formatWon(job.dailyWage)}`}
      details={[
        `${job.firstWorkDate}~${job.lastWorkDate}`,
        `제안한 날짜 ${formatMonthDays(item.workDates)}`,
        item.workDates.join() !== job.workDates.join()
          ? `전체 작업일 ${formatMonthDays(job.workDates)}`
          : null,
        poster === null || poster === undefined ? null : (
          <HStack gap={2} align="center" wrap="wrap">
            <OfferPoster item={item} />
          </HStack>
        ),
        item.message,
      ]}
      actions={
        item.status === 'OFFERED' || item.status === 'ACCEPTED' ? (
          <OfferActions item={item} onAction={onAction} />
        ) : null
      }
    />
  );
}

function OfferList({
  params,
  filtered,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const offers = useReceivedOffers(params);
  const narrow = useMediaQuery('(max-width: 820px)');
  const [pending, setPending] = useState<Pending>(null);
  if (offers.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (offers.isError) {
    return <AreaError error={offers.error} onRetry={() => void offers.refetch()} />;
  }
  if (offers.data.totalElements === 0) {
    return <EmptyState message={filtered ? '조건에 맞는 제안이 없어요.' : '받은 제안이 없어요.'} />;
  }
  const close = () => setPending(null);
  return (
    <ListBusy busy={offers.isPlaceholderData}>
      <VStack gap={4}>
        {narrow ? (
          <MobileList label="받은 제안">
            {offers.data.content.map((item) => (
              <OfferItem key={item.id} item={item} onAction={setPending} />
            ))}
          </MobileList>
        ) : (
          <Table columns={COLUMNS}>
            {offers.data.content.map((item) => (
              <OfferRow key={item.id} item={item} onAction={setPending} />
            ))}
          </Table>
        )}
        <HStack justify="center">
          <Pagination page={page} totalPages={offers.data.totalPages} onChange={onPage} />
        </HStack>
        {pending?.kind === 'accept' && <AcceptModal item={pending.item} onClose={close} />}
        {pending?.kind === 'decline' && <DeclineModal item={pending.item} onClose={close} />}
      </VStack>
    </ListBusy>
  );
}

export function ReceivedOffersPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <Page>
      <PageHeader title="받은 제안" />
      <FilterChips
        label="상태"
        options={STATUS_OPTIONS}
        value={query.values.status ?? ''}
        onChange={(status) => setSearch(changeFilters(search, { status }))}
      />
      {request.kind === 'ready' && (
        <OfferList
          params={Object.fromEntries(request.params)}
          filtered={query.values.status !== undefined}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
