import { useId, type FormEvent } from 'react';
import { VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Text } from '@astryxdesign/core/Text';
import {
  useRequestPasswordReset,
  type PasswordResetRequest,
} from '../../api/hooks/useAuthMutations';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PagePanel, Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { useForm } from '../../lib/useForm';
import { emailRule, required, type Rules } from '../../lib/validation';

const RULES: Rules<PasswordResetRequest> = { email: [required, emailRule] };

const INTRO =
  '가입한 이메일을 입력하면 관리자에게 비밀번호 재설정을 요청해요. 관리자가 가입한 연락처로 본인을 확인한 뒤 임시 비밀번호를 알려요.';
const DONE = '요청을 받았어요. 관리자가 확인하면 가입한 연락처로 임시 비밀번호를 알려요.';

function BackToLogin() {
  return <Link href="/login">로그인으로 돌아가기</Link>;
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
    <Page width="form">
      <VStack as="section" gap={6}>
        <PageHeader title="비밀번호 재설정 요청" titleId={titleId} />
        {request.isSuccess ? (
          <PagePanel>
            <Text>{DONE}</Text>
            <BackToLogin />
          </PagePanel>
        ) : (
          <>
            <PagePanel>
              <Text color="secondary">{INTRO}</Text>
              <form aria-labelledby={titleId} noValidate onSubmit={submit}>
                <VStack gap={4}>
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
                </VStack>
              </form>
            </PagePanel>
            <BackToLogin />
          </>
        )}
      </VStack>
    </Page>
  );
}
