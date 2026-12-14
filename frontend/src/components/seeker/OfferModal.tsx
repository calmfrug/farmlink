import { useEffect, useId, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { useJobDetail } from '../../api/hooks/useJobs';
import { useMyJobs, type MyJob } from '../../api/hooks/useMyJobs';
import { useSendOffer, type SeekerPostDetail } from '../../api/hooks/useSeekerPosts';
import { errorView } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { useForm } from '../../lib/useForm';
import { offerMessageRule, type Rules } from '../../lib/validation';
import { AreaError } from '../AreaError';
import type { components } from '../../api/schema';
import { Button } from '../Button';
import { DateSlotPicker } from '../DateSlotPicker';
import { FormErrorBox } from '../FormErrorBox';
import { RequiredGroup } from '../RequiredGroup';
import { SkeletonRows } from '../Skeleton';
import { LINK } from '../styles';
import { Textarea } from '../Textarea';
import { useToast } from '../Toast';
import { Modal } from '../Modal';

type DateSlot = components['schemas']['DateSlot'];

type OfferValues = { message: string };

const RULES: Rules<OfferValues> = { message: [offerMessageRule] };

const MY_OPEN_JOBS = { status: 'OPEN' } as const;

const SERVER_MESSAGE_CODES: readonly (string | null)[] = [
  'DUPLICATE',
  'BLOCKED',
  'HEADCOUNT_FULL',
  'INVALID_STATE',
];

function initialDates(slots: readonly DateSlot[], availableDates: readonly string[]): string[] {
  const open = slots.filter((slot) => slot.remaining > 0).map((slot) => slot.workDate);
  const overlap = open.filter((date) => availableDates.includes(date));
  return overlap.length > 0 ? overlap : open;
}

function JobOption({
  job,
  availableDates,
  selected,
  workDates,
  onSelect,
  onDates,
}: {
  job: MyJob;
  availableDates: readonly string[];
  selected: boolean;
  workDates: string[] | null;
  onSelect: () => void;
  onDates: (workDates: string[]) => void;
}) {
  const detail = useJobDetail(job.id);
  const slots = detail.data?.dateSlots;
  useEffect(() => {
    if (selected && slots !== undefined && workDates === null) {
      onDates(initialDates(slots, availableDates));
    }
  }, [selected, slots, workDates, availableDates, onDates]);
  const jobDates = detail.data?.workDates ?? [];
  const overlap = jobDates.filter((date) => availableDates.includes(date)).length;
  return (
    <li>
      <label className="flex cursor-pointer items-start gap-3 rounded-xl bg-bg-neutral-weak p-3 text-sm text-fg-neutral">
        <input
          type="radio"
          name="jobPostId"
          className="mt-1"
          checked={selected}
          onChange={onSelect}
        />
        <span className="flex flex-col gap-1">
          <span className="font-semibold">{job.title}</span>
          <span className="text-fg-neutral-muted">
            {`${job.firstWorkDate} ~ ${job.lastWorkDate} · ${formatWon(job.dailyWage)} · 남은 ${job.remainingHeadcount}명`}
          </span>
          {detail.isSuccess && (
            <span className="text-fg-neutral-muted">
              {`겹치는 날 ${overlap}일 / 작업일 ${jobDates.length}일`}
            </span>
          )}
        </span>
      </label>
      {selected && slots !== undefined && workDates !== null && (
        <div className="mt-2">
          <DateSlotPicker
            label="제안할 날짜"
            dateSlots={slots}
            headcount={detail.data?.headcount ?? 0}
            selection={{ selected: workDates, onChange: onDates, disableFull: true }}
            highlighted={availableDates}
          />
        </div>
      )}
      {detail.isError && <AreaError error={detail.error} onRetry={() => void detail.refetch()} />}
    </li>
  );
}

export function OfferModal({ post, onClose }: { post: SeekerPostDetail; onClose: () => void }) {
  const formId = useId();
  const toast = useToast();
  const jobs = useMyJobs(MY_OPEN_JOBS);
  const send = useSendOffer(post.id);
  const form = useForm<OfferValues>({ message: '' }, RULES);
  const [jobPostId, setJobPostId] = useState<number | null>(null);
  const [workDates, setWorkDates] = useState<string[] | null>(null);
  const empty = jobs.isSuccess && jobs.data.content.length === 0;

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (jobPostId === null || workDates === null || !form.validateForSubmit(element)) {
      return;
    }
    const message = form.values.message.trim();
    send.mutate(message === '' ? { jobPostId, workDates } : { jobPostId, workDates, message }, {
      onSuccess: onClose,
      onError: (error) => {
        if (error instanceof ApiError && SERVER_MESSAGE_CODES.includes(error.code)) {
          form.showFormError(error.message);
        } else if (error instanceof ApiError && error.code === 'NOT_FOUND') {
          toast.show(errorView(error, 'action').message, 'error');
          onClose();
        } else {
          form.showError(error, element);
        }
      },
    });
  }

  return (
    <Modal
      title="일 제안 보내기"
      cancelLabel="닫기"
      closeDisabled={send.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={send.isPending}
          type="submit"
          form={formId}
          className="flex-1"
          disabled={
            send.isPending || jobPostId === null || workDates === null || workDates.length === 0
          }
        >
          제안 보내기
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit} className="mt-4 flex flex-col gap-4">
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        {jobs.isPending && <SkeletonRows rows={2} />}
        {jobs.isError && <AreaError error={jobs.error} onRetry={() => void jobs.refetch()} />}
        {empty && (
          <p className="text-sm text-fg-neutral-muted">
            제안하려면 모집중인 공고가 있어야 해요.{' '}
            <Link to="/jobs/new" className={LINK}>
              공고 등록
            </Link>
          </p>
        )}
        {jobs.isSuccess && !empty && (
          <RequiredGroup label="제안할 공고" className="flex flex-col gap-2">
            <ul className="flex flex-col gap-2">
              {jobs.data.content.map((job) => (
                <JobOption
                  key={job.id}
                  job={job}
                  availableDates={post.availableDates}
                  selected={jobPostId === job.id}
                  workDates={workDates}
                  onSelect={() => {
                    setJobPostId(job.id);
                    setWorkDates(null);
                  }}
                  onDates={setWorkDates}
                />
              ))}
            </ul>
          </RequiredGroup>
        )}
        <Textarea
          label="남길 말"
          name="message"
          value={form.values.message}
          disabled={send.isPending}
          onChange={(event) => form.change('message', event.target.value)}
          onBlur={() => form.blur('message')}
          error={form.errors.message}
        />
      </form>
    </Modal>
  );
}
