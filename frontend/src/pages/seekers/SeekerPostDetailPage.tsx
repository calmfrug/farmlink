import { useState } from 'react';
import { Grid } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Banner } from '@astryxdesign/core/Banner';
import { Link } from '@astryxdesign/core/Link';
import { Heading, Text } from '@astryxdesign/core/Text';
import { useParams } from 'react-router-dom';
import { useSeekerPostDetail, type SeekerPostDetail } from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge, BlindedBadge } from '../../components/Badge';
import { Button, LinkButton } from '../../components/Button';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { PageNotice } from '../../components/PageNotice';
import { NotFound } from '../../components/NotFound';
import { useAuth } from '../../auth/useAuth';
import { ReportModal } from '../../components/ReportModal';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { OfferModal } from '../../components/seeker/OfferModal';
import { SeekerStats } from '../../components/seeker/SeekerStats';
import { SkeletonRows } from '../../components/Skeleton';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { BLINDED_NOTICE_TITLE, SEEKER_POST_STATUS, isBlinded } from '../../lib/labels';
import { Facts, Panel } from '../jobs/JobInfo';

type Modal = 'offer' | 'close' | 'report' | null;

function SeekerPostView({
  post,
  reportable,
  admin,
}: {
  post: SeekerPostDetail;
  reportable: boolean;
  admin: boolean;
}) {
  const [modal, setModal] = useState<Modal>(null);
  const today = todayKst();
  const ownerActions = post.mine && post.status === 'OPEN';
  return (
    <>
      <Link href="/seekers">목록으로</Link>
      {post.mine && isBlinded(post) && (
        <Banner
          status="warning"
          title={BLINDED_NOTICE_TITLE}
          description="검토하는 동안 검색에 나오지 않고 새 제안을 받지 않아요. 문제가 없으면 다시 보여요."
        />
      )}
      <PageHeader
        title={post.title}
        badge={
          <HStack gap={3} align="center" wrap="wrap">
            <Badge {...SEEKER_POST_STATUS[post.status]} />
            <BlindedBadge post={post} />
          </HStack>
        }
        badgeAbove
        action={
          <HStack gap={2} wrap="wrap">
            {ownerActions && (
              <>
                <LinkButton to={`/seekers/${post.id}/edit`} variant="outline">
                  수정
                </LinkButton>
                <Button variant="secondary" onClick={() => setModal('close')}>
                  마감
                </Button>
              </>
            )}
            {reportable && (
              <Button variant="outline" onClick={() => setModal('report')}>
                신고하기
              </Button>
            )}
            {post.offerable && (
              <Button size="lg" onClick={() => setModal('offer')}>
                일 제안 보내기
              </Button>
            )}
          </HStack>
        }
      />
      {post.status === 'OPEN' && !post.inProgress && (
        <PageNotice tone="neutral" message="날짜가 모두 지난 구직 글이에요." />
      )}
      <Grid columns={{ minWidth: 400 }} gap={6} align="start">
        <Panel label="구직 글 내용">
          <Facts
            rows={[
              ['지역', post.regionName],
              ['작업 종류', post.workTypeName ?? '작업 무관'],
              ['희망 일당', formatWon(post.desiredWage)],
              [
                '일할 수 있는 날',
                <HStack key="dates" gap={2} wrap="wrap" role="list" aria-label="일할 수 있는 날">
                  {post.availableDates.map((date) => (
                    <Text
                      key={date}
                      role="listitem"
                      hasTabularNumbers
                      color={date < today ? 'secondary' : 'primary'}
                    >
                      {date}
                    </Text>
                  ))}
                </HStack>,
              ],
              [
                '소개',
                <VStack key="intro" gap={1}>
                  {(post.intro ?? '-').split('\n').map((line, index) => (
                    <Text key={index}>{line}</Text>
                  ))}
                </VStack>,
              ],
            ]}
          />
        </Panel>
        <Panel label="구직자">
          <Heading level={3}>구직자</Heading>
          <SeekerStats
            seeker={post.seeker}
            nameTo={`${admin ? '/admin/members' : '/members'}/${post.seeker.id}`}
          />
        </Panel>
      </Grid>
      {modal === 'report' && (
        <ReportModal
          targetId={post.seeker.id}
          seekerPostId={post.id}
          onClose={() => setModal(null)}
        />
      )}
      {modal === 'offer' && (
        <OfferModal target={{ kind: 'post', post }} onClose={() => setModal(null)} />
      )}
      {modal === 'close' && (
        <CloseSeekerPostModal postId={post.id} onClose={() => setModal(null)} />
      )}
    </>
  );
}

function SeekerPostContent({ id }: { id: number }) {
  const detail = useSeekerPostDetail(id);
  const auth = useAuth();
  if (detail.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (detail.isError && errorView(detail.error, 'query').display === 'notFound') {
    return <NotFound />;
  }
  if (detail.isError && detail.data === undefined) {
    return <AreaError error={detail.error} onRetry={() => void detail.refetch()} />;
  }
  return (
    <SeekerPostView
      post={detail.data}
      reportable={auth.status === 'member' && auth.me.memberType === 'USER' && !detail.data.mine}
      admin={auth.status === 'member' && auth.me.memberType === 'ADMIN'}
    />
  );
}

export function SeekerPostDetailPage() {
  const { id } = useParams();
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? <SeekerPostContent id={Number(id)} /> : <NotFound />}
    </Page>
  );
}
