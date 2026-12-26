import { VStack } from '@astryxdesign/core/Layout';
import { useRef, useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import type { JobDetail } from '../../api/hooks/useJobs';
import { uploadJobFile, useCreateJob } from '../../api/hooks/useJobMutations';
import { Button } from '../../components/Button';
import { AttachmentField, type AttachmentItem } from '../../components/AttachmentField';
import { Columns } from '../../components/Columns';
import { DraftNotice } from '../../components/DraftNotice';
import { FormActions } from '../../components/FormActions';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { useToast } from '../../components/Toast';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import { fill } from '../../lib/limits';
import { useDraft } from '../../lib/useDraft';
import { useForm } from '../../lib/useForm';
import { photoErrors } from '../../lib/validation';
import {
  EMPTY_JOB_FORM,
  JOB_FORM_DEPENDENTS,
  JOB_FORM_RULES,
  JobFormFields,
  createBody,
} from './JobFormFields';
import { JobPreview } from './JobPreview';

type PickedPhoto = { key: string; file: File };

const MY_JOBS = '/my/jobs';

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
  const draft = useDraft('job-new');
  const form = useForm(EMPTY_JOB_FORM, JOB_FORM_RULES, JOB_FORM_DEPENDENTS, draft);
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
  const items: AttachmentItem[] = photos.map(({ key, file }, index) => ({
    key,
    file,
    name: file.name,
    error: errors[index] ?? null,
  }));
  const [leaving, setLeaving] = useState(false);
  const dirty = JSON.stringify(form.values) !== JSON.stringify(EMPTY_JOB_FORM) || photos.length > 0;
  const leaveGuard = useLeaveGuard(dirty && !leaving);

  function leave(to: string): void {
    flushSync(() => setLeaving(true));
    void navigate(to);
  }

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
        fill('사진 {FAILED}장을 올리지 못했어요. 수정 화면에서 다시 올려 주세요.', {
          FAILED: failed,
        }),
        'error',
      );
      leave(`/jobs/${job.id}/edit`);
      return;
    }
    toast.show('공고를 올렸어요');
    leave(MY_JOBS);
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    create.mutate(
      { body: createBody(form.values), requestKey: draft.requestKey },
      {
        onSuccess: (job) => void finish(job),
        onError: (error) => form.showError(error, element),
      },
    );
  }

  return (
    <Page>
      <PageHeader title="공고 등록" />
      <Columns side={<JobPreview values={form.values} />}>
        <form aria-label="공고 등록" noValidate onSubmit={submit}>
          <VStack gap={6}>
            <DraftNotice restored={form.restored} more="사진을 골랐다면 다시 골라 주세요." />
            {form.formError !== null && <FormErrorBox message={form.formError} />}
            <JobFormFields
              form={form}
              restricted={false}
              photos={
                <AttachmentField
                  label="사진"
                  mark="optional"
                  listLabel="사진 목록"
                  items={items}
                  disabled={busy}
                  onPick={pick}
                  onRemove={(key) => setPhotos(photos.filter((photo) => photo.key !== key))}
                />
              }
            />
            <FormActions>
              <Button
                variant="secondary"
                size="lg"
                disabled={busy}
                onClick={() => void navigate(MY_JOBS)}
              >
                취소
              </Button>
              <Button pending={busy} type="submit" size="lg" disabled={busy}>
                등록
              </Button>
            </FormActions>
          </VStack>
        </form>
      </Columns>
      {leaveGuard}
    </Page>
  );
}
