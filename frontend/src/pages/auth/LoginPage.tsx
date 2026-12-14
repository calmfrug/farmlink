import { useEffect, useId, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import type { LoginRequest } from '../../api/hooks/useAuthMutations';
import { useAuth } from '../../auth/useAuth';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Callout } from '../../../seed-design/ui/callout';
import { Input } from '../../components/Input';
import { PageHeader } from '../../components/PageHeader';
import { CARD, FORM_PAGE, LINK } from '../../components/styles';
import { SESSION_EXPIRED_MESSAGE } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { required, type Rules } from '../../lib/validation';

const RULES: Rules<LoginRequest> = { email: [required], password: [required] };
const WRONG_CREDENTIALS = '이메일 또는 비밀번호가 올바르지 않아요.';
const LOCKED_SUBMIT_MS = 10_000;

export function LoginPage() {
  const titleId = useId();
  const [params] = useSearchParams();
  const { login } = useAuth();
  const form = useForm<LoginRequest>({ email: '', password: '' }, RULES);
  const [locked, setLocked] = useState(false);

  useEffect(() => {
    if (!locked) {
      return;
    }
    const timer = setTimeout(() => setLocked(false), LOCKED_SUBMIT_MS);
    return () => clearTimeout(timer);
  }, [locked]);

  function showError(error: unknown, element: HTMLFormElement): void {
    if (error instanceof ApiError && error.status === 401) {
      form.showFormError(WRONG_CREDENTIALS);
      return;
    }
    setLocked(error instanceof ApiError && error.code === 'LOGIN_LOCKED');
    form.showError(error, element);
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    login.mutate(form.values, { onError: (error) => showError(error, element) });
  }

  return (
    <section className={FORM_PAGE}>
      <PageHeader title="로그인" titleId={titleId} />
      {params.get('signup') === '1' && (
        <Callout tone="positive" description="가입했어요. 로그인해 주세요." />
      )}
      {params.get('expired') === '1' && (
        <Callout tone="neutral" description={SESSION_EXPIRED_MESSAGE} />
      )}
      <form aria-labelledby={titleId} noValidate onSubmit={submit} className={`${CARD} gap-6`}>
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <Input
          label="이메일"
          name="email"
          type="email"
          autoComplete="username"
          value={form.values.email}
          onChange={(event) => form.change('email', event.target.value)}
          onBlur={() => form.blur('email')}
          error={form.errors.email}
        />
        <Input
          label="비밀번호"
          name="password"
          type="password"
          autoComplete="current-password"
          value={form.values.password}
          onChange={(event) => form.change('password', event.target.value)}
          onBlur={() => form.blur('password')}
          error={form.errors.password}
        />
        <Button
          pending={login.isPending}
          type="submit"
          size="lg"
          className="w-full"
          disabled={login.isPending || locked}
        >
          로그인
        </Button>
      </form>
      <Link to="/password-reset" className={`${LINK} text-sm`}>
        비밀번호를 잊었나요?
      </Link>
    </section>
  );
}
