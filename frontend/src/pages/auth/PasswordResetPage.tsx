import { useId, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  useRequestPasswordReset,
  type PasswordResetRequest,
} from '../../api/hooks/useAuthMutations';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PageHeader } from '../../components/PageHeader';
import { CARD, FORM_PAGE, LINK } from '../../components/styles';
import { useForm } from '../../lib/useForm';
import { emailRule, required, type Rules } from '../../lib/validation';

const RULES: Rules<PasswordResetRequest> = { email: [required, emailRule] };

const INTRO =
  '가입한 이메일을 입력하면 관리자에게 비밀번호 재설정을 요청해요. 관리자가 가입한 연락처로 본인인지 확인한 뒤 임시 비밀번호를 알려 드려요.';
const DONE = '요청을 받았어요. 관리자가 확인한 뒤 가입한 연락처로 임시 비밀번호를 알려 드려요.';

function BackToLogin() {
  return (
    <Link to="/login" className={`${LINK} text-sm`}>
      로그인으로 돌아가기
    </Link>
  );
}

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
    <section className={FORM_PAGE}>
      <PageHeader title="비밀번호 재설정 요청" titleId={titleId} />
      {request.isSuccess ? (
        <div className={`${CARD} gap-6`}>
          <p className="text-sm text-fg-neutral">{DONE}</p>
          <BackToLogin />
        </div>
      ) : (
        <>
          <p className="text-sm text-fg-neutral-muted">{INTRO}</p>
          <form aria-labelledby={titleId} noValidate onSubmit={submit} className={`${CARD} gap-6`}>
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
              className="w-full"
              disabled={request.isPending}
            >
              재설정 요청
            </Button>
          </form>
          <BackToLogin />
        </>
      )}
    </section>
  );
}
