import { useId, type FormEvent } from 'react';
import { Link } from '@astryxdesign/core/Link';
import {
  useRequestPasswordReset,
  type PasswordResetRequest,
} from '../../api/hooks/useAuthMutations';
import { AccountCard } from '../../components/AccountCard';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { useForm } from '../../lib/useForm';
import { emailRule, required, type Rules } from '../../lib/validation';

const RULES: Rules<PasswordResetRequest> = { email: [required, emailRule] };

const INTRO =
  '가입한 이메일을 입력해 주세요. 관리자가 연락처로 본인인지 확인하고 임시 비밀번호를 알려요.';
const DONE = '요청을 받았어요. 관리자가 확인하면 가입한 연락처로 임시 비밀번호를 알려요.';

export function PasswordResetPage() {
  const titleId = useId();
  const request = useRequestPasswordReset();
  const form = useForm<PasswordResetRequest>({ email: '' }, RULES);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    request.mutate(form.values, { onError: (error) => form.showError(error, element) });
  }

  return (
    <AccountCard title="비밀번호 재설정 요청" titleId={titleId}>
      {request.isSuccess ? (
        <p>{DONE}</p>
      ) : (
        <>
          <p>{INTRO}</p>
          <form className="form-stack" aria-labelledby={titleId} noValidate onSubmit={submit}>
            {form.formError !== null && <FormErrorBox message={form.formError} />}
            <Input
              label="이메일"
              name="email"
              type="email"
              autoComplete="email"
              value={form.values.email}
              onChange={(event) => form.change('email', event.target.value)}
              onBlur={() => form.blur('email')}
              error={form.errors.email}
            />
            <Button
              pending={request.isPending}
              type="submit"
              size="lg"
              width="100%"
              disabled={request.isPending}
            >
              재설정 요청
            </Button>
          </form>
        </>
      )}
      <footer className="account-links">
        <Link href="/login">로그인으로 돌아가기</Link>
      </footer>
    </AccountCard>
  );
}
