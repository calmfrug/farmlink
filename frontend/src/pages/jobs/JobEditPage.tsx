import { useRef, useState, type FormEvent } from 'react';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { flushSync } from 'react-dom';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import {
  useDeleteJobFile,
  useUpdateJob,
  useUploadJobFile,
  type JobUpdateRequest,
} from '../../api/hooks/useJobMutations';
import { useAuth } from '../../auth/useAuth';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { AttachmentField, type AttachmentItem } from '../../components/AttachmentField';
import { Columns } from '../../components/Columns';
import { DraftNotice } from '../../components/DraftNotice';
import { Forbidden } from '../../components/Forbidden';
import { FormActions } from '../../components/FormActions';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { useToast } from '../../components/Toast';
import { errorView } from '../../lib/errors';
import { withSeparators } from '../../lib/format';
import { useDraft } from '../../lib/useDraft';
import { useForm } from '../../lib/useForm';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import { photoErrors, withoutSeparators } from '../../lib/validation';
import { viewerOf } from './applyButton';
import {
  JOB_FORM_DEPENDENTS,
  JobFormFields,
  editRulesOf,
  type CurrentCodes,
  type JobFormValues,
} from './JobFormFields';
import { JobPreview } from './JobPreview';
import { JobNotFound } from './JobNotFound';
import { isEntityId } from '../../lib/ids';

const MY_JOBS = '/my/jobs';
const UNCHANGED_ID = 'job-edit-unchanged';
const RESTRICTED = '지원한 사람이 있어서 설명과 사진만 바꿀 수 있어요.';
const LOCKED_STATUSES: readonly JobDetail['status'][] = [
  'CLOSED',
  'COMPLETED',
  'CANCELED',
  'HIDDEN',
];
const TEXT_FIELDS = [
  'title',
  'regionCode',
  'cropCode',
  'workTypeCode',
  'address',
  'startTime',
  'endTime',
] as const;

type PendingAction =
  | { kind: 'save'; body: JobUpdateRequest }
  | { kind: 'upload'; files: File[] }
  | { kind: 'delete'; fileId: number };

type FailedPhoto = { key: string; name: string; error: string };

function valuesOf(job: JobDetail): JobFormValues {
  return {
    title: job.title ?? '',
    regionCode: job.regionCode ?? '',
    cropCode: job.cropCode ?? '',
    workTypeCode: job.workTypeCode ?? '',
    workDetail: job.workDetail ?? '',
    address: job.address ?? '',
    latitude: job.latitude ?? null,
    longitude: job.longitude ?? null,
    workDates: [...(job.workDates ?? [])].sort(),
    startTime: job.startTime ?? '',
    endTime: job.endTime ?? '',
    restMinutes: String(job.restMinutes),
    headcount: String(job.headcount ?? ''),
    payType: typeof job.hourlyWage === 'number' ? 'HOURLY' : 'DAILY',
    dailyWage: typeof job.hourlyWage === 'number' ? '' : withSeparators(String(job.dailyWage)),
    hourlyWage: typeof job.hourlyWage === 'number' ? withSeparators(String(job.hourlyWage)) : '',
    description: job.description ?? '',
  };
}

function currentCodes(job: JobDetail): CurrentCodes {
  const option = (code: string | undefined, name: string | undefined) =>
    code === undefined ? undefined : { code, codeName: name ?? code };
  return {
    regionCode: option(job.regionCode, job.regionName),
    cropCode: option(job.cropCode, job.cropName),
    workTypeCode: option(job.workTypeCode, job.workTypeName),
  };
}

function changedFields(
  values: JobFormValues,
  initial: JobFormValues,
  restricted: boolean,
): JobUpdateRequest {
  const body: JobUpdateRequest = {};
  if (values.description !== initial.description) {
    body.description = values.description === '' ? null : values.description;
  }
  if (restricted) {
    return body;
  }
  const workDetail = values.workDetail.trim();
  if (workDetail !== initial.workDetail) {
    body.workDetail = workDetail === '' ? null : workDetail;
  }
  for (const key of TEXT_FIELDS) {
    if (values[key] !== initial[key]) {
      body[key] = values[key];
    }
  }
  if (values.headcount !== initial.headcount) {
    body.headcount = Number(values.headcount);
  }
  if (values.restMinutes !== initial.restMinutes) {
    body.restMinutes = Number(values.restMinutes);
  }
  const wageKey = values.payType === 'HOURLY' ? 'hourlyWage' : 'dailyWage';
  const wage = withoutSeparators(values[wageKey]);
  if (values.payType !== initial.payType || wage !== withoutSeparators(initial[wageKey])) {
    body[wageKey] = Number(wage);
  }
  if (
    values.latitude !== null &&
    values.longitude !== null &&
    (values.latitude !== initial.latitude || values.longitude !== initial.longitude)
  ) {
    body.latitude = values.latitude;
    body.longitude = values.longitude;
  }
  if (values.workDates.join() !== initial.workDates.join()) {
    body.workDates = values.workDates;
  }
  return body;
}

function serverFiles(job: JobDetail): { id: number; name: string }[] {
  return (job.files ?? []).flatMap((file) =>
    typeof file.id === 'number' ? [{ id: file.id, name: file.originalName ?? '' }] : [],
  );
}

function isFileError(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    (error.code === 'FILE_INVALID' || error.code === 'PAYLOAD_TOO_LARGE')
  );
}

function isStale(error: unknown): boolean {
  return error instanceof ApiError && error.code === 'INVALID_STATE';
}

function isRestricted(job: JobDetail): boolean {
  return job.status === 'OPEN' && job.hasActiveApplications === true;
}

function JobEditForm({
  job,
  refreshing,
  onStale,
}: {
  job: JobDetail;
  refreshing: boolean;
  onStale: () => void;
}) {
  const [initial] = useState(() => valuesOf(job));
  const [rules] = useState(() => editRulesOf(initial));
  const restricted = isRestricted(job);
  const draft = useDraft(`job-edit.${job.id}`, restricted ? ['description'] : undefined);
  const form = useForm(initial, rules, JOB_FORM_DEPENDENTS, draft);
  const update = useUpdateJob(job.id);
  const upload = useUploadJobFile(job.id);
  const remove = useDeleteJobFile(job.id);
  const navigate = useNavigate();
  const toast = useToast();
  const formRef = useRef<HTMLFormElement>(null);
  const nextKey = useRef(0);
  const [failed, setFailed] = useState<FailedPhoto[]>([]);
  const [uploading, setUploading] = useState(false);
  const files = serverFiles(job);
  const body = changedFields(form.values, initial, restricted);
  const unchanged = Object.keys(body).length === 0;
  const photoBusy = uploading || remove.isPending || refreshing;
  const showUnchanged = unchanged && !update.isPending && !photoBusy;
  const [leaving, setLeaving] = useState(false);
  const leaveGuard = useLeaveGuard(!unchanged && !leaving, 'edit');

  function addFailed(name: string, error: string): void {
    nextKey.current += 1;
    const key = `failed-${nextKey.current}`;
    setFailed((current) => [...current, { key, name, error }]);
  }

  function showActionError(error: unknown): void {
    const element = formRef.current;
    if (error instanceof ApiError && error.code === 'INVALID_INPUT' && element !== null) {
      form.showError(error, element);
      return;
    }
    toast.show(errorView(error, 'action').message, 'error');
    if (isStale(error)) {
      onStale();
    }
  }

  async function uploadInOrder(picked: readonly File[]): Promise<void> {
    setUploading(true);
    for (const file of picked) {
      try {
        await upload.mutateAsync(file);
      } catch (error) {
        if (!isFileError(error)) {
          showActionError(error);
          break;
        }
        addFailed(file.name, errorView(error, 'form').message);
      }
    }
    setUploading(false);
  }

  function run(action: PendingAction): void {
    switch (action.kind) {
      case 'save':
        update.mutate(action.body, {
          onSuccess: () => {
            toast.show('저장했어요');
            flushSync(() => setLeaving(true));
            void navigate(MY_JOBS);
          },
          onError: (error) => {
            if (formRef.current !== null) {
              form.showError(error, formRef.current);
            }
            if (isStale(error)) {
              onStale();
            }
          },
        });
        return;
      case 'upload':
        void uploadInOrder(action.files);
        return;
      case 'delete':
        remove.mutate(action.fileId, { onError: showActionError });
        return;
    }
  }

  function pick(picked: File[]): void {
    const errors = photoErrors(picked, files.length);
    picked.forEach((file, index) => {
      const error = errors[index];
      if (error !== null && error !== undefined) {
        addFailed(file.name, error);
      }
    });
    const valid = picked.filter((_file, index) => errors[index] === null);
    if (valid.length > 0) {
      run({ kind: 'upload', files: valid });
    }
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (unchanged || !form.validateForSubmit(event.currentTarget)) {
      return;
    }
    run({ kind: 'save', body });
  }

  const items: AttachmentItem[] = [
    ...files.map(({ id, name }) => ({
      key: `file-${id}`,
      name,
      error: null,
      src: `/api/files/${id}/thumbnail`,
    })),
    ...failed,
  ];

  function removeItem(key: string): void {
    const file = files.find(({ id }) => `file-${id}` === key);
    if (file === undefined) {
      setFailed((current) => current.filter((item) => item.key !== key));
      return;
    }
    run({ kind: 'delete', fileId: file.id });
  }

  return (
    <>
      <Columns
        side={
          <JobPreview
            values={form.values}
            posterRating={job.poster.avgRating}
            current={currentCodes(job)}
          />
        }
      >
        <form ref={formRef} aria-label="공고 수정" noValidate onSubmit={submit}>
          <VStack gap={6}>
            <DraftNotice restored={form.restored} />
            {form.formError !== null && <FormErrorBox message={form.formError} />}
            <JobFormFields
              form={form}
              restricted={restricted}
              current={currentCodes(job)}
              photos={
                <AttachmentField
                  label="사진"
                  mark="optional"
                  listLabel="사진 목록"
                  items={items}
                  disabled={photoBusy}
                  onPick={pick}
                  onRemove={removeItem}
                />
              }
            />
            <FormActions
              note={
                showUnchanged && (
                  <Text id={UNCHANGED_ID} color="secondary">
                    바꾼 내용이 없어요.
                  </Text>
                )
              }
            >
              <Button variant="secondary" size="lg" onClick={() => void navigate(MY_JOBS)}>
                취소
              </Button>
              <Button
                pending={update.isPending}
                type="submit"
                size="lg"
                disabled={unchanged || update.isPending || photoBusy}
                aria-describedby={showUnchanged ? UNCHANGED_ID : undefined}
              >
                저장
              </Button>
            </FormActions>
          </VStack>
        </form>
      </Columns>
      {leaveGuard}
    </>
  );
}

function JobEditContent({ id }: { id: number }) {
  const detail = useJobDetail(id);
  const auth = useAuth();
  const [reloads, setReloads] = useState(0);
  if (auth.status !== 'member') {
    return <SkeletonRows rows={5} />;
  }
  return (
    <QueryArea query={detail} rows={5} notFound={<JobNotFound />}>
      {(job) => {
        if (viewerOf(job, auth.me) !== 'owner') {
          return <Forbidden home="user" />;
        }
        if (LOCKED_STATUSES.includes(job.status)) {
          return (
            <StatusPage title="수정할 수 없는 상태예요." link={{ to: MY_JOBS, label: '내 공고' }} />
          );
        }
        return (
          <>
            <PageHeader
              title="공고 수정"
              description={isRestricted(job) ? RESTRICTED : undefined}
            />
            <JobEditForm
              key={`${job.id}-${reloads}`}
              job={job}
              refreshing={detail.isFetching}
              onStale={() => setReloads((count) => count + 1)}
            />
          </>
        );
      }}
    </QueryArea>
  );
}

export function JobEditPage() {
  const { id } = useParams();
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? <JobEditContent id={Number(id)} /> : <JobNotFound />}
    </Page>
  );
}
