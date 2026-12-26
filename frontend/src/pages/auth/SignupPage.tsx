import { useId, useState, type FormEvent } from 'react';
import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { Link } from '@astryxdesign/core/Link';
import { useNavigate } from 'react-router-dom';
import { useSignup, type SignupRequest } from '../../api/hooks/useAuthMutations';
import { useCodes } from '../../api/hooks/useCodes';
import { AccountCard } from '../../components/AccountCard';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FieldPair } from '../../components/FieldPair';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PhoneField } from '../../components/PhoneField';
import { Select } from '../../components/Select';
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
  '수집 항목은 이메일, 이름, 연락처, 지역이에요. 회원 식별과 구인·구직 연결에 써요. 공고, 문의, 구직 글을 쓰면 로그인한 회원에게 이름이 보여요. 평가를 쓰면 이름 일부를 가려서 보여요. 지원하거나 일을 제안하면 상대방에게 이름이 보여요. 지원이 수락되면 정산이 끝날 때까지 상대방에게 연락처도 보여요. 로그인하지 않은 사람에게는 이름 일부를 가려요. 탈퇴하면 이메일, 이름, 연락처를 지워요.';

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
  const textId = `${id}-text`;
  return (
    <li>
      <CheckboxInput
        label={label}
        htmlName={name}
        value={checked}
        onChange={(next) => onChange(next)}
        status={error !== undefined ? { type: 'error', message: error } : undefined}
      />
      <Button
        variant="ghost"
        className="quiet"
        aria-expanded={open}
        aria-controls={open ? textId : undefined}
        onClick={() => setOpen((current) => !current)}
      >
        내용 보기
      </Button>
      {open && <p id={textId}>{text}</p>}
    </li>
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
    <AccountCard title="가입" titleId={titleId}>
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
        <FieldPair>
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
        </FieldPair>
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
        {regions.isLoadingError && (
          <AreaError error={regions.error} onRetry={() => void regions.refetch()} />
        )}
        <ul className="agreements">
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
        </ul>
        <Button
          pending={signup.isPending}
          type="submit"
          size="lg"
          width="100%"
          disabled={signup.isPending}
        >
          가입하기
        </Button>
      </form>
      <footer className="account-links account-links-center">
        <p>
          이미 계정이 있나요? <Link href="/login">로그인</Link>
        </p>
      </footer>
    </AccountCard>
  );
}
