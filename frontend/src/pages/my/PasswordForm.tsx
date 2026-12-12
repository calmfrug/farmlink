import type { FormEvent } from 'react';
import { useChangePassword, type ChangePasswordRequest } from '../../api/hooks/useMe';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { useToast } from '../../components/Toast';
import { useForm } from '../../lib/useForm';
import { newPasswordRule, required, type Rules } from '../../lib/validation';

const INITIAL: ChangePasswordRequest = { currentPassword: '', newPassword: '' };

const RULES: Rules<ChangePasswordRequest> = {
  currentPassword: [required],
  newPassword: [required, newPasswordRule],
};

export function PasswordForm() {
  const form = useForm(INITIAL, RULES);
  const changePassword = useChangePassword();
  const toast = useToast();

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    changePassword.mutate(form.values, {
      onSuccess: () => {
        form.reset();
        toast.show('비밀번호를 바꿨습니다.');
      },
      onError: (error) => form.showError(error, element),
    });
  }

  return (
    <form aria-label="비밀번호 변경" noValidate onSubmit={submit} className="flex flex-col gap-6">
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
      />
      <Button type="submit" className="self-end" disabled={changePassword.isPending}>
        {changePassword.isPending ? '처리 중...' : '변경'}
      </Button>
    </form>
  );
}
