import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSeekerPostDetail, type SeekerPostDetail } from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button, LinkButton } from '../../components/Button';
import { PageHeader } from '../../components/PageHeader';
import { NotFound } from '../../components/NotFound';
import { useAuth } from '../../auth/useAuth';
import { ReportModal } from '../../components/ReportModal';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { OfferModal } from '../../components/seeker/OfferModal';
import { SeekerStats } from '../../components/seeker/SeekerStats';
import { SkeletonRows } from '../../components/Skeleton';
import { CARD, LINK, PAGE } from '../../components/styles';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { SEEKER_POST_STATUS } from '../../lib/labels';
import { Facts } from '../jobs/JobInfo';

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
      <Link to="/seekers" className={`self-start text-sm ${LINK}`}>
        목록으로
      </Link>
      <PageHeader
        title={post.title}
        badge={<Badge {...SEEKER_POST_STATUS[post.status]} />}
        badgeAbove
        action={
          <div className="flex gap-2 max-md:w-full max-md:[&>*]:flex-1">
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
          </div>
        }
      />
      {post.status === 'OPEN' && !post.inProgress && (
        <p className="rounded-xl bg-bg-neutral-weak px-4 py-3 text-sm text-fg-neutral">
          날짜가 모두 지난 구직 글이에요.
        </p>
      )}
      <section aria-label="구직 글 내용" className={CARD}>
        <Facts
          rows={[
            ['지역', post.regionName],
            ['작업 종류', post.workTypeName ?? '작업 무관'],
            ['희망 일당', formatWon(post.desiredWage)],
            [
              '일할 수 있는 날',
              <ul aria-label="일할 수 있는 날" className="flex flex-wrap gap-2">
                {post.availableDates.map((date) => (
                  <li
                    key={date}
                    className={`rounded-xl bg-bg-neutral-weak px-3 py-1 text-sm tabular-nums ${date < today ? 'text-fg-neutral-subtle' : 'text-fg-neutral'}`}
                  >
                    {date}
                  </li>
                ))}
              </ul>,
            ],
            ['소개', <span className="whitespace-pre-line">{post.intro ?? '-'}</span>],
          ]}
        />
      </section>
      <section aria-label="구직자" className={`${CARD} gap-2`}>
        <h2 className="text-base font-bold text-fg-neutral">구직자</h2>
        <SeekerStats
          seeker={post.seeker}
          nameTo={`${admin ? '/admin/members' : '/members'}/${post.seeker.id}`}
        />
      </section>
      {modal === 'report' && (
        <ReportModal
          targetId={post.seeker.id}
          seekerPostId={post.id}
          onClose={() => setModal(null)}
        />
      )}
      {modal === 'offer' && <OfferModal post={post} onClose={() => setModal(null)} />}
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
  if (detail.isError) {
    return errorView(detail.error, 'query').display === 'notFound' ? (
      <NotFound />
    ) : (
      <AreaError error={detail.error} onRetry={() => void detail.refetch()} />
    );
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
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <SeekerPostContent id={Number(id)} /> : <NotFound />}
    </div>
  );
}
