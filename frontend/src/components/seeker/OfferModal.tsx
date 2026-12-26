import { useEffect, useId, useState, type FormEvent } from 'react';
import { Link } from '@astryxdesign/core/Link';
import { RadioList, RadioListItem } from '@astryxdesign/core/RadioList';
import { Text } from '@astryxdesign/core/Text';
import { VStack } from '@astryxdesign/core/VStack';
import { ApiError } from '../../api/client';
import { useSendFavoriteOffer } from '../../api/hooks/useFavoriteWorkers';
import { useJobDetail } from '../../api/hooks/useJobs';
import { useMyJobs, type MyJob } from '../../api/hooks/useMyJobs';
import { useSendOffer, type SeekerPostDetail } from '../../api/hooks/useSeekerPosts';
import { formatDayRange } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { offerMessageRule, type Rules } from '../../lib/validation';
import { payText, seatsOf } from '../../lib/workTime';
import { AreaError } from '../AreaError';
import type { components } from '../../api/schema';
import { Button } from '../Button';
import { DateSlotPicker } from '../DateSlotPicker';
import { RefetchNotice } from '../QueryArea';
import { NoteLine } from '../RowList';
import { FormErrorBox } from '../FormErrorBox';
import { SkeletonRows } from '../Skeleton';
import { Textarea } from '../Textarea';
import { useToast } from '../Toast';
import { Modal } from '../Modal';

type DateSlot = components['schemas']['DateSlot'];

type OfferValues = { message: string };

export type OfferTarget =
  | { kind: 'post'; post: SeekerPostDetail }
  | { kind: 'worker'; workerId: number; workerName: string };

const RULES: Rules<OfferValues> = { message: [offerMessageRule] };

const MY_OPEN_JOBS = { status: 'OPEN' } as const;

const SERVER_MESSAGE_CODES: readonly (string | null)[] = [
  'DUPLICATE',
  'BLOCKED',
  'HEADCOUNT_FULL',
  'INVALID_STATE',
];

function initialDates(
  slots: readonly DateSlot[],
  availableDates: readonly string[] | null,
): string[] {
  const open = slots.filter((slot) => slot.remaining > 0).map((slot) => slot.workDate);
  if (availableDates === null) {
    return open;
  }
  const overlap = open.filter((date) => availableDates.includes(date));
  return overlap.length > 0 ? overlap : open;
}

function JobOption({
  job,
  availableDates,
}: {
  job: MyJob;
  availableDates: readonly string[] | null;
}) {
  const detail = useJobDetail(job.id);
  const jobDates = detail.data?.workDates ?? [];
  const overlap =
    availableDates === null
      ? null
      : jobDates.filter((date) => availableDates.includes(date)).length;
  return (
    <RadioListItem
      value={String(job.id)}
      label={job.title}
      description={
        <>
          <NoteLine
            notes={[
              formatDayRange(job.firstWorkDate, job.lastWorkDate),
              payText(job),
              seatsOf(job.remainingHeadcount, '마감'),
            ]}
          />
          {overlap !== null && detail.data !== undefined && (
            <NoteLine notes={[`겹치는 날 ${overlap}일 / 작업일 ${jobDates.length}일`]} />
          )}
          {detail.isLoadingError && (
            <AreaError error={detail.error} onRetry={() => void detail.refetch()} />
          )}
          <RefetchNotice query={detail} />
        </>
      }
    />
  );
}

function OfferDates({
  jobPostId,
  availableDates,
  workDates,
  onDates,
}: {
  jobPostId: number;
  availableDates: readonly string[] | null;
  workDates: string[] | null;
  onDates: (workDates: string[]) => void;
}) {
  const slots = useJobDetail(jobPostId).data?.dateSlots;
  useEffect(() => {
    if (slots === undefined) {
      return;
    }
    if (workDates === null) {
      onDates(initialDates(slots, availableDates));
      return;
    }
    const open = workDates.filter((date) =>
      slots.some((slot) => slot.workDate === date && slot.remaining > 0),
    );
    if (open.length < workDates.length) {
      onDates(open);
    }
  }, [slots, workDates, availableDates, onDates]);
  if (slots === undefined || workDates === null) {
    return null;
  }
  return (
    <DateSlotPicker
      label="제안할 날짜"
      dateSlots={slots}
      selected={workDates}
      onChange={onDates}
      highlighted={availableDates ?? []}
    />
  );
}

function PostOfferModal({ post, onClose }: { post: SeekerPostDetail; onClose: () => void }) {
  return (
    <OfferForm
      title={`${post.seeker.name}님께 일 제안`}
      availableDates={post.availableDates}
      send={useSendOffer(post.id)}
      onClose={onClose}
    />
  );
}

function WorkerOfferModal({
  workerId,
  workerName,
  onClose,
}: {
  workerId: number;
  workerName: string;
  onClose: () => void;
}) {
  return (
    <OfferForm
      title={`${workerName}님께 일 제안`}
      availableDates={null}
      send={useSendFavoriteOffer(workerId)}
      onClose={onClose}
    />
  );
}

export function OfferModal({ target, onClose }: { target: OfferTarget; onClose: () => void }) {
  return target.kind === 'post' ? (
    <PostOfferModal post={target.post} onClose={onClose} />
  ) : (
    <WorkerOfferModal workerId={target.workerId} workerName={target.workerName} onClose={onClose} />
  );
}

function OfferForm({
  title,
  availableDates,
  send,
  onClose,
}: {
  title: string;
  availableDates: readonly string[] | null;
  send: ReturnType<typeof useSendOffer>;
  onClose: () => void;
}) {
  const formId = useId();
  const toast = useToast();
  const jobs = useMyJobs(MY_OPEN_JOBS);
  const form = useForm<OfferValues>({ message: '' }, RULES);
  const [jobPostId, setJobPostId] = useState<number | null>(null);
  const [workDates, setWorkDates] = useState<string[] | null>(null);
  const empty = jobs.data !== undefined && jobs.data.content.length === 0;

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
      title={title}
      cancelLabel="닫기"
      closeDisabled={send.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={send.isPending}
          type="submit"
          form={formId}
          disabled={
            send.isPending || jobPostId === null || workDates === null || workDates.length === 0
          }
        >
          제안 보내기
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          {jobs.isPending && <SkeletonRows rows={2} />}
          {jobs.isLoadingError && (
            <AreaError error={jobs.error} onRetry={() => void jobs.refetch()} />
          )}
          <RefetchNotice query={jobs} />
          {empty && (
            <Text>
              제안하려면 모집중인 공고가 있어야 해요. <Link href="/jobs/new">공고 등록</Link>
            </Text>
          )}
          {jobs.data !== undefined && !empty && (
            <RadioList
              label="제안할 공고"
              htmlName="jobPostId"
              controlClassName="offer-jobs"
              isRequired
              value={jobPostId === null ? '' : String(jobPostId)}
              onChange={(value) => {
                setJobPostId(Number(value));
                setWorkDates(null);
              }}
            >
              {jobs.data.content.map((job) => (
                <JobOption key={job.id} job={job} availableDates={availableDates} />
              ))}
            </RadioList>
          )}
          {jobPostId !== null && (
            <OfferDates
              jobPostId={jobPostId}
              availableDates={availableDates}
              workDates={workDates}
              onDates={setWorkDates}
            />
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
        </VStack>
      </form>
    </Modal>
  );
}
