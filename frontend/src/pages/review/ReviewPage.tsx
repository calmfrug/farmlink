import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { useCreateReview } from '../../api/hooks/useReviews';
import { useApplication, type ApplicationView } from '../../api/hooks/useMyApplications';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { DraftNotice } from '../../components/DraftNotice';
import { Forbidden } from '../../components/Forbidden';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { RequiredGroup } from '../../components/RequiredGroup';
import { StarRating } from '../../components/StarRating';
import { StatusTag } from '../../components/StatusTag';
import { StatusPage } from '../../components/StatusPage';
import { Textarea } from '../../components/Textarea';
import { formatDateTime } from '../../lib/date';
import { showsInForm } from '../../lib/errors';
import { APPLICATION_STATUS } from '../../lib/labels';
import { useDraft } from '../../lib/useDraft';
import { useForm } from '../../lib/useForm';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import { ratingRule, reviewCommentRule, type Rules } from '../../lib/validation';
import { reviewStateOf, type ReviewRole, type ReviewState } from './reviewActions';
import { isEntityId } from '../../lib/ids';

type ReviewValues = { rating: number; comment: string };

const INITIAL: ReviewValues = { rating: 0, comment: '' };

const RULES: Rules<ReviewValues> = { rating: [ratingRule], comment: [reviewCommentRule] };

const RATING_WORDS = [
  '',
  '별로였어요',
  '아쉬웠어요',
  '괜찮았어요',
  '좋았어요',
  '아주 좋았어요',
] as const;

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
  if (application.poster != null) {
    return 'WORKER';
  }
  return application.applicant != null ? 'POSTER' : null;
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
  asksRating,
}: {
  application: ApplicationView;
  counterpart: string;
  asksRating: boolean;
}) {
  return (
    <header>
      {application.finishedAt != null && (
        <p className="sub">
          <time dateTime={application.finishedAt}>{formatDateTime(application.finishedAt)}</time>에
          끝남
        </p>
      )}
      <h2>{application.job.title}</h2>
      <StatusTag {...APPLICATION_STATUS[application.status]} />
      <p>
        <b>{counterpart}</b> 님{asksRating && '과 일한 건 어땠나요?'}
      </p>
    </header>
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
  const form = useForm(INITIAL, RULES, {}, useDraft(`review.${application.id}`));
  const [windowClosed, setWindowClosed] = useState(false);
  const effective = windowClosed ? 'closed' : state;
  const locked = effective !== 'form' || create.isPending;
  const [leaving, setLeaving] = useState(false);
  const leaveGuard = useLeaveGuard(
    effective === 'form' && (form.values.rating !== 0 || form.values.comment !== '') && !leaving,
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
    <form className="form-stack" aria-label="평가 작성" noValidate onSubmit={submit}>
      <DraftNotice restored={form.restored} />
      {effective !== 'form' && <FormErrorBox message={NOTICE[effective]} />}
      {form.formError !== null && <FormErrorBox message={form.formError} />}
      <RequiredGroup label="별점">
        <StarRating
          value={form.values.rating}
          onChange={(rating) => form.change('rating', rating)}
          disabled={locked}
          error={form.errors.rating}
        />
        <b aria-live="polite">{RATING_WORDS[form.values.rating]}</b>
      </RequiredGroup>
      <Textarea
        label="평가 내용"
        name="comment"
        rows={4}
        value={form.values.comment}
        disabled={locked}
        onChange={(event) => form.change('comment', event.target.value)}
        onBlur={() => form.blur('comment')}
        error={form.errors.comment}
      />
      <Button size="lg" width="100%" pending={create.isPending} type="submit" disabled={locked}>
        저장
      </Button>
      {leaveGuard}
    </form>
  );
}

function ReviewContent({ id }: { id: number }) {
  const application = useApplication(id);
  return (
    <QueryArea
      query={application}
      rows={4}
      notFound={<ApplicationNotFound />}
      forbidden={<Forbidden home="user" />}
    >
      {(data) => {
        const role = roleOf(data);
        if (role === null) {
          return <Forbidden home="user" />;
        }
        const counterpart = data.poster?.name ?? data.applicant?.name ?? '-';
        const state = reviewStateOf({
          status: data.status,
          reviewable: data.reviewable ?? false,
          myReviewWritten: data.myReviewWritten ?? false,
          role,
        });
        return (
          <section className="card review">
            <Summary
              application={data}
              counterpart={counterpart}
              asksRating={state === 'form' && data.status === 'COMPLETED'}
            />
            {state === 'written' ? (
              <p>평가 완료</p>
            ) : (
              <ReviewForm application={data} role={role} state={state} />
            )}
          </section>
        );
      }}
    </QueryArea>
  );
}

export function ReviewPage() {
  const { id } = useParams();
  return (
    <Page width="slim">
      <PageHeader title="평가 작성" />
      {id !== undefined && isEntityId(id) ? (
        <ReviewContent id={Number(id)} />
      ) : (
        <ApplicationNotFound />
      )}
    </Page>
  );
}
