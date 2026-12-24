import { Grid } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import { Center } from '@astryxdesign/core/Center';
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
import { GradeToken } from '../../components/GradeToken';
import { EmptyState } from '../../components/EmptyState';
import { ReportModal } from '../../components/ReportModal';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { formatDateTime } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { isEntityId } from '../../lib/ids';

const SCHEMA: ListSchema = { fields: {} };

function MemberNotFound() {
  return <StatusPage title="회원을 찾을 수 없어요." link={{ to: '/jobs', label: '목록으로' }} />;
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <VStack gap={1}>
      <Text color="secondary" type="supporting">
        {label}
      </Text>
      <Text weight="bold" size="xl" hasTabularNumbers>
        {value}
      </Text>
    </VStack>
  );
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
        variant="outline"
        size="sm"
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
        variant="outline"
        size="sm"
        pending={add.isPending}
        onClick={() => add.mutate(workerId)}
      >
        다시 부르기에 담기
      </Button>
    );
  }
  return null;
}

function Summary({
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
    <VStack as="section" aria-label="회원 요약" gap={6}>
      <PageHeader
        title={profile.name}
        badge={<GradeToken code={profile.gradeCode} />}
        action={
          !mine && (
            <HStack gap={2} align="center" wrap="wrap">
              <FavoriteButtons workerId={profile.id} enabled={favoriteEnabled} />
              <Button variant="outline" size="sm" onClick={() => setReporting(true)}>
                신고하기
              </Button>
            </HStack>
          )
        }
      />
      <PagePanel label="평가 요약">
        <Grid columns={{ minWidth: 140 }} gap={4}>
          <Stat label="평균 평점" value={formatRating(profile.avgRating)} />
          <Stat label="받은 평가" value={`${profile.reviewCount}건`} />
          <Stat label="완료한 근무" value={`${profile.completedCount}건`} />
          <Stat label="최근 90일 노쇼" value={`${profile.noShowCount90d}일`} />
        </Grid>
      </PagePanel>
      {reporting && <ReportModal targetId={profile.id} onClose={() => setReporting(false)} />}
    </VStack>
  );
}

function Reviews({ id }: { id: number }) {
  const [search, setSearch] = useSearchParams();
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
              <List aria-label="받은 평가">
                {data.content.map((review) => (
                  <ListItem
                    key={review.id}
                    label={
                      <VStack gap={1}>
                        <HStack justify="between" align="start" gap={3}>
                          <HStack gap={2} align="center" wrap="wrap">
                            <Text weight="bold">{review.reviewerName}</Text>
                            <Text color="secondary" type="supporting" hasTabularNumbers>
                              {formatDateTime(review.createdAt)}
                            </Text>
                          </HStack>
                          <Text hasTabularNumbers>{`★ ${review.rating}`}</Text>
                        </HStack>
                        {review.comment !== null && <Text>{review.comment}</Text>}
                      </VStack>
                    }
                  />
                ))}
              </List>
              <Center axis="horizontal">
                <Pagination
                  page={query.page}
                  totalPages={data.totalPages}
                  onChange={(next) =>
                    setSearch((current) => {
                      const nextSearch = new URLSearchParams(current);
                      nextSearch.set('page', String(next));
                      return nextSearch;
                    })
                  }
                />
              </Center>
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
          <Summary
            profile={data}
            mine={data.id === auth.me.id}
            favoriteEnabled={auth.me.memberType === 'USER'}
          />
          <PagePanel title="받은 평가">
            <Reviews id={id} />
          </PagePanel>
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
