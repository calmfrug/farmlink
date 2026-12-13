import { useState } from 'react';
import { useParams, useSearchParams } from 'react-router-dom';
import { useMemberProfile, useMemberReviews } from '../../api/hooks/useReviews';
import type { MemberProfileView } from '../../api/hooks/useReviews';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { ReportModal } from '../../components/ReportModal';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { CARD, PAGE } from '../../components/styles';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { formatDateTime } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatRating } from '../../lib/format';
import { gradeBadge } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { isEntityId } from '../../lib/ids';

const SCHEMA: ListSchema = { fields: {} };

function MemberNotFound() {
  return <StatusPage title="회원을 찾을 수 없어요." link={{ to: '/jobs', label: '목록으로' }} />;
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex flex-col gap-1">
      <dt className="text-[13px] font-medium leading-[18px] text-fg-neutral-subtle">{label}</dt>
      <dd className="text-2xl font-bold tabular-nums text-fg-neutral">{value}</dd>
    </div>
  );
}

function Summary({ profile, mine }: { profile: MemberProfileView; mine: boolean }) {
  const [reporting, setReporting] = useState(false);
  return (
    <section aria-label="회원 요약" className="flex flex-col gap-6">
      <PageHeader
        title={profile.name}
        badge={<Badge {...gradeBadge(profile.gradeCode)} />}
        action={
          !mine && (
            <Button variant="outline" size="sm" onClick={() => setReporting(true)}>
              신고하기
            </Button>
          )
        }
      />
      <div className={CARD}>
        <dl className="grid grid-cols-2 gap-4 md:grid-cols-4">
          <Stat label="평균 평점" value={formatRating(profile.avgRating)} />
          <Stat label="받은 평가" value={`${profile.reviewCount}건`} />
          <Stat label="완료한 근무" value={`${profile.completedCount}건`} />
          <Stat label="최근 90일 노쇼" value={`${profile.noShowCount90d}일`} />
        </dl>
      </div>
      {reporting && <ReportModal targetId={profile.id} onClose={() => setReporting(false)} />}
    </section>
  );
}

function Reviews({ id }: { id: number }) {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const reviews = useMemberReviews(id, params);
  if (reviews.isPending) {
    return <SkeletonRows rows={3} />;
  }
  if (reviews.isError) {
    return <AreaError error={reviews.error} onRetry={() => void reviews.refetch()} />;
  }
  if (reviews.data.totalElements === 0) {
    return <EmptyState message="받은 평가가 없어요." />;
  }
  return (
    <div className="flex flex-col gap-4">
      <ul
        aria-label="받은 평가"
        className="flex flex-col divide-y divide-[var(--seed-color-stroke-neutral-muted)] overflow-hidden rounded-2xl bg-bg-layer-default"
      >
        {reviews.data.content.map((review) => (
          <li key={review.id} className="flex flex-col gap-1 p-4">
            <div className="flex items-start justify-between gap-3 text-sm">
              <span className="flex flex-wrap items-baseline gap-2">
                <span className="font-bold text-fg-neutral">{review.reviewerName}</span>
                <span className="text-[13px] text-fg-neutral-subtle">
                  {formatDateTime(review.createdAt)}
                </span>
              </span>
              <span className="text-fg-neutral">{`★ ${review.rating}`}</span>
            </div>
            {review.comment !== null && <p className="text-sm text-fg-neutral">{review.comment}</p>}
          </li>
        ))}
      </ul>
      <div className="flex justify-center">
        <Pagination
          page={query.page}
          totalPages={reviews.data.totalPages}
          onChange={(next) =>
            setSearch((current) => {
              const nextSearch = new URLSearchParams(current);
              nextSearch.set('page', String(next));
              return nextSearch;
            })
          }
        />
      </div>
    </div>
  );
}

function MemberContent({ id }: { id: number }) {
  const profile = useMemberProfile(id);
  const auth = useAuth();
  if (profile.isPending || auth.status !== 'member') {
    return <SkeletonRows rows={4} />;
  }
  if (profile.isError) {
    if (errorView(profile.error, 'query').display === 'notFound') {
      return <MemberNotFound />;
    }
    return <AreaError error={profile.error} onRetry={() => void profile.refetch()} />;
  }
  return (
    <>
      <div className="flex flex-col gap-10">
        <Summary profile={profile.data} mine={profile.data.id === auth.me.id} />
        <div className="flex flex-col gap-4">
          <h2 className="text-xl font-bold text-fg-neutral">받은 평가</h2>
          <Reviews id={id} />
        </div>
      </div>
    </>
  );
}

export function MemberProfilePage() {
  const { id } = useParams();
  return (
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <MemberContent id={Number(id)} /> : <MemberNotFound />}
    </div>
  );
}
