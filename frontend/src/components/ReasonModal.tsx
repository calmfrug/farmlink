import { useId, type FormEvent } from 'react';
import { ApiError, type ErrorCode } from '../api/client';
import { showsInForm } from '../lib/errors';
import { useForm } from '../lib/useForm';
import { optionalReasonRule, reasonRule, type Rules } from '../lib/validation';
import { Button } from './Button';
import { FormErrorBox } from './FormErrorBox';
import { Textarea } from './Textarea';
import { GlassModal } from './ui/glass/GlassModal';

type ReasonValues = { reason: string };

const RULES: Record<'required' | 'optional', Rules<ReasonValues>> = {
  required: { reason: [reasonRule] },
  optional: { reason: [optionalReasonRule] },
};

type ConfirmOptions = {
  onSuccess: () => void;
  onError: (error: unknown) => void;
};

type ReasonModalProps = {
  title: string;
  description?: string;
  label: string;
  mode: 'required' | 'optional';
  confirmLabel: string;
  pending: boolean;
  showMessageFor?: readonly ErrorCode[];
  onConfirm: (reason: string, options: ConfirmOptions) => void;
  onClose: () => void;
};

export function ReasonModal({
  title,
  description,
  label,
  mode,
  confirmLabel,
  pending,
  showMessageFor = [],
  onConfirm,
  onClose,
}: ReasonModalProps) {
  const formId = useId();
  const form = useForm<ReasonValues>({ reason: '' }, RULES[mode]);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    onConfirm(form.values.reason, {
      onSuccess: onClose,
      onError: (error) => {
        if (
          error instanceof ApiError &&
          error.code !== null &&
          showMessageFor.includes(error.code)
        ) {
          form.showFormError(error.message);
          return;
        }
        if (showsInForm(error)) {
          form.showError(error, element);
          return;
        }
        onClose();
      },
    });
  }

  return (
    <GlassModal
      title={title}
      {...(description === undefined ? {} : { description })}
      cancelLabel="닫기"
      closeDisabled={pending}
      onClose={onClose}
      actions={
        <Button
          pending={pending}
          type="submit"
          form={formId}
          variant="danger"
          className="flex-1"
          disabled={pending}
        >
          {confirmLabel}
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit} className="mt-4 flex flex-col gap-4">
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <Textarea
          label={mode === 'optional' ? `${label} (선택)` : label}
          name="reason"
          value={form.values.reason}
          disabled={pending}
          onChange={(event) => form.change('reason', event.target.value)}
          onBlur={() => form.blur('reason')}
          error={form.errors.reason}
        />
      </form>
    </GlassModal>
  );
}
