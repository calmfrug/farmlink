import { Banner } from '@astryxdesign/core/Banner';
import { HStack } from '@astryxdesign/core/Layout';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { ArrowLeft } from 'lucide-react';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSeekerPostDetail, type SeekerPostDetail } from '../../api/hooks/useSeekerPosts';
import { useAuth } from '../../auth/useAuth';
import { Button } from '../../components/Button';
import { ButtonLink } from '../../components/ButtonLink';
import { Card } from '../../components/Card';
import { Columns } from '../../components/Columns';
import { DayMark } from '../../components/DayMark';
import { GradeToken } from '../../components/GradeToken';
import { Lines } from '../../components/Lines';
import { NotFound } from '../../components/NotFound';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { PageNotice } from '../../components/PageNotice';
import { QueryArea } from '../../components/QueryArea';
import { ReportModal } from '../../components/ReportModal';
import { NoteLine } from '../../components/RowList';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { DesiredPay } from '../../components/seeker/DesiredPay';
import { OfferModal } from '../../components/seeker/OfferModal';
import { StatusTag } from '../../components/StatusTag';
import { formatDay, todayKst } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { BLINDED, BLINDED_NOTICE_TITLE, isBlinded, SEEKER_POST_STATUS } from '../../lib/labels';

type Modal = 'offer' | 'close' | 'report' | null;

function AvailableDays({ dates }: { dates: readonly string[] }) {
  const today = todayKst();
  return (
    <ul className="available-days" aria-label="일할 수 있는 날">
      {dates.map((date) => (
        <li key={date} className={date < today ? 'day-past' : undefined}>
          <DayMark date={date} />
          <VisuallyHidden>
            {date < today ? `${formatDay(date)}, 지난 날` : formatDay(date)}
          </VisuallyHidden>
        </li>
      ))}
    </ul>
  );
}

function SeekerCard({
  post: { seeker, offerable },
  admin,
  onOffer,
}: {
  post: SeekerPostDetail;
  admin: boolean;
  onOffer: () => void;
}) {
  return (
    <section className="card seeker-card" aria-label="구직자">
      <h2>
        <Link to={`${admin ? '/admin/members' : '/members'}/${seeker.id}`}>{seeker.name}</Link>{' '}
        <GradeToken code={seeker.gradeCode} />
      </h2>
      <dl>
        <dt>평점</dt>
        <dd>{formatRating(seeker.avgRating)}</dd>
        <dt>완료</dt>
        <dd>{seeker.completedCount}번</dd>
        <dt>노쇼</dt>
        <dd>{seeker.noShowCount90d}번</dd>
      </dl>
      {offerable && (
        <>
          <Button size="lg" width="100%" onClick={onOffer}>
            일 제안 보내기
          </Button>
          <p className="sub">연락처는 제안을 수락한 뒤에만 서로 보여요.</p>
        </>
      )}
    </section>
  );
}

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
  return (
    <>
      <Link className="back-link" to="/seekers" aria-label="목록으로">
        <ArrowLeft size={22} aria-hidden="true" />
        목록
      </Link>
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
          (post.mine || post.status !== 'OPEN' || isBlinded(post)) && (
            <HStack gap={2} wrap="wrap">
              <StatusTag {...SEEKER_POST_STATUS[post.status]} />
              {isBlinded(post) && <StatusTag {...BLINDED} />}
            </HStack>
          )
        }
        badgeAbove
        action={
          post.mine &&
          post.status === 'OPEN' && (
            <HStack gap={2} wrap="wrap">
              <ButtonLink to={`/seekers/${post.id}/edit`} variant="secondary">
                수정
              </ButtonLink>
              <Button variant="ghost" size="lg" onClick={() => setModal('close')}>
                마감
              </Button>
            </HStack>
          )
        }
      />
      {post.status === 'OPEN' && !post.inProgress && (
        <PageNotice tone="neutral" message="날짜가 모두 지난 구직 글이에요." />
      )}
      <Columns side={<SeekerCard post={post} admin={admin} onOffer={() => setModal('offer')} />}>
        <Card label="구직 글 내용">
          <p className="job-pay">
            <DesiredPay post={post} />
          </p>
          <NoteLine notes={[post.regionName, post.workTypeName ?? '작업 무관']} />
          <h2 className="card-section">일할 수 있는 날</h2>
          <AvailableDays dates={post.availableDates} />
          {post.intro != null && (
            <>
              <h2 className="card-section">소개</h2>
              <Lines text={post.intro} />
            </>
          )}
          {reportable && (
            <Button variant="ghost" className="quiet" onClick={() => setModal('report')}>
              신고하기
            </Button>
          )}
        </Card>
      </Columns>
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
  return (
    <QueryArea query={detail} rows={5} notFound={<NotFound />}>
      {(data) => (
        <SeekerPostView
          post={data}
          reportable={auth.status === 'member' && auth.me.memberType === 'USER' && !data.mine}
          admin={auth.status === 'member' && auth.me.memberType === 'ADMIN'}
        />
      )}
    </QueryArea>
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
