import { HStack, VStack } from '@astryxdesign/core/Layout';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { Star } from 'lucide-react';
import { useState } from 'react';
import { useParams, useSearchParams } from 'react-router-dom';
import {
  useAddFavoriteWorker,
  useFavoriteState,
  useRemoveFavoriteWorker,
} from '../../api/hooks/useFavoriteWorkers';
import { useMemberProfile, useMemberReviews } from '../../api/hooks/useReviews';
import type { MemberProfileView } from '../../api/hooks/useReviews';
import { useAuth } from '../../auth/useAuth';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { SideFirst } from '../../components/Columns';
import { GradeToken } from '../../components/GradeToken';
import { EmptyState } from '../../components/EmptyState';
import { ReportModal } from '../../components/ReportModal';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { formatDate, formatPastDay } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { isEntityId } from '../../lib/ids';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema<'/api/members/{id}/reviews'> = { fields: {} };

function MemberNotFound() {
  return <StatusPage title="회원을 찾을 수 없어요." link={{ to: '/jobs', label: '목록으로' }} />;
}

function FavoriteButtons({ workerId, enabled }: { workerId: number; enabled: boolean }) {
  const state = useFavoriteState(workerId, enabled);
  const add = useAddFavoriteWorker();
  const remove = useRemoveFavoriteWorker();
  if (!enabled || state.data === undefined) {
    return null;
  }
  if (state.data.favorited) {
    return (
      <Button
        variant="secondary"
        size="lg"
        pending={remove.isPending}
        onClick={() => remove.mutate(workerId)}
      >
        담은 작업자 빼기
      </Button>
    );
  }
  if (state.data.eligible) {
    return (
      <Button
        variant="secondary"
        size="lg"
        pending={add.isPending}
        onClick={() => add.mutate(workerId)}
      >
        다시 부르기에 담기
      </Button>
    );
  }
  return null;
}

function MemberHeader({
  profile,
  mine,
  favoriteEnabled,
}: {
  profile: MemberProfileView;
  mine: boolean;
  favoriteEnabled: boolean;
}) {
  const [reporting, setReporting] = useState(false);
  return (
    <>
      <PageHeader
        title={profile.name}
        badge={<GradeToken code={profile.gradeCode} />}
        action={
          !mine && (
            <HStack gap={2} align="center" wrap="wrap">
              <FavoriteButtons workerId={profile.id} enabled={favoriteEnabled} />
              <Button variant="ghost" size="lg" onClick={() => setReporting(true)}>
                신고하기
              </Button>
            </HStack>
          )
        }
      />
      {reporting && <ReportModal targetId={profile.id} onClose={() => setReporting(false)} />}
    </>
  );
}

function Summary({ profile }: { profile: MemberProfileView }) {
  return (
    <section className="member-summary" aria-label="회원 요약">
      <p className="member-rating">
        <Star size={36} aria-hidden="true" />
        <VisuallyHidden>평점 </VisuallyHidden>
        <strong>{formatRating(profile.avgRating)}</strong>
      </p>
      <p>평가 {profile.reviewCount}개</p>
      <p>
        <b>{profile.completedCount}번</b> 완료한 근무
      </p>
      <p>
        <b>{profile.noShowCount90d}번</b> 최근 90일 노쇼
      </p>
    </section>
  );
}

function Stars({ rating }: { rating: number }) {
  return (
    <p className="stars">
      {Array.from({ length: rating }, (_, index) => (
        <Star key={index} size={18} aria-hidden="true" />
      ))}
      <strong>{rating}점</strong>
    </p>
  );
}

function Reviews({ id }: { id: number }) {
  const [search] = useSearchParams();
  const changePage = usePageChange();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const reviews = useMemberReviews(id, params);
  return (
    <QueryArea query={reviews} rows={3}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="받은 평가가 없어요." />;
        }
        return (
          <ListBusy busy={reviews.isPlaceholderData}>
            <VStack gap={4}>
              <ul className="reviews" aria-label="받은 평가">
                {data.content.map((review) => (
                  <li key={review.id}>
                    <Stars rating={review.rating} />
                    {review.comment != null && <Lines text={review.comment} />}
                    <p className="sub">
                      {`${review.reviewerName}, ${formatPastDay(formatDate(review.createdAt))}`}
                    </p>
                  </li>
                ))}
              </ul>
              <HStack justify="center">
                <Pagination page={query.page} totalPages={data.totalPages} onChange={changePage} />
              </HStack>
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

function MemberContent({ id }: { id: number }) {
  const profile = useMemberProfile(id);
  const auth = useAuth();
  if (auth.status !== 'member') {
    return <SkeletonRows rows={4} />;
  }
  return (
    <QueryArea query={profile} rows={4} notFound={<MemberNotFound />}>
      {(data) => (
        <VStack gap={6}>
          <MemberHeader
            profile={data}
            mine={data.id === auth.me.id}
            favoriteEnabled={auth.me.memberType === 'USER'}
          />
          <SideFirst side={<Summary profile={data} />}>
            <Card title="받은 평가">
              <Reviews id={id} />
            </Card>
          </SideFirst>
        </VStack>
      )}
    </QueryArea>
  );
}

export function MemberProfilePage() {
  const { id } = useParams();
  return (
    <Page width="wide">
      {id !== undefined && isEntityId(id) ? <MemberContent id={Number(id)} /> : <MemberNotFound />}
    </Page>
  );
}
