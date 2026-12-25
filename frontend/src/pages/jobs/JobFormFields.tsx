import { Grid } from '@astryxdesign/core/Grid';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import type { ChangeEvent, ReactNode } from 'react';
import type { JobCreateRequest } from '../../api/hooks/useJobMutations';
import type { CodeGroup, CodeOption } from '../../api/hooks/useCodes';
import { CodeSelectField } from '../../components/CodeSelectField';
import { Input } from '../../components/Input';
import { PagePanel } from '../../components/Page';
import { JobCalendar } from '../../components/JobCalendar';
import { LocationPicker } from '../../components/map/LocationPicker';
import { Textarea } from '../../components/Textarea';
import { LIMITS } from '../../lib/limits';
import type { Form } from '../../lib/useForm';
import {
  addressRule,
  dailyWageRule,
  withoutSeparators,
  descriptionRule,
  headcountRule,
  locationRule,
  required,
  titleRule,
  workDatesRule,
  workDetailRule,
  type Rules,
} from '../../lib/validation';

export type JobFormValues = {
  title: string;
  regionCode: string;
  cropCode: string;
  workTypeCode: string;
  workDetail: string;
  address: string;
  latitude: number | null;
  longitude: number | null;
  workDates: string[];
  startTime: string;
  headcount: string;
  dailyWage: string;
  description: string;
};

export type CodeField = 'regionCode' | 'cropCode' | 'workTypeCode';
export type CurrentCodes = Partial<Record<CodeField, CodeOption>>;

export const EMPTY_JOB_FORM: JobFormValues = {
  title: '',
  regionCode: '',
  cropCode: '',
  workTypeCode: '',
  workDetail: '',
  address: '',
  latitude: null,
  longitude: null,
  workDates: [],
  startTime: '',
  headcount: '',
  dailyWage: '',
  description: '',
};

export const JOB_FORM_RULES: Rules<JobFormValues> = {
  title: [titleRule],
  regionCode: [required],
  cropCode: [required],
  workTypeCode: [required],
  workDetail: [workDetailRule],
  address: [addressRule],
  latitude: [locationRule],
  longitude: [locationRule],
  workDates: [workDatesRule],
  startTime: [required],
  headcount: [required, headcountRule],
  dailyWage: [required, dailyWageRule],
  description: [descriptionRule],
};

export const JOB_EDIT_FORM_RULES: Rules<JobFormValues> = {
  ...JOB_FORM_RULES,
  latitude: [],
  longitude: [],
};

export function createBody(values: JobFormValues): JobCreateRequest {
  const { latitude, longitude } = values;
  if (latitude === null || longitude === null) {
    throw new Error('위치를 정한 뒤에만 공고를 만들 수 있습니다.');
  }
  const body: JobCreateRequest = {
    title: values.title,
    regionCode: values.regionCode,
    cropCode: values.cropCode,
    workTypeCode: values.workTypeCode,
    address: values.address,
    latitude,
    longitude,
    workDates: values.workDates,
    startTime: values.startTime,
    headcount: Number(values.headcount),
    dailyWage: Number(withoutSeparators(values.dailyWage)),
  };
  const workDetail = values.workDetail.trim();
  const withDetail = workDetail === '' ? body : { ...body, workDetail };
  return values.description === ''
    ? withDetail
    : { ...withDetail, description: values.description };
}

const CODE_SELECTS: readonly { field: CodeField; group: CodeGroup; label: string }[] = [
  { field: 'regionCode', group: 'REGION', label: '지역' },
  { field: 'cropCode', group: 'CROP', label: '품목' },
  { field: 'workTypeCode', group: 'WORK_TYPE', label: '작업 종류' },
];

type FieldsProps = {
  form: Form<JobFormValues>;
  restricted: boolean;
  current?: CurrentCodes;
  photos?: ReactNode;
};

function CodeSelect({
  form,
  field,
  group,
  label,
  disabled,
  current,
}: {
  form: Form<JobFormValues>;
  field: CodeField;
  group: CodeGroup;
  label: string;
  disabled: boolean;
  current: CodeOption | undefined;
}) {
  return (
    <CodeSelectField
      label={label}
      name={field}
      group={group}
      disabled={disabled}
      value={form.values[field]}
      onChange={(value) => form.change(field, value)}
      onBlur={() => form.blur(field)}
      error={form.errors[field]}
      current={current}
    />
  );
}

export function JobFormFields({ form, restricted, current = {}, photos }: FieldsProps) {
  const text = (key: Exclude<keyof JobFormValues, 'workDates' | 'latitude' | 'longitude'>) => ({
    name: key,
    disabled: restricted,
    value: form.values[key],
    onChange: (event: ChangeEvent<HTMLInputElement>) => form.change(key, event.target.value),
    onBlur: () => form.blur(key),
    error: form.errors[key],
  });
  return (
    <VStack gap={6}>
      <PagePanel title="기본 정보">
        <Input label="제목" {...text('title')} />
        <Grid columns={{ minWidth: 160 }} gap={4}>
          {CODE_SELECTS.map(({ field, group, label }) => (
            <CodeSelect
              key={field}
              form={form}
              field={field}
              group={group}
              label={label}
              disabled={restricted}
              current={current[field]}
            />
          ))}
        </Grid>
        <VStack gap={2}>
          <Input
            label="세부 작업"
            mark="optional"
            hint="예: 사과 수확, 소 백신접종, 드론 방제"
            {...text('workDetail')}
          />
          <Text color="secondary" size="sm">
            {form.values.workDetail.length}/{LIMITS.WORK_DETAIL_MAX}
          </Text>
        </VStack>
      </PagePanel>
      <PagePanel title="작업 장소">
        <Input label="주소" {...text('address')} />
        <LocationPicker
          name="latitude"
          latitude={form.values.latitude}
          longitude={form.values.longitude}
          address={form.values.address}
          disabled={restricted}
          error={form.errors.latitude ?? form.errors.longitude}
          onLocate={(latitude, longitude) => {
            form.change('latitude', latitude);
            form.change('longitude', longitude);
          }}
          onAddress={(address) => form.change('address', address)}
        />
      </PagePanel>
      <PagePanel title="작업일과 시간">
        <JobCalendar
          name="workDates"
          selected={form.values.workDates}
          onChange={(dates) => form.change('workDates', dates)}
          disabled={restricted}
          error={form.errors.workDates}
        />
        <Grid columns={{ minWidth: 200 }} gap={4}>
          <Input label="시작 시간" type="time" {...text('startTime')} />
        </Grid>
      </PagePanel>
      <PagePanel title="모집 조건">
        <Grid columns={{ minWidth: 200 }} gap={4} align="end">
          <Input
            label="날짜별 모집 인원"
            hint="작업일마다 필요한 인원이에요."
            inputMode="numeric"
            {...text('headcount')}
          />
          <Input label="일당" inputMode="numeric" {...text('dailyWage')} />
        </Grid>
      </PagePanel>
      <PagePanel title="설명과 사진">
        <VStack gap={2}>
          <Textarea
            label="설명"
            mark="optional"
            name="description"
            value={form.values.description}
            onChange={(event) => form.change('description', event.target.value)}
            onBlur={() => form.blur('description')}
            error={form.errors.description}
          />
          <Text color="secondary" size="sm">
            {form.values.description.length}/{LIMITS.DESCRIPTION_MAX}
          </Text>
        </VStack>
        {photos}
      </PagePanel>
    </VStack>
  );
}
