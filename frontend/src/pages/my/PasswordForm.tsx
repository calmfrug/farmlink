import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useEffect, type FormEvent } from 'react';
import { useChangePassword, type ChangePasswordRequest } from '../../api/hooks/useMe';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { useToast } from '../../components/Toast';
import { useForm, type Dependents } from '../../lib/useForm';
import {
  newPasswordConfirmRule,
  newPasswordRule,
  PASSWORD_HINT,
  required,
  type Rules,
} from '../../lib/validation';

type PasswordValues = ChangePasswordRequest & { newPasswordConfirm: string };

const INITIAL: PasswordValues = { currentPassword: '', newPassword: '', newPasswordConfirm: '' };

const RULES: Rules<PasswordValues> = {
  currentPassword: [required],
  newPassword: [required, newPasswordRule],
  newPasswordConfirm: [required, newPasswordConfirmRule],
};

const DEPENDENTS: Dependents<PasswordValues> = { newPassword: ['newPasswordConfirm'] };

function toRequest(values: PasswordValues): ChangePasswordRequest {
  return { currentPassword: values.currentPassword, newPassword: values.newPassword };
}

export function PasswordForm({ onDirtyChange }: { onDirtyChange?: (dirty: boolean) => void }) {
  const form = useForm(INITIAL, RULES, DEPENDENTS);
  const changePassword = useChangePassword();
  const toast = useToast();
  const dirty = Object.values(form.values).some((value) => value !== '');
  useEffect(() => onDirtyChange?.(dirty), [dirty, onDirtyChange]);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    changePassword.mutate(toRequest(form.values), {
      onSuccess: () => {
        form.reset();
        toast.show('비밀번호를 바꿨어요');
      },
      onError: (error) => form.showError(error, element),
    });
  }

  return (
    <form aria-label="비밀번호 변경" noValidate onSubmit={submit}>
      <VStack gap={6}>
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <Input
          label="현재 비밀번호"
          name="currentPassword"
          type="password"
          autoComplete="current-password"
          value={form.values.currentPassword}
          onChange={(event) => form.change('currentPassword', event.target.value)}
          onBlur={() => form.blur('currentPassword')}
          error={form.errors.currentPassword}
        />
        <Input
          label="새 비밀번호"
          name="newPassword"
          type="password"
          autoComplete="new-password"
          value={form.values.newPassword}
          onChange={(event) => form.change('newPassword', event.target.value)}
          onBlur={() => form.blur('newPassword')}
          error={form.errors.newPassword}
          hint={PASSWORD_HINT}
        />
        <Input
          label="새 비밀번호 확인"
          name="newPasswordConfirm"
          type="password"
          autoComplete="new-password"
          value={form.values.newPasswordConfirm}
          onChange={(event) => form.change('newPasswordConfirm', event.target.value)}
          onBlur={() => form.blur('newPasswordConfirm')}
          error={form.errors.newPasswordConfirm}
        />
        <HStack justify="end">
          <Button
            pending={changePassword.isPending}
            type="submit"
            variant="secondary"
            disabled={changePassword.isPending}
          >
            변경
          </Button>
        </HStack>
      </VStack>
    </form>
  );
}
