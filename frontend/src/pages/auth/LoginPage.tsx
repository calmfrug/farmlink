import { useEffect, useId, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import type { LoginRequest } from '../../api/hooks/useAuthMutations';
import { useAuth } from '../../auth/useAuth';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { useToast } from '../../components/Toast';
import { errorView } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { required, type Rules } from '../../lib/validation';

const RULES: Rules<LoginRequest> = { email: [required], password: [required] };
const WRONG_CREDENTIALS = '이메일 또는 비밀번호가 올바르지 않습니다.';
const LOCKED_SUBMIT_MS = 10_000;

export function LoginPage() {
  const titleId = useId();
  const [params] = useSearchParams();
  const { login } = useAuth();
  const toast = useToast();
  const form = useForm<LoginRequest>({ email: '', password: '' }, RULES);
  const [formError, setFormError] = useState<string | null>(null);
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
      setFormError(WRONG_CREDENTIALS);
      return;
    }
    const view = errorView(error, 'form');
    switch (view.display) {
      case 'form':
        setFormError(view.message);
        setLocked(error instanceof ApiError && error.code === 'LOGIN_LOCKED');
        return;
      case 'field':
        if (!form.showServerErrors(view.fieldErrors, element)) {
          setFormError(view.message);
        }
        return;
      case 'toast':
      case 'area':
      case 'forbidden':
      case 'notFound':
      case 'redirect':
        toast.show(view.message, 'error');
    }
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    setFormError(null);
    if (!form.validateAll(element)) {
      return;
    }
    login.mutate(form.values, { onError: (error) => showError(error, element) });
  }

  return (
    <section className="mx-auto max-w-xl pb-6 pt-10">
      <h1 id={titleId} className="text-2xl font-bold tracking-tight text-text">
        로그인
      </h1>
      {params.get('signup') === '1' && (
        <p className="mt-6 rounded-xl bg-bg px-4 py-3 text-sm text-text">
          가입했습니다. 로그인하세요.
        </p>
      )}
      <form
        aria-labelledby={titleId}
        noValidate
        onSubmit={submit}
        className="mt-6 flex flex-col gap-6 rounded-3xl bg-surface p-6"
      >
        {formError !== null && <FormErrorBox message={formError} />}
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
        <Button type="submit" size="lg" className="w-full" disabled={login.isPending || locked}>
          {login.isPending ? '처리 중...' : '로그인'}
        </Button>
      </form>
      <p className="mt-4 text-sm text-text-sub">
        비밀번호를 잊으셨다면 관리자에게 임시 비밀번호 발급을 요청하세요.
      </p>
    </section>
  );
}
