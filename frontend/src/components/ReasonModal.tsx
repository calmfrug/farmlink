import { VStack } from '@astryxdesign/core/VStack';
import { useId, type FormEvent } from 'react';
import { isRetryable } from '../api/queryClient';
import { showsInForm } from '../lib/errors';
import { useForm } from '../lib/useForm';
import { optionalReasonRule, reasonRule, type Rules } from '../lib/validation';
import { Button } from './Button';
import { FormErrorBox } from './FormErrorBox';
import { Textarea } from './Textarea';
import { Modal } from './Modal';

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
  destructive?: boolean;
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
  destructive = true,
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
        if (showsInForm(error)) {
          form.showError(error, element);
          return;
        }
        if (!isRetryable(error)) {
          onClose();
        }
      },
    });
  }

  return (
    <Modal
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
          variant={destructive ? 'danger' : 'primary'}
          disabled={pending}
        >
          {confirmLabel}
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <Textarea
            label={label}
            name="reason"
            value={form.values.reason}
            disabled={pending}
            onChange={(event) => form.change('reason', event.target.value)}
            onBlur={() => form.blur('reason')}
            error={form.errors.reason}
          />
        </VStack>
      </form>
    </Modal>
  );
}
