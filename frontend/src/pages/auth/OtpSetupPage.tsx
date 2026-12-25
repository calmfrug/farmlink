import { useId, type FormEvent } from 'react';
import { Navigate } from 'react-router-dom';
import { renderSVG } from 'uqr';
import { AspectRatio } from '@astryxdesign/core/AspectRatio';
import { Link } from '@astryxdesign/core/Link';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { useConfirmOtp, useOtpSetup, type OtpConfirmRequest } from '../../api/hooks/useOtp';
import { useAuth } from '../../auth/useAuth';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PagePanel, Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { QueryArea } from '../../components/QueryArea';
import { useToast } from '../../components/Toast';
import { OTP_HINT } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { otpRule, type Rules } from '../../lib/validation';
import { homePath } from '../../routes/safeNext';

const INTRO =
  '관리자는 로그인할 때 인증 앱의 6자리 번호도 입력해요. 인증 앱에 아래 설정 키를 추가한 뒤 앱에 표시된 번호를 입력해 주세요.';
const QR_HINT = '인증 앱으로 찍으면 설정 키를 입력하지 않아도 돼요.';
const RULES: Rules<OtpConfirmRequest> = { code: [otpRule] };

function grouped(secret: string): string {
  return secret.replace(/(.{4})(?=.)/g, '$1 ');
}

function qrImage(uri: string): string {
  return `data:image/svg+xml,${encodeURIComponent(renderSVG(uri, { border: 4 }))}`;
}

export function OtpSetupPage() {
  const titleId = useId();
  const auth = useAuth();
  const required = auth.status === 'member' && auth.me.otpSetupRequired === true;
  const setup = useOtpSetup(required);
  const confirm = useConfirmOtp();
  const toast = useToast();
  const form = useForm<OtpConfirmRequest>({ code: '' }, RULES);

  if (auth.status === 'member' && !required) {
    return <Navigate replace to={homePath(auth.me)} />;
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    confirm.mutate(form.values, {
      onSuccess: () => toast.show('인증 앱을 등록했어요'),
      onError: (error) => form.showError(error, element),
    });
  }

  return (
    <Page width="form">
      <VStack as="section" gap={6}>
        <PageHeader title="인증 앱 등록" titleId={titleId} />
        <PagePanel>
          <VStack gap={6}>
            <Text color="secondary">{INTRO}</Text>
            <QueryArea query={setup} rows={2}>
              {(data) => (
                <VStack gap={2}>
                  <Text weight="bold">QR 코드</Text>
                  <Text color="secondary">{QR_HINT}</Text>
                  <VStack width="50%">
                    <AspectRatio ratio={1} fit="contain">
                      <img src={qrImage(data.otpauthUri ?? '')} alt="인증 앱 등록 QR 코드" />
                    </AspectRatio>
                  </VStack>
                  <Text weight="bold">설정 키</Text>
                  <Text>{grouped(data.secret ?? '')}</Text>
                  <Link href={data.otpauthUri ?? ''}>인증 앱에서 열기</Link>
                </VStack>
              )}
            </QueryArea>
            <form aria-labelledby={titleId} noValidate onSubmit={submit}>
              <VStack gap={4}>
                {form.formError !== null && <FormErrorBox message={form.formError} />}
                <Input
                  label="인증번호"
                  name="code"
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  maxLength={6}
                  hint={OTP_HINT}
                  value={form.values.code}
                  onChange={(event) => form.change('code', event.target.value)}
                  onBlur={() => form.blur('code')}
                  error={form.errors.code}
                />
                <Button
                  pending={confirm.isPending}
                  type="submit"
                  size="lg"
                  width="100%"
                  disabled={confirm.isPending || setup.data === undefined}
                >
                  등록하기
                </Button>
              </VStack>
            </form>
          </VStack>
        </PagePanel>
      </VStack>
    </Page>
  );
}
