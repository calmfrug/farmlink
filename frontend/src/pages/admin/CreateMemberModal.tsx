import { VStack } from '@astryxdesign/core/Layout';
import { useId, type FormEvent } from 'react';
import {
  useCreateMember,
  type CreateMemberRequest,
  type MemberType,
} from '../../api/hooks/useAdminMembers';
import { useCodes } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PhoneField } from '../../components/PhoneField';
import { Select } from '../../components/Select';
import { Textarea } from '../../components/Textarea';
import { Modal } from '../../components/Modal';
import { showsInForm } from '../../lib/errors';
import { MEMBER_TYPE } from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import {
  emailRule,
  nameRule,
  passwordRule,
  phoneRule,
  reasonRule,
  required,
  type Rules,
} from '../../lib/validation';

type CreateValues = Omit<Required<CreateMemberRequest>, 'memberType'> & {
  memberType: MemberType | '';
};

const INITIAL: CreateValues = {
  email: '',
  password: '',
  name: '',
  phone: '',
  regionCode: '',
  memberType: '',
  reason: '',
};

const RULES: Rules<CreateValues> = {
  email: [required, emailRule],
  password: [required, passwordRule],
  name: [required, nameRule],
  phone: [required, phoneRule],
  memberType: [required],
  reason: [reasonRule],
};

function isMemberType(value: string): value is MemberType {
  return Object.hasOwn(MEMBER_TYPE, value);
}

function toRequest(values: CreateValues, memberType: MemberType): CreateMemberRequest {
  const { regionCode, ...rest } = values;
  const body = { ...rest, memberType };
  return regionCode === '' ? body : { ...body, regionCode };
}

export function CreateMemberModal({
  onClose,
  onCreated,
}: {
  onClose: () => void;
  onCreated: (id: number) => void;
}) {
  const formId = useId();
  const create = useCreateMember();
  const regions = useCodes('REGION');
  const form = useForm(INITIAL, RULES);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    const { memberType } = form.values;
    if (!form.validateForSubmit(element) || !isMemberType(memberType)) {
      return;
    }
    create.mutate(toRequest(form.values, memberType), {
      onSuccess: (member) => onCreated(member.id),
      onError: (error) => {
        if (showsInForm(error)) {
          form.showError(error, element);
        }
      },
    });
  }

  return (
    <Modal
      title="회원 등록"
      cancelLabel="닫기"
      closeDisabled={create.isPending}
      onClose={onClose}
      actions={
        <Button pending={create.isPending} type="submit" form={formId} disabled={create.isPending}>
          등록
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <Input
            label="이메일"
            name="email"
            type="email"
            autoComplete="off"
            value={form.values.email}
            disabled={create.isPending}
            onChange={(event) => form.change('email', event.target.value)}
            onBlur={() => form.blur('email')}
            error={form.errors.email}
          />
          <Input
            label="비밀번호"
            name="password"
            type="password"
            autoComplete="new-password"
            hint="회원이 처음 로그인하면 새 비밀번호로 바꿔야 해요."
            value={form.values.password}
            disabled={create.isPending}
            onChange={(event) => form.change('password', event.target.value)}
            onBlur={() => form.blur('password')}
            error={form.errors.password}
          />
          <Input
            label="이름"
            name="name"
            value={form.values.name}
            disabled={create.isPending}
            onChange={(event) => form.change('name', event.target.value)}
            onBlur={() => form.blur('name')}
            error={form.errors.name}
          />
          <PhoneField
            label="연락처"
            name="phone"
            value={form.values.phone}
            disabled={create.isPending}
            onValueChange={(phone) => form.change('phone', phone)}
            onBlur={() => form.blur('phone')}
            error={form.errors.phone}
          />
          <VStack gap={4}>
            <Select
              label="지역"
              mark="optional"
              name="regionCode"
              value={form.values.regionCode}
              disabled={create.isPending}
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
          </VStack>
          <Select
            label="회원 유형"
            name="memberType"
            value={form.values.memberType}
            disabled={create.isPending}
            onChange={(event) =>
              form.change('memberType', isMemberType(event.target.value) ? event.target.value : '')
            }
            onBlur={() => form.blur('memberType')}
            error={form.errors.memberType}
          >
            <option value="">선택하세요</option>
            {Object.entries(MEMBER_TYPE).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Textarea
            label="등록 사유"
            name="reason"
            value={form.values.reason}
            disabled={create.isPending}
            onChange={(event) => form.change('reason', event.target.value)}
            onBlur={() => form.blur('reason')}
            error={form.errors.reason}
          />
        </VStack>
      </form>
    </Modal>
  );
}
