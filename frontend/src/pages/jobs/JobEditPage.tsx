import { useRef, useState, type FormEvent } from 'react';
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
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FileList, type FileListItem } from '../../components/FileList';
import { Forbidden } from '../../components/Forbidden';
import { FormErrorBox } from '../../components/FormErrorBox';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { useToast } from '../../components/Toast';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { errorView } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { photoErrors } from '../../lib/validation';
import { viewerOf } from './applyButton';
import {
  JOB_FORM_DEPENDENTS,
  JOB_FORM_RULES,
  JobFormFields,
  PhotoPicker,
  type CurrentCodes,
  type JobFormValues,
} from './JobFormFields';
import { JobNotFound } from './JobNotFound';
import { isEntityId } from '../../lib/ids';

const MY_JOBS = '/my/jobs';
const LOCKED_STATUSES: readonly JobDetail['status'][] = ['CLOSED', 'COMPLETED', 'CANCELED'];
const REAPPROVAL = '저장하면 승인 대기로 돌아가고 승인 전까지 검색에 보이지 않습니다.';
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
    address: job.address ?? '',
    workDates: [...(job.workDates ?? [])].sort(),
    startTime: job.startTime ?? '',
    endTime: job.endTime ?? '',
    headcount: String(job.headcount ?? ''),
    dailyWage: String(job.dailyWage ?? ''),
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
  for (const key of TEXT_FIELDS) {
    if (values[key] !== initial[key]) {
      body[key] = values[key];
    }
  }
  if (values.headcount !== initial.headcount) {
    body.headcount = Number(values.headcount);
  }
  if (values.dailyWage !== initial.dailyWage) {
    body.dailyWage = Number(values.dailyWage);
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
  const form = useForm(initial, JOB_FORM_RULES, JOB_FORM_DEPENDENTS);
  const update = useUpdateJob(job.id);
  const upload = useUploadJobFile(job.id);
  const remove = useDeleteJobFile(job.id);
  const navigate = useNavigate();
  const toast = useToast();
  const formRef = useRef<HTMLFormElement>(null);
  const nextKey = useRef(0);
  const [pending, setPending] = useState<PendingAction | null>(null);
  const [failed, setFailed] = useState<FailedPhoto[]>([]);
  const [uploading, setUploading] = useState(false);
  const restricted = job.status === 'OPEN' && job.hasActiveApplications === true;
  const needsConfirm = job.status === 'OPEN' && job.hasActiveApplications !== true;
  const files = serverFiles(job);
  const body = changedFields(form.values, initial, restricted);
  const unchanged = Object.keys(body).length === 0;
  const photoBusy = uploading || remove.isPending || refreshing;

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
            toast.show('저장했습니다.');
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

  function request(action: PendingAction): void {
    if (needsConfirm) {
      setPending(action);
      return;
    }
    run(action);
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
      request({ kind: 'upload', files: valid });
    }
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (unchanged || !form.validateForSubmit(event.currentTarget)) {
      return;
    }
    request({ kind: 'save', body });
  }

  const items: FileListItem[] = [
    ...files.map(({ id, name }) => ({ key: `file-${id}`, name, error: null })),
    ...failed,
  ];

  function removeItem(key: string): void {
    const file = files.find(({ id }) => `file-${id}` === key);
    if (file === undefined) {
      setFailed((current) => current.filter((item) => item.key !== key));
      return;
    }
    request({ kind: 'delete', fileId: file.id });
  }

  return (
    <>
      <form
        ref={formRef}
        aria-label="공고 수정"
        noValidate
        onSubmit={submit}
        className="flex max-w-xl flex-col gap-6 rounded-3xl bg-surface p-6"
      >
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <JobFormFields form={form} restricted={restricted} current={currentCodes(job)} />
        <div className="flex flex-col gap-4">
          <PhotoPicker onPick={pick} disabled={photoBusy} />
          <FileList label="사진 목록" items={items} disabled={photoBusy} onRemove={removeItem} />
        </div>
        <div className="flex gap-2">
          <Button variant="secondary" size="lg" onClick={() => void navigate(MY_JOBS)}>
            취소
          </Button>
          <Button
            pending={update.isPending}
            type="submit"
            size="lg"
            className="flex-1"
            disabled={unchanged || update.isPending || photoBusy}
          >
            저장
          </Button>
        </div>
      </form>
      {pending !== null && (
        <GlassModal
          title={REAPPROVAL}
          onClose={() => setPending(null)}
          actions={
            <Button
              className="flex-1"
              onClick={() => {
                setPending(null);
                run(pending);
              }}
            >
              확인
            </Button>
          }
        />
      )}
    </>
  );
}

function JobEditContent({ id }: { id: number }) {
  const detail = useJobDetail(id);
  const auth = useAuth();
  const [reloads, setReloads] = useState(0);
  if (detail.isPending || auth.status !== 'member') {
    return <SkeletonRows rows={5} />;
  }
  if (detail.isError && errorView(detail.error, 'query').display === 'notFound') {
    return <JobNotFound />;
  }
  if (detail.isError && detail.data === undefined) {
    return <AreaError error={detail.error} onRetry={() => void detail.refetch()} />;
  }
  const job = detail.data;
  if (viewerOf(job, auth.me) !== 'owner') {
    return <Forbidden home="user" />;
  }
  if (LOCKED_STATUSES.includes(job.status)) {
    return (
      <StatusPage title="수정할 수 없는 상태입니다." link={{ to: MY_JOBS, label: '내 공고' }} />
    );
  }
  return (
    <>
      <h1 className="text-2xl font-bold tracking-tight text-text">공고 수정</h1>
      <JobEditForm
        key={`${job.id}-${reloads}`}
        job={job}
        refreshing={detail.isFetching}
        onStale={() => setReloads((count) => count + 1)}
      />
    </>
  );
}

export function JobEditPage() {
  const { id } = useParams();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && isEntityId(id) ? <JobEditContent id={Number(id)} /> : <JobNotFound />}
    </div>
  );
}
