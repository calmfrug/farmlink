import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  useAcceptOffer,
  useDeclineOffer,
  useReceivedOffers,
  type JobOffer,
} from '../../api/hooks/useOffers';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { FilterChips } from '../../components/FilterChips';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK, PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDays } from '../../lib/date';
import { formatRating, formatWon } from '../../lib/format';
import { OFFER_STATUS, gradeBadge } from '../../lib/labels';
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
  '일당',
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
      actions={
        <Button
          pending={accept.isPending}
          className="flex-1"
          disabled={accept.isPending}
          onClick={() => accept.mutate(item.id, { onSettled: onClose })}
        >
          수락
        </Button>
      }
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
      actions={
        <Button
          pending={decline.isPending}
          variant="danger"
          className="flex-1"
          disabled={decline.isPending}
          onClick={() => decline.mutate(item.id, { onSettled: onClose })}
        >
          거절
        </Button>
      }
    />
  );
}

function OfferRow({ item, onAction }: { item: JobOffer; onAction: (pending: Pending) => void }) {
  const { job, poster } = item;
  return (
    <tr>
      <Td>
        <Link to={`/jobs/${job.id}`} className={LINK}>
          {job.title}
        </Link>
        <p className="text-fg-neutral-muted">{job.regionName}</p>
      </Td>
      <Td>
        {poster === null || poster === undefined ? (
          '-'
        ) : (
          <div className="flex flex-wrap items-center gap-2">
            <span>{poster.name}</span>
            <Badge {...gradeBadge(poster.gradeCode)} />
            <span className="tabular-nums">{formatRating(poster.avgRating)}</span>
          </div>
        )}
      </Td>
      <Td>
        <p>{`${job.firstWorkDate}~${job.lastWorkDate}`}</p>
        <p className="text-fg-neutral-muted">{`제안한 날짜 ${formatMonthDays(item.workDates)}`}</p>
        {item.workDates.join() !== job.workDates.join() && (
          <p className="text-fg-neutral-muted">{`전체 작업일 ${formatMonthDays(job.workDates)}`}</p>
        )}
      </Td>
      <Td>{formatWon(job.dailyWage)}</Td>
      <Td>{item.message ?? '-'}</Td>
      <Td>
        <Badge {...OFFER_STATUS[item.status]} />
      </Td>
      <Td>{formatDateTime(item.offeredAt)}</Td>
      <Td>
        <div className="flex flex-wrap items-center gap-2">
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
              {!item.acceptable && (
                <span className="text-fg-neutral-muted">지금은 수락할 수 없어요.</span>
              )}
              <Button
                variant="outline"
                size="sm"
                onClick={() => onAction({ kind: 'decline', item })}
              >
                거절
              </Button>
            </>
          )}
          {item.status === 'ACCEPTED' && (
            <Link to="/my/applications" className={LINK}>
              내 지원에서 보기
            </Link>
          )}
        </div>
      </Td>
    </tr>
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
    <div className="flex flex-col gap-4">
      <Table columns={COLUMNS}>
        {offers.data.content.map((item) => (
          <OfferRow key={item.id} item={item} onAction={setPending} />
        ))}
      </Table>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={offers.data.totalPages} onChange={onPage} />
      </div>
      {pending?.kind === 'accept' && <AcceptModal item={pending.item} onClose={close} />}
      {pending?.kind === 'decline' && <DeclineModal item={pending.item} onClose={close} />}
    </div>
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
    <div className={PAGE}>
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
    </div>
  );
}
