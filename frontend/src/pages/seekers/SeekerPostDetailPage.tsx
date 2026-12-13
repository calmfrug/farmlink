import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSeekerPostDetail, type SeekerPostDetail } from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button, buttonClass } from '../../components/Button';
import { NotFound } from '../../components/NotFound';
import { CloseSeekerPostModal } from '../../components/seeker/CloseSeekerPostModal';
import { OfferModal } from '../../components/seeker/OfferModal';
import { SeekerStats } from '../../components/seeker/SeekerStats';
import { SkeletonRows } from '../../components/Skeleton';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { SEEKER_POST_STATUS } from '../../lib/labels';

type Modal = 'offer' | 'close' | null;

function SeekerPostView({ post }: { post: SeekerPostDetail }) {
  const [modal, setModal] = useState<Modal>(null);
  const today = todayKst();
  const ownerActions = post.mine && post.status === 'OPEN';
  return (
    <>
      <Link to="/seekers" className="self-start text-sm text-accent hover:underline">
        목록으로
      </Link>
      <div className="flex items-start justify-between gap-4">
        <h1 className="text-2xl font-bold tracking-tight text-text">{post.title}</h1>
        <Badge {...SEEKER_POST_STATUS[post.status]} />
      </div>
      {post.status === 'OPEN' && !post.inProgress && (
        <p className="rounded-xl bg-bg px-4 py-3 text-sm text-text">
          날짜가 모두 지난 구직 글이에요.
        </p>
      )}
      <section aria-label="구직 글 내용" className="flex flex-col gap-4 rounded-3xl bg-surface p-6">
        <p className="text-sm text-text-sub">
          {`${post.regionName} · ${post.workTypeName ?? '작업 무관'} · 희망 ${formatWon(post.desiredWage)}`}
        </p>
        <ul aria-label="일할 수 있는 날" className="flex flex-wrap gap-2">
          {post.availableDates.map((date) => (
            <li
              key={date}
              className={`rounded-xl bg-tint px-3 py-1 text-sm tabular-nums ${date < today ? 'text-text-muted' : 'text-text'}`}
            >
              {date}
            </li>
          ))}
        </ul>
        <p className="whitespace-pre-line text-sm text-text">{post.intro ?? '-'}</p>
        <SeekerStats seeker={post.seeker} linkName />
      </section>
      <div className="flex flex-wrap gap-2">
        {ownerActions && (
          <>
            <Link to={`/seekers/${post.id}/edit`} className={buttonClass('secondary')}>
              수정
            </Link>
            <Button variant="secondary" onClick={() => setModal('close')}>
              마감
            </Button>
          </>
        )}
        {post.offerable && <Button onClick={() => setModal('offer')}>일 제안 보내기</Button>}
      </div>
      {modal === 'offer' && <OfferModal post={post} onClose={() => setModal(null)} />}
      {modal === 'close' && (
        <CloseSeekerPostModal postId={post.id} onClose={() => setModal(null)} />
      )}
    </>
  );
}

function SeekerPostContent({ id }: { id: number }) {
  const detail = useSeekerPostDetail(id);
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
  return <SeekerPostView post={detail.data} />;
}

export function SeekerPostDetailPage() {
  const { id } = useParams();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && isEntityId(id) ? <SeekerPostContent id={Number(id)} /> : <NotFound />}
    </div>
  );
}
