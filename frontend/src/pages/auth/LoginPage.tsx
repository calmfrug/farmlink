import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import type { LoginRequest } from '../../api/hooks/useAuthMutations';
import { useAuth } from '../../auth/useAuth';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PagePanel, Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { PageNotice } from '../../components/PageNotice';
import { OTP_HINT, SESSION_EXPIRED_MESSAGE } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { otpRule, required, type Rules } from '../../lib/validation';

const RULES: Rules<LoginRequest> = { email: [required], password: [required] };
const RULES_WITH_OTP: Rules<LoginRequest> = { ...RULES, otp: [otpRule] };
const WRONG_CREDENTIALS = '이메일 또는 비밀번호가 올바르지 않아요.';
const LOCKED_SUBMIT_MS = 10_000;

export function LoginPage() {
  const titleId = useId();
  const [params] = useSearchParams();
  const { login } = useAuth();
  const [otpShown, setOtpShown] = useState(false);
  const form = useForm<LoginRequest>(
    { email: '', password: '', otp: '' },
    otpShown ? RULES_WITH_OTP : RULES,
  );
  const [locked, setLocked] = useState(false);
  const formRef = useRef<HTMLFormElement>(null);

  useEffect(() => {
    const otp = formRef.current?.elements.namedItem('otp');
    if (otpShown && otp instanceof HTMLInputElement) {
      otp.focus();
    }
  }, [otpShown]);

  useEffect(() => {
    if (!locked) {
      return;
    }
    const timer = setTimeout(() => setLocked(false), LOCKED_SUBMIT_MS);
    return () => clearTimeout(timer);
  }, [locked]);

  function changeEmail(email: string): void {
    form.change('email', email);
    if (otpShown) {
      setOtpShown(false);
      form.change('otp', '');
    }
  }

  function showError(error: unknown, element: HTMLFormElement): void {
    if (error instanceof ApiError && error.code === 'OTP_REQUIRED') {
      setOtpShown(true);
      return;
    }
    if (error instanceof ApiError && error.code === 'OTP_INVALID') {
      form.change('otp', '');
      form.showError(error, element);
      return;
    }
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
    const { email, password, otp } = form.values;
    login.mutate(otpShown ? { email, password, otp } : { email, password }, {
      onError: (error) => showError(error, element),
    });
  }

  return (
    <Page width="form">
      <VStack as="section" gap={6}>
        <PageHeader title="로그인" titleId={titleId} />
        {params.get('signup') === '1' && (
          <PageNotice tone="positive" message="가입했어요. 로그인해 주세요." />
        )}
        {params.get('expired') === '1' && (
          <PageNotice tone="neutral" message={SESSION_EXPIRED_MESSAGE} />
        )}
        <PagePanel>
          <form ref={formRef} aria-labelledby={titleId} noValidate onSubmit={submit}>
            <VStack gap={4}>
              {form.formError !== null && <FormErrorBox message={form.formError} />}
              <Input
                label="이메일"
                name="email"
                type="email"
                autoComplete="username"
                value={form.values.email}
                onChange={(event) => changeEmail(event.target.value)}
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
              {otpShown && (
                <Input
                  label="인증번호"
                  name="otp"
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  maxLength={6}
                  hint={OTP_HINT}
                  value={form.values.otp}
                  onChange={(event) => form.change('otp', event.target.value)}
                  onBlur={() => form.blur('otp')}
                  error={form.errors.otp}
                />
              )}
              <Button
                pending={login.isPending}
                type="submit"
                size="lg"
                width="100%"
                disabled={login.isPending || locked}
              >
                로그인
              </Button>
            </VStack>
          </form>
        </PagePanel>
        <HStack justify="between" wrap="wrap" gap={4}>
          <Link href="/password-reset">비밀번호를 잊었나요?</Link>
          <HStack gap={2}>
            <Text color="secondary">계정이 없나요?</Text>
            <Link href="/signup">가입</Link>
          </HStack>
        </HStack>
      </VStack>
    </Page>
  );
}
