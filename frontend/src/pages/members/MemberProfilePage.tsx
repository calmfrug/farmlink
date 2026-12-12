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
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { formatDateTime } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatRating } from '../../lib/format';
import { gradeBadge } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { JOB_ID } from '../jobs/JobNotFound';

const SCHEMA: ListSchema = { fields: {} };

function MemberNotFound() {
  return <StatusPage title="회원을 찾을 수 없습니다." link={{ to: '/jobs', label: '목록으로' }} />;
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt className="text-sm text-text-sub">{label}</dt>
      <dd className="text-lg font-semibold text-text">{value}</dd>
    </div>
  );
}

function Summary({ profile, mine }: { profile: MemberProfileView; mine: boolean }) {
  const [reporting, setReporting] = useState(false);
  return (
    <section aria-label="회원 요약" className="flex flex-col gap-4 rounded-3xl bg-surface p-6">
      <div className="flex flex-wrap items-center gap-4">
        <h1 className="text-2xl font-bold tracking-tight text-text">{profile.name}</h1>
        <Badge {...gradeBadge(profile.gradeCode)} />
        {!mine && (
          <Button variant="secondary" onClick={() => setReporting(true)}>
            신고하기
          </Button>
        )}
      </div>
      <dl className="grid grid-cols-2 gap-4 sm:grid-cols-4">
        <Stat label="평균 평점" value={formatRating(profile.avgRating)} />
        <Stat label="받은 평가" value={`${profile.reviewCount}건`} />
        <Stat label="완료한 근무" value={`${profile.completedCount}건`} />
        <Stat label="최근 90일 노쇼" value={`${profile.noShowCount90d}일`} />
      </dl>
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
    return <EmptyState message="받은 평가가 없습니다." />;
  }
  return (
    <div className="flex flex-col gap-4">
      <ul aria-label="받은 평가" className="flex flex-col gap-4">
        {reviews.data.content.map((review) => (
          <li key={review.id} className="flex flex-col gap-2 rounded-3xl bg-surface p-6">
            <div className="flex flex-wrap items-center gap-3">
              <span className="font-semibold text-text">{review.reviewerName}</span>
              <span className="text-warning">{`★ ${review.rating}`}</span>
              <span className="text-sm text-text-sub">{formatDateTime(review.createdAt)}</span>
            </div>
            {review.comment !== null && <p className="text-text">{review.comment}</p>}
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
      <Summary profile={profile.data} mine={profile.data.id === auth.me.id} />
      <h2 className="text-xl font-bold tracking-tight text-text">받은 평가</h2>
      <Reviews id={id} />
    </>
  );
}

export function MemberProfilePage() {
  const { id } = useParams();
  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-6 pb-10 pt-10">
      {id !== undefined && JOB_ID.test(id) ? <MemberContent id={Number(id)} /> : <MemberNotFound />}
    </div>
  );
}
