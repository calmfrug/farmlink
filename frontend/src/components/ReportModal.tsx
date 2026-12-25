import { VStack } from '@astryxdesign/core/VStack';
import { useId, type FormEvent } from 'react';
import { useCodes } from '../api/hooks/useCodes';
import { useCreateReport } from '../api/hooks/useReports';
import { ApiError } from '../api/client';
import { isRetryable } from '../api/queryClient';
import { showsInForm } from '../lib/errors';
import { useDraft } from '../lib/useDraft';
import { useForm } from '../lib/useForm';
import { reportContentRule, required, type Rules } from '../lib/validation';
import { AreaError } from './AreaError';
import { Button } from './Button';
import { DraftNotice } from './DraftNotice';
import { FormErrorBox } from './FormErrorBox';
import { Select } from './Select';
import { Textarea } from './Textarea';
import { Modal } from './Modal';

type ReportValues = { reasonType: string; content: string };

const INITIAL: ReportValues = { reasonType: '', content: '' };

const RULES: Rules<ReportValues> = {
  reasonType: [required],
  content: [reportContentRule],
};

type ReportModalProps = {
  targetId: number;
  jobPostId?: number;
  applicationId?: number;
  seekerPostId?: number;
  onClose: () => void;
};

function serverMessageOutsideForm(error: unknown): string | null {
  if (!(error instanceof ApiError) || error.code !== 'INVALID_INPUT') {
    return null;
  }
  const outside = error.fieldErrors.filter(({ field }) => !Object.hasOwn(INITIAL, field));
  return outside.length === 0 ? null : outside.map(({ message }) => message).join(' ');
}

export function ReportModal({
  targetId,
  jobPostId,
  applicationId,
  seekerPostId,
  onClose,
}: ReportModalProps) {
  const formId = useId();
  const reasons = useCodes('REPORT_REASON');
  const create = useCreateReport();
  const draft = useDraft(
    ['report', targetId, jobPostId, applicationId, seekerPostId].map((id) => id ?? '').join('.'),
  );
  const form = useForm(INITIAL, RULES, {}, draft);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    create.mutate(
      {
        targetId,
        ...(jobPostId === undefined ? {} : { jobPostId }),
        ...(applicationId === undefined ? {} : { applicationId }),
        ...(seekerPostId === undefined ? {} : { seekerPostId }),
        reasonType: form.values.reasonType,
        content: form.values.content,
      },
      {
        onSuccess: onClose,
        onError: (error) => {
          if (!showsInForm(error)) {
            if (!isRetryable(error)) {
              onClose();
            }
            return;
          }
          form.showError(error, element);
          const outside = serverMessageOutsideForm(error);
          if (outside !== null) {
            form.showFormError(outside);
          }
        },
      },
    );
  }

  return (
    <Modal
      title="신고하기"
      closeDisabled={create.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={create.isPending}
          type="submit"
          form={formId}
          variant="danger"
          disabled={create.isPending || reasons.isLoadingError}
        >
          신고하기
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          <DraftNotice restored={form.restored} />
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          {reasons.isLoadingError ? (
            <AreaError error={reasons.error} onRetry={() => void reasons.refetch()} />
          ) : (
            <Select
              label="사유 유형"
              name="reasonType"
              value={form.values.reasonType}
              disabled={create.isPending}
              onChange={(event) => form.change('reasonType', event.target.value)}
              onBlur={() => form.blur('reasonType')}
              error={form.errors.reasonType}
            >
              <option value="">선택하세요</option>
              {(reasons.data ?? []).map(({ code, codeName }) => (
                <option key={code} value={code}>
                  {codeName}
                </option>
              ))}
            </Select>
          )}
          <Textarea
            label="신고 내용"
            name="content"
            value={form.values.content}
            disabled={create.isPending}
            onChange={(event) => form.change('content', event.target.value)}
            onBlur={() => form.blur('content')}
            error={form.errors.content}
          />
        </VStack>
      </form>
    </Modal>
  );
}
