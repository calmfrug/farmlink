import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  useAcceptOffer,
  useDeclineOffer,
  useReceivedOffers,
  type JobOffer,
} from '../../api/hooks/useOffers';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { ButtonLink } from '../../components/ButtonLink';
import { Chips } from '../../components/Chips';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pay } from '../../components/Pay';
import { Rating } from '../../components/Rating';
import { StatusTag } from '../../components/StatusTag';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDays } from '../../lib/date';
import { OFFER_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema<'/api/offers/received'> = {
  fields: { status: { kind: 'oneOf', values: Object.keys(OFFER_STATUS) } },
};

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(OFFER_STATUS).map(([value, { label }]) => ({ value, label })),
];

type Pending = { kind: 'accept' | 'decline'; item: JobOffer } | null;

function AcceptModal({ item, onClose }: { item: JobOffer; onClose: () => void }) {
  const accept = useAcceptOffer();
  return (
    <Modal
      title="이 제안을 수락할까요?"
      description={`${formatMonthDays(item.workDates)} 근무가 바로 확정돼요. 확정되면 내 지원에서 구인자 연락처를 볼 수 있어요. 근로계약서는 일을 시작하기 전에 두 분이 직접 작성해 주세요.`}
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
  if (item.status === 'ACCEPTED') {
    return (
      <footer>
        <ButtonLink to="/my/applications" variant="secondary">
          내 지원에서 보기
        </ButtonLink>
      </footer>
    );
  }
  if (item.status !== 'OFFERED') {
    return null;
  }
  return (
    <footer>
      <Button variant="secondary" size="lg" onClick={() => onAction({ kind: 'decline', item })}>
        거절
      </Button>
      <Button
        size="lg"
        disabled={!item.acceptable}
        onClick={() => onAction({ kind: 'accept', item })}
      >
        수락
      </Button>
      {!item.acceptable && <p className="sub">지금은 수락할 수 없어요.</p>}
    </footer>
  );
}

function OfferCard({ item, onAction }: { item: JobOffer; onAction: (pending: Pending) => void }) {
  const { job, poster } = item;
  return (
    <li className={item.status === 'OFFERED' ? 'card offer-waiting' : 'card'}>
      <header>
        {poster != null && (
          <p>
            <b>{poster.name}</b> <GradeToken code={poster.gradeCode} />{' '}
            {typeof poster.avgRating === 'number' && <Rating value={poster.avgRating} />}
          </p>
        )}
        <StatusTag {...OFFER_STATUS[item.status]} />
      </header>
      {item.message != null && <Lines text={item.message} />}
      <h2>
        <Link to={`/jobs/${job.id}`}>{job.title}</Link>
      </h2>
      <ul className="row-note">
        <li>{job.regionName}</li>
        <li>{`제안한 날짜 ${formatMonthDays(item.workDates)}`}</li>
        {item.workDates.join() !== job.workDates.join() && (
          <li>{`전체 작업일 ${formatMonthDays(job.workDates)}`}</li>
        )}
        <li>{`${formatDateTime(item.offeredAt)}에 받음`}</li>
      </ul>
      <Pay job={job} />
      <OfferActions item={item} onAction={onAction} />
    </li>
  );
}

function OfferList({
  params,
  filtered,
  page,
  onPage,
}: {
  params: QueryValues<'/api/offers/received'>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const offers = useReceivedOffers(params);
  const [pending, setPending] = useState<Pending>(null);
  return (
    <QueryArea query={offers} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return (
            <EmptyState message={filtered ? '조건에 맞는 제안이 없어요.' : '받은 제안이 없어요.'} />
          );
        }
        const close = () => setPending(null);
        return (
          <ListBusy busy={offers.isPlaceholderData}>
            <VStack gap={4}>
              {data.content.length > 0 && (
                <ul className="offers" aria-label="받은 제안">
                  {data.content.map((item) => (
                    <OfferCard key={item.id} item={item} onAction={setPending} />
                  ))}
                </ul>
              )}
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
              {pending?.kind === 'accept' && <AcceptModal item={pending.item} onClose={close} />}
              {pending?.kind === 'decline' && <DeclineModal item={pending.item} onClose={close} />}
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

export function ReceivedOffersPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader title="받은 제안" />
      <Chips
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
