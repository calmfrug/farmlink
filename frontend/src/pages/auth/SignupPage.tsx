import { useId, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useSignup, type SignupRequest } from '../../api/hooks/useAuthMutations';
import { useCodes } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PhoneField } from '../../components/PhoneField';
import { Select } from '../../components/Select';
import { PageHeader } from '../../components/PageHeader';
import { CARD, FORM_PAGE } from '../../components/styles';
import { useForm, type Dependents } from '../../lib/useForm';
import {
  agreePrivacyRule,
  agreeTermsRule,
  emailRule,
  nameRule,
  PASSWORD_HINT,
  passwordConfirmRule,
  passwordRule,
  phoneRule,
  required,
  type Rules,
} from '../../lib/validation';

type SignupValues = Required<SignupRequest> & { passwordConfirm: string };

const INITIAL: SignupValues = {
  email: '',
  password: '',
  passwordConfirm: '',
  name: '',
  phone: '',
  regionCode: '',
  agreeTerms: false,
  agreePrivacy: false,
};

const RULES: Rules<SignupValues> = {
  email: [required, emailRule],
  password: [required, passwordRule],
  passwordConfirm: [required, passwordConfirmRule],
  name: [required, nameRule],
  phone: [required, phoneRule],
  agreeTerms: [agreeTermsRule],
  agreePrivacy: [agreePrivacyRule],
};

const DEPENDENTS: Dependents<SignupValues> = { password: ['passwordConfirm'] };

const TERMS_TEXT =
  'farmlink는 농가와 작업자를 연결하는 시연용 서비스예요. 실제 임금 지급과 근로 계약은 당사자가 직접 해요. 허위 공고, 무단 불참, 폭언은 신고 대상이고 관리자가 이용을 제한할 수 있어요.';
const PRIVACY_TEXT =
  '수집 항목은 이메일, 이름, 연락처, 지역이에요. 회원 식별과 구인·구직 연결에 써요. 지원이 수락되면 정산이 끝날 때까지 상대방에게 이름과 연락처가 보여요. 탈퇴하면 이메일, 이름, 연락처를 지워요.';

function toRequest(values: SignupValues): SignupRequest {
  const request: SignupRequest = {
    email: values.email,
    password: values.password,
    name: values.name,
    phone: values.phone,
    agreeTerms: values.agreeTerms,
    agreePrivacy: values.agreePrivacy,
  };
  return values.regionCode === '' ? request : { ...request, regionCode: values.regionCode };
}

type AgreementProps = {
  name: 'agreeTerms' | 'agreePrivacy';
  label: string;
  text: string;
  checked: boolean;
  error: string | undefined;
  onChange: (checked: boolean) => void;
};

function Agreement({ name, label, text, checked, error, onChange }: AgreementProps) {
  const id = useId();
  const [open, setOpen] = useState(false);
  const errorId = `${id}-error`;
  const textId = `${id}-text`;
  return (
    <div>
      <div className="flex items-center justify-between gap-4">
        <label htmlFor={id} className="flex items-center gap-2 text-sm text-fg-neutral">
          <input
            id={id}
            name={name}
            type="checkbox"
            checked={checked}
            onChange={(event) => onChange(event.target.checked)}
            aria-invalid={error !== undefined ? true : undefined}
            aria-describedby={error !== undefined ? errorId : undefined}
            className="h-5 w-5 accent-[var(--seed-color-bg-brand-solid)]"
          />
          {label}
        </label>
        <Button
          variant="ghost"
          size="sm"
          aria-expanded={open}
          aria-controls={open ? textId : undefined}
          onClick={() => setOpen((current) => !current)}
        >
          내용 보기
        </Button>
      </div>
      {open && (
        <p
          id={textId}
          className="mt-2 rounded-[10px] bg-bg-neutral-weak p-3.5 text-sm text-fg-neutral"
        >
          {text}
        </p>
      )}
      {error !== undefined && (
        <p id={errorId} className="mt-2 text-sm text-fg-critical">
          {error}
        </p>
      )}
    </div>
  );
}

export function SignupPage() {
  const titleId = useId();
  const navigate = useNavigate();
  const signup = useSignup();
  const regions = useCodes('REGION');
  const form = useForm(INITIAL, RULES, DEPENDENTS);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    signup.mutate(toRequest(form.values), {
      onSuccess: () => void navigate('/login?signup=1'),
      onError: (error) => form.showError(error, element),
    });
  }

  return (
    <section className={FORM_PAGE}>
      <PageHeader title="가입" titleId={titleId} />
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
        <Input
          label="비밀번호"
          name="password"
          type="password"
          autoComplete="new-password"
          value={form.values.password}
          onChange={(event) => form.change('password', event.target.value)}
          onBlur={() => form.blur('password')}
          error={form.errors.password}
          hint={PASSWORD_HINT}
        />
        <Input
          label="비밀번호 확인"
          name="passwordConfirm"
          type="password"
          autoComplete="new-password"
          value={form.values.passwordConfirm}
          onChange={(event) => form.change('passwordConfirm', event.target.value)}
          onBlur={() => form.blur('passwordConfirm')}
          error={form.errors.passwordConfirm}
        />
        <Input
          label="이름"
          name="name"
          autoComplete="name"
          value={form.values.name}
          onChange={(event) => form.change('name', event.target.value)}
          onBlur={() => form.blur('name')}
          error={form.errors.name}
        />
        <PhoneField
          label="연락처"
          name="phone"
          value={form.values.phone}
          onValueChange={(phone) => form.change('phone', phone)}
          onBlur={() => form.blur('phone')}
          error={form.errors.phone}
        />
        <div className="flex flex-col gap-4">
          <Select
            label="지역"
            mark="optional"
            name="regionCode"
            value={form.values.regionCode}
            onChange={(event) => form.change('regionCode', event.target.value)}
            error={form.errors.regionCode}
          >
            <option value="">선택하지 않음</option>
            {regions.data?.map((region) => (
              <option key={region.code} value={region.code}>
                {region.codeName}
              </option>
            ))}
          </Select>
          {regions.isError && (
            <AreaError error={regions.error} onRetry={() => void regions.refetch()} />
          )}
        </div>
        <Agreement
          name="agreeTerms"
          label="이용약관에 동의합니다"
          text={TERMS_TEXT}
          checked={form.values.agreeTerms}
          error={form.errors.agreeTerms}
          onChange={(checked) => form.change('agreeTerms', checked)}
        />
        <Agreement
          name="agreePrivacy"
          label="개인정보 수집·이용에 동의합니다"
          text={PRIVACY_TEXT}
          checked={form.values.agreePrivacy}
          error={form.errors.agreePrivacy}
          onChange={(checked) => form.change('agreePrivacy', checked)}
        />
        <Button
          pending={signup.isPending}
          type="submit"
          size="lg"
          className="w-full"
          disabled={signup.isPending}
        >
          가입하기
        </Button>
      </form>
    </section>
  );
}
