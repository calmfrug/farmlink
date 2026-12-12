import { useState, type FormEvent } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { useCreateReview } from '../../api/hooks/useReviews';
import { useApplication, type ApplicationView } from '../../api/hooks/useMyApplications';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Forbidden } from '../../components/Forbidden';
import { FormErrorBox } from '../../components/FormErrorBox';
import { SkeletonRows } from '../../components/Skeleton';
import { StarRating } from '../../components/StarRating';
import { StatusPage } from '../../components/StatusPage';
import { Textarea } from '../../components/Textarea';
import { formatDateTime } from '../../lib/date';
import { errorView, showsInForm } from '../../lib/errors';
import { APPLICATION_STATUS } from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { ratingRule, reviewCommentRule, type Rules } from '../../lib/validation';
import { JOB_ID } from '../jobs/JobNotFound';
import { reviewStateOf, type ReviewRole, type ReviewState } from './reviewActions';

type ReviewValues = { rating: number; comment: string };

const RULES: Rules<ReviewValues> = { rating: [ratingRule], comment: [reviewCommentRule] };

const NOTICE: Record<Exclude<ReviewState, 'form' | 'written'>, string> = {
  closed: '평가 가능 기간이 지났습니다.',
  unavailable: '평가할 수 없는 지원입니다.',
};

function ApplicationNotFound() {
  return (
    <StatusPage
      title="지원을 찾을 수 없습니다."
      link={{ to: '/my/applications', label: '내 지원으로' }}
    />
  );
}

function roleOf(application: ApplicationView): ReviewRole | null {
  if (application.poster !== null) {
    return 'WORKER';
  }
  return application.applicant !== null ? 'POSTER' : null;
}

function backPath(role: ReviewRole, application: ApplicationView): string {
  return role === 'WORKER' ? '/my/applications' : `/my/jobs/${application.job.id}/applicants`;
}

function isWindowClosed(error: unknown): boolean {
  return error instanceof ApiError && error.code === 'REVIEW_WINDOW_CLOSED';
}

function Summary({
  application,
  counterpart,
}: {
  application: ApplicationView;
  counterpart: string;
}) {
  return (
    <section aria-label="지원 요약" className="flex flex-wrap items-center gap-4">
      <span className="text-xl font-bold tracking-tight text-text">{application.job.title}</span>
      <span className="text-base text-text">{counterpart}</span>
      <Badge {...APPLICATION_STATUS[application.status]} />
      {application.finishedAt != null && (
        <span className="text-text-sub">{formatDateTime(application.finishedAt)}</span>
      )}
    </section>
  );
}

function ReviewForm({
  application,
  role,
  state,
}: {
  application: ApplicationView;
  role: ReviewRole;
  state: Exclude<ReviewState, 'written'>;
}) {
  const navigate = useNavigate();
  const create = useCreateReview(application.id);
  const form = useForm<ReviewValues>({ rating: 0, comment: '' }, RULES);
  const [windowClosed, setWindowClosed] = useState(false);
  const effective = windowClosed ? 'closed' : state;
  const locked = effective !== 'form' || create.isPending;

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    const { rating, comment } = form.values;
    create.mutate(comment.trim() === '' ? { rating } : { rating, comment }, {
      onSuccess: () => void navigate(backPath(role, application)),
      onError: (error) => {
        if (isWindowClosed(error)) {
          setWindowClosed(true);
        } else if (showsInForm(error)) {
          form.showError(error, element);
        }
      },
    });
  }

  return (
    <form aria-label="평가 작성" noValidate onSubmit={submit} className="flex flex-col gap-6">
      {effective !== 'form' && <FormErrorBox message={NOTICE[effective]} />}
      {form.formError !== null && <FormErrorBox message={form.formError} />}
      <StarRating
        value={form.values.rating}
        onChange={(rating) => form.change('rating', rating)}
        disabled={locked}
        error={form.errors.rating}
      />
      <Textarea
        label="평가 내용 (선택)"
        name="comment"
        value={form.values.comment}
        disabled={locked}
        onChange={(event) => form.change('comment', event.target.value)}
        onBlur={() => form.blur('comment')}
        error={form.errors.comment}
      />
      <div>
        <Button type="submit" disabled={locked}>
          {create.isPending ? '처리 중...' : '저장'}
        </Button>
      </div>
    </form>
  );
}

function ReviewContent({ id }: { id: number }) {
  const application = useApplication(id);
  if (application.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (application.isError) {
    const { display } = errorView(application.error, 'query');
    if (display === 'notFound') {
      return <ApplicationNotFound />;
    }
    if (display === 'forbidden') {
      return <Forbidden home="user" />;
    }
    return <AreaError error={application.error} onRetry={() => void application.refetch()} />;
  }
  const role = roleOf(application.data);
  if (role === null) {
    return <Forbidden home="user" />;
  }
  const counterpart = application.data.poster?.name ?? application.data.applicant?.name ?? '-';
  const state = reviewStateOf({
    status: application.data.status,
    reviewable: application.data.reviewable ?? false,
    myReviewWritten: application.data.myReviewWritten ?? false,
    role,
  });
  return (
    <>
      <Summary application={application.data} counterpart={counterpart} />
      {state === 'written' ? (
        <p className="text-text-sub">평가 완료</p>
      ) : (
        <ReviewForm application={application.data} role={role} state={state} />
      )}
    </>
  );
}

export function ReviewPage() {
  const { id } = useParams();
  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-6 pb-10 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">평가 작성</h1>
      {id !== undefined && JOB_ID.test(id) ? (
        <ReviewContent id={Number(id)} />
      ) : (
        <ApplicationNotFound />
      )}
    </div>
  );
}
