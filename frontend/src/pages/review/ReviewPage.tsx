import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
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
import { PageHeader } from '../../components/PageHeader';
import { RequiredMark } from '../../components/RequiredMark';
import { FORM_PAGE } from '../../components/styles';
import { StarRating } from '../../components/StarRating';
import { StatusPage } from '../../components/StatusPage';
import { Textarea } from '../../components/Textarea';
import { formatDateTime } from '../../lib/date';
import { errorView, showsInForm } from '../../lib/errors';
import { APPLICATION_STATUS } from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import { ratingRule, reviewCommentRule, type Rules } from '../../lib/validation';
import { reviewStateOf, type ReviewRole, type ReviewState } from './reviewActions';
import { isEntityId } from '../../lib/ids';

type ReviewValues = { rating: number; comment: string };

const RULES: Rules<ReviewValues> = { rating: [ratingRule], comment: [reviewCommentRule] };

const NOTICE: Record<Exclude<ReviewState, 'form' | 'written'>, string> = {
  closed: '평가 가능 기간이 지났어요.',
  unavailable: '평가할 수 없는 지원이에요.',
};

function ApplicationNotFound() {
  return (
    <StatusPage
      title="지원을 찾을 수 없어요."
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
  const [leaving, setLeaving] = useState(false);
  const leaveGuard = useLeaveGuard(
    (form.values.rating !== 0 || form.values.comment !== '') && !leaving,
  );

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    const { rating, comment } = form.values;
    create.mutate(comment.trim() === '' ? { rating } : { rating, comment }, {
      onSuccess: () => {
        flushSync(() => setLeaving(true));
        void navigate(backPath(role, application));
      },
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
      <div className="flex flex-col gap-2">
        <p className="text-sm font-medium text-fg-neutral">
          별점
          <RequiredMark />
        </p>
        <StarRating
          value={form.values.rating}
          onChange={(rating) => form.change('rating', rating)}
          disabled={locked}
          error={form.errors.rating}
        />
      </div>
      <Textarea
        label="평가 내용"
        name="comment"
        value={form.values.comment}
        disabled={locked}
        onChange={(event) => form.change('comment', event.target.value)}
        onBlur={() => form.blur('comment')}
        error={form.errors.comment}
      />
      <div>
        <Button pending={create.isPending} type="submit" disabled={locked}>
          저장
        </Button>
      </div>
      {leaveGuard}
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
    <div className={FORM_PAGE}>
      <PageHeader title="평가 작성" />
      {id !== undefined && isEntityId(id) ? (
        <ReviewContent id={Number(id)} />
      ) : (
        <ApplicationNotFound />
      )}
    </div>
  );
}
