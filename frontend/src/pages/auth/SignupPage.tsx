import { useId, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useSignup, type SignupRequest } from '../../api/hooks/useAuthMutations';
import { useCodes } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Select } from '../../components/Select';
import { LINK } from '../../components/styles';
import { fill } from '../../lib/limits';
import { useForm, type Dependents } from '../../lib/useForm';
import {
  agreePrivacyRule,
  agreeTermsRule,
  emailRule,
  nameRule,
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

const PASSWORD_HINT = fill(
  '{PASSWORD_MIN}~{PASSWORD_MAX}자, 영문과 숫자를 모두 넣으세요. 공백과 한글은 쓸 수 없습니다.',
);

const TERMS_TEXT =
  'farmlink는 농가와 작업자를 연결하는 시연용 서비스입니다. 실제 임금 지급과 근로 계약은 당사자가 직접 합니다. 허위 공고, 무단 불참, 폭언은 신고 대상이고 관리자가 이용을 제한할 수 있습니다.';
const PRIVACY_TEXT =
  '수집 항목은 이메일, 이름, 연락처, 지역입니다. 회원 식별과 구인·구직 연결에 씁니다. 지원이 수락되면 정산이 끝날 때까지 상대방에게 이름과 연락처가 보입니다. 탈퇴하면 이메일, 이름, 연락처를 지웁니다.';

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
        <label htmlFor={id} className="flex items-center gap-2 text-sm text-text">
          <input
            id={id}
            name={name}
            type="checkbox"
            checked={checked}
            onChange={(event) => onChange(event.target.checked)}
            aria-invalid={error !== undefined ? true : undefined}
            aria-describedby={error !== undefined ? errorId : undefined}
            className="h-5 w-5 accent-accent"
          />
          {label}
        </label>
        <button
          type="button"
          aria-expanded={open}
          aria-controls={open ? textId : undefined}
          onClick={() => setOpen((current) => !current)}
          className={`${LINK} text-sm`}
        >
          내용 보기
        </button>
      </div>
      {open && (
        <p id={textId} className="mt-2 rounded-xl bg-bg px-4 py-3 text-sm text-text">
          {text}
        </p>
      )}
      {error !== undefined && (
        <p id={errorId} className="mt-2 text-sm text-danger">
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
    <section className="mx-auto max-w-xl pb-6 pt-10">
      <h1 id={titleId} className="text-2xl font-bold tracking-tight text-text">
        가입
      </h1>
      <form
        aria-labelledby={titleId}
        noValidate
        onSubmit={submit}
        className="mt-6 flex flex-col gap-6 rounded-3xl bg-surface p-6"
      >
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
        <Input
          label="연락처"
          name="phone"
          type="tel"
          autoComplete="tel"
          value={form.values.phone}
          onChange={(event) => form.change('phone', event.target.value)}
          onBlur={() => form.blur('phone')}
          error={form.errors.phone}
        />
        <div className="flex flex-col gap-4">
          <Select
            label="지역 (선택)"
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
          label="이용약관에 동의합니다 (필수)"
          text={TERMS_TEXT}
          checked={form.values.agreeTerms}
          error={form.errors.agreeTerms}
          onChange={(checked) => form.change('agreeTerms', checked)}
        />
        <Agreement
          name="agreePrivacy"
          label="개인정보 수집·이용에 동의합니다 (필수)"
          text={PRIVACY_TEXT}
          checked={form.values.agreePrivacy}
          error={form.errors.agreePrivacy}
          onChange={(checked) => form.change('agreePrivacy', checked)}
        />
        <Button type="submit" size="lg" className="w-full" disabled={signup.isPending}>
          {signup.isPending ? '처리 중...' : '가입하기'}
        </Button>
      </form>
    </section>
  );
}
