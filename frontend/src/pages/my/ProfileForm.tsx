import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useEffect, useState, type FormEvent } from 'react';
import { useCodes } from '../../api/hooks/useCodes';
import { useUpdateMe, type UpdateMemberRequest } from '../../api/hooks/useMe';
import type { Me } from '../../auth/AuthContext';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PhoneField } from '../../components/PhoneField';
import { Select } from '../../components/Select';
import { useToast } from '../../components/Toast';
import { useForm } from '../../lib/useForm';
import { nameRule, phoneRule, type Rule, type Rules } from '../../lib/validation';

type ProfileValues = { name: string; phone: string; regionCode: string };

const optionalPhone: Rule<string> = (value) => (value === '' ? null : phoneRule(value));

const RULES: Rules<ProfileValues> = { name: [nameRule], phone: [optionalPhone] };

function valuesOf(me: Me): ProfileValues {
  return { name: me.name ?? '', phone: me.phone ?? '', regionCode: me.regionCode ?? '' };
}

function changedFields(values: ProfileValues, initial: ProfileValues): UpdateMemberRequest {
  const body: UpdateMemberRequest = {};
  if (values.name !== initial.name) {
    body.name = values.name;
  }
  if (values.phone !== initial.phone) {
    body.phone = values.phone === '' ? null : values.phone;
  }
  if (values.regionCode !== initial.regionCode) {
    body.regionCode = values.regionCode === '' ? null : values.regionCode;
  }
  return body;
}

export function ProfileForm({
  me,
  onDirtyChange,
}: {
  me: Me;
  onDirtyChange: (dirty: boolean) => void;
}) {
  const [saved, setSaved] = useState(() => valuesOf(me));
  const form = useForm(saved, RULES);
  const update = useUpdateMe();
  const regions = useCodes('REGION');
  const toast = useToast();
  const dirty = Object.keys(changedFields(form.values, saved)).length > 0;
  useEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);
  const myRegion = me.regionCode ?? '';
  const inactiveRegion =
    myRegion !== '' &&
    regions.data !== undefined &&
    !regions.data.some((region) => region.code === myRegion)
      ? { code: myRegion, label: me.regionName ?? myRegion }
      : null;

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    const sent = form.values;
    update.mutate(changedFields(sent, saved), {
      onSuccess: () => {
        setSaved(sent);
        toast.show('저장했어요');
      },
      onError: (error) => form.showError(error, element),
    });
  }

  return (
    <form aria-label="내 정보" noValidate onSubmit={submit}>
      <VStack gap={6}>
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <Input label="이메일" name="email" type="email" readOnly value={me.email ?? ''} />
        <Input
          label="이름"
          mark="required"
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
        <VStack gap={4} width="100%">
          <Select
            label="지역"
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
            {inactiveRegion !== null && (
              <option value={inactiveRegion.code}>{inactiveRegion.label}</option>
            )}
          </Select>
          {regions.isLoadingError && (
            <AreaError error={regions.error} onRetry={() => void regions.refetch()} />
          )}
        </VStack>
        <HStack justify="end">
          <Button pending={update.isPending} type="submit" disabled={update.isPending}>
            저장
          </Button>
        </HStack>
      </VStack>
    </form>
  );
}
