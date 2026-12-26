import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';
import type { JobCreateRequest } from '../../api/hooks/useJobMutations';
import type { CodeGroup, CodeOption } from '../../api/hooks/useCodes';
import { CodeSelectField } from '../../components/CodeSelectField';
import { FieldPair, FieldTriple } from '../../components/FieldPair';
import { Input } from '../../components/Input';
import { PagePanel } from '../../components/Page';
import { JobCalendar } from '../../components/JobCalendar';
import { LocationPicker } from '../../components/map/LocationPicker';
import { PayTypeField, type PayType } from '../../components/PayTypeField';
import { Select } from '../../components/Select';
import { Textarea } from '../../components/Textarea';
import { formatDay } from '../../lib/date';
import { withSeparators } from '../../lib/format';
import { LIMITS } from '../../lib/limits';
import type { Dependents, Form } from '../../lib/useForm';
import {
  addressRule,
  dailyWageRule,
  withoutSeparators,
  descriptionRule,
  endTimeRule,
  headcountRule,
  hourlyWageRule,
  locationRule,
  required,
  restMinutesRule,
  titleRule,
  workDatesRule,
  workDetailRule,
  type FormRule,
  type Rules,
} from '../../lib/validation';
import { durationOf } from '../../lib/workTime';
import { JobPaySummary } from './JobPreview';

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
  endTime: string;
  restMinutes: string;
  headcount: string;
  payType: PayType;
  dailyWage: string;
  hourlyWage: string;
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
  endTime: '',
  restMinutes: '0',
  headcount: '',
  payType: 'DAILY',
  dailyWage: '',
  hourlyWage: '',
  description: '',
};

function whenPaid(
  payType: PayType,
  rule: FormRule<string, JobFormValues>,
): FormRule<string, JobFormValues> {
  return (value, values) => (values.payType === payType ? rule(value, values) : null);
}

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
  endTime: [required, endTimeRule],
  restMinutes: [restMinutesRule],
  headcount: [required, headcountRule],
  dailyWage: [whenPaid('DAILY', required), whenPaid('DAILY', dailyWageRule)],
  hourlyWage: [whenPaid('HOURLY', required), whenPaid('HOURLY', hourlyWageRule)],
  description: [descriptionRule],
};

export function editRulesOf(initial: JobFormValues): Rules<JobFormValues> {
  const endTimeRequired: FormRule<string, JobFormValues> = (value, values) =>
    initial.endTime !== '' || values.payType === 'HOURLY' ? required(value) : null;
  return {
    ...JOB_FORM_RULES,
    latitude: [],
    longitude: [],
    endTime: [endTimeRequired, endTimeRule],
  };
}

export const JOB_FORM_DEPENDENTS: Dependents<JobFormValues> = {
  startTime: ['endTime', 'restMinutes', 'hourlyWage'],
  endTime: ['restMinutes', 'hourlyWage'],
  restMinutes: ['hourlyWage'],
  payType: ['endTime'],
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
    endTime: values.endTime,
    restMinutes: Number(values.restMinutes),
    headcount: Number(values.headcount),
    ...(values.payType === 'HOURLY'
      ? { hourlyWage: Number(withoutSeparators(values.hourlyWage)) }
      : { dailyWage: Number(withoutSeparators(values.dailyWage)) }),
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

const REST_OPTIONS = [0, 30, 60, 90];

function restOptionsOf(saved: number, current: string): number[] {
  return [...new Set([...REST_OPTIONS, saved, Number(current)])].sort((a, b) => a - b);
}

type FieldsProps = {
  form: Form<JobFormValues>;
  restricted: boolean;
  current?: CurrentCodes;
  savedRestMinutes?: number;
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

export function JobFormFields({
  form,
  restricted,
  current = {},
  savedRestMinutes = 0,
  photos,
}: FieldsProps) {
  const { payType, restMinutes } = form.values;
  const wageKey = payType === 'HOURLY' ? 'hourlyWage' : 'dailyWage';
  const text = (
    key: Exclude<keyof JobFormValues, 'workDates' | 'latitude' | 'longitude' | 'payType'>,
  ) => ({
    name: key,
    disabled: restricted,
    value: form.values[key],
    onChange: (event: { target: { value: string } }) => form.change(key, event.target.value),
    onBlur: () => form.blur(key),
    error: form.errors[key],
  });
  return (
    <VStack gap={6}>
      <PagePanel title="기본 정보">
        <Input label="제목" {...text('title')} />
        <FieldTriple>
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
        </FieldTriple>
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
        {restricted ? (
          <p>{form.values.workDates.map(formatDay).join(', ')}</p>
        ) : (
          <JobCalendar
            name="workDates"
            selected={form.values.workDates}
            onChange={(dates) => form.change('workDates', dates)}
            error={form.errors.workDates}
          />
        )}
        <FieldTriple>
          <Input label="시작 시간" type="time" {...text('startTime')} />
          <Input label="끝나는 시간" type="time" {...text('endTime')} />
          <Select label="쉬는 시간" {...text('restMinutes')}>
            {restOptionsOf(savedRestMinutes, restMinutes).map((minutes) => (
              <option key={minutes} value={String(minutes)}>
                {minutes === 0 ? '없음' : durationOf(minutes)}
              </option>
            ))}
          </Select>
        </FieldTriple>
      </PagePanel>
      <PagePanel title="급여와 모집 인원">
        <PayTypeField
          label="급여 방식"
          name="payType"
          value={payType}
          disabled={restricted}
          onChange={(value) => form.change('payType', value)}
        />
        <FieldPair>
          <Input
            key={wageKey}
            label={payType === 'HOURLY' ? '시급(원)' : '일당(원)'}
            inputMode="numeric"
            {...text(wageKey)}
            onBlur={() => {
              form.change(wageKey, withSeparators(withoutSeparators(form.values[wageKey])));
              form.blur(wageKey);
            }}
          />
          <Input label="날짜별 모집 인원(명)" inputMode="numeric" {...text('headcount')} />
        </FieldPair>
        <JobPaySummary values={form.values} />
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
