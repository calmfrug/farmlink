import { useRef, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import type { JobDetail } from '../../api/hooks/useJobs';
import { uploadJobFile, useCreateJob } from '../../api/hooks/useJobMutations';
import { Button } from '../../components/Button';
import { FileList } from '../../components/FileList';
import { FormErrorBox } from '../../components/FormErrorBox';
import { useToast } from '../../components/Toast';
import { fill } from '../../lib/limits';
import { useForm } from '../../lib/useForm';
import { photoErrors } from '../../lib/validation';
import {
  EMPTY_JOB_FORM,
  JOB_FORM_DEPENDENTS,
  JOB_FORM_RULES,
  JobFormFields,
  PhotoPicker,
  createBody,
} from './JobFormFields';

type PickedPhoto = { key: string; file: File };

const MY_JOBS = '/my/jobs';

function createdMessage(job: JobDetail): string {
  return job.status === 'OPEN'
    ? '공고를 등록했습니다.'
    : '공고를 등록했습니다. 관리자 승인 후 검색에 보입니다.';
}

async function uploadInOrder(jobId: number, files: readonly File[]): Promise<number> {
  let failed = 0;
  for (const file of files) {
    try {
      await uploadJobFile(jobId, file);
    } catch {
      failed += 1;
    }
  }
  return failed;
}

export function JobNewPage() {
  const form = useForm(EMPTY_JOB_FORM, JOB_FORM_RULES, JOB_FORM_DEPENDENTS);
  const create = useCreateJob();
  const navigate = useNavigate();
  const toast = useToast();
  const [photos, setPhotos] = useState<PickedPhoto[]>([]);
  const [uploading, setUploading] = useState(false);
  const nextKey = useRef(0);
  const busy = create.isPending || uploading;
  const errors = photoErrors(
    photos.map((photo) => photo.file),
    0,
  );
  const items = photos.map(({ key, file }, index) => ({
    key,
    name: file.name,
    error: errors[index] ?? null,
  }));

  function pick(files: File[]): void {
    const picked = files.map((file) => {
      nextKey.current += 1;
      return { key: String(nextKey.current), file };
    });
    setPhotos([...photos, ...picked]);
  }

  async function finish(job: JobDetail): Promise<void> {
    setUploading(true);
    const valid = photos
      .filter((_photo, index) => errors[index] === null)
      .map((photo) => photo.file);
    const failed = await uploadInOrder(job.id, valid);
    if (failed > 0) {
      toast.show(
        fill('사진 {FAILED}장을 올리지 못했습니다. 수정 화면에서 다시 올리세요.', {
          FAILED: failed,
        }),
        'error',
      );
      void navigate(`/jobs/${job.id}/edit`);
      return;
    }
    toast.show(createdMessage(job));
    void navigate(MY_JOBS);
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    create.mutate(createBody(form.values), {
      onSuccess: (job) => void finish(job),
      onError: (error) => form.showError(error, element),
    });
  }

  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">공고 등록</h1>
      <form
        aria-label="공고 등록"
        noValidate
        onSubmit={submit}
        className="flex max-w-xl flex-col gap-6 rounded-3xl bg-surface p-6"
      >
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <JobFormFields form={form} restricted={false} />
        <div className="flex flex-col gap-4">
          <PhotoPicker onPick={pick} disabled={busy} />
          <FileList
            label="사진 목록"
            items={items}
            disabled={busy}
            onRemove={(key) => setPhotos(photos.filter((photo) => photo.key !== key))}
          />
        </div>
        <div className="flex gap-2">
          <Button
            variant="secondary"
            size="lg"
            disabled={busy}
            onClick={() => void navigate(MY_JOBS)}
          >
            취소
          </Button>
          <Button type="submit" size="lg" className="flex-1" disabled={busy}>
            {busy ? '처리 중...' : '등록 요청'}
          </Button>
        </div>
      </form>
    </div>
  );
}
