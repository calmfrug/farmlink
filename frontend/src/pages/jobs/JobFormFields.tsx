import type { ChangeEvent } from 'react';
import type { JobCreateRequest } from '../../api/hooks/useJobMutations';
import { useCodes, type CodeGroup, type CodeOption } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Input } from '../../components/Input';
import { JobCalendar } from '../../components/JobCalendar';
import { Select } from '../../components/Select';
import { Textarea } from '../../components/Textarea';
import { LIMITS } from '../../lib/limits';
import type { Dependents, Form } from '../../lib/useForm';
import {
  addressRule,
  dailyWageRule,
  descriptionRule,
  endTimeRule,
  headcountRule,
  required,
  titleRule,
  workDatesRule,
  type Rules,
} from '../../lib/validation';

export type JobFormValues = {
  title: string;
  regionCode: string;
  cropCode: string;
  workTypeCode: string;
  address: string;
  workDates: string[];
  startTime: string;
  endTime: string;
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
  address: '',
  workDates: [],
  startTime: '',
  endTime: '',
  headcount: '',
  dailyWage: '',
  description: '',
};

export const JOB_FORM_RULES: Rules<JobFormValues> = {
  title: [titleRule],
  regionCode: [required],
  cropCode: [required],
  workTypeCode: [required],
  address: [addressRule],
  workDates: [workDatesRule],
  startTime: [required],
  endTime: [required, endTimeRule],
  headcount: [required, headcountRule],
  dailyWage: [required, dailyWageRule],
  description: [descriptionRule],
};

export const JOB_FORM_DEPENDENTS: Dependents<JobFormValues> = { startTime: ['endTime'] };

export const PHOTO_ACCEPT = '.jpg,.jpeg,.png';

export function createBody(values: JobFormValues): JobCreateRequest {
  const body: JobCreateRequest = {
    title: values.title,
    regionCode: values.regionCode,
    cropCode: values.cropCode,
    workTypeCode: values.workTypeCode,
    address: values.address,
    workDates: values.workDates,
    startTime: values.startTime,
    endTime: values.endTime,
    headcount: Number(values.headcount),
    dailyWage: Number(values.dailyWage),
  };
  return values.description === '' ? body : { ...body, description: values.description };
}

const CODE_SELECTS: readonly { field: CodeField; group: CodeGroup; label: string }[] = [
  { field: 'regionCode', group: 'REGION', label: '지역' },
  { field: 'cropCode', group: 'CROP', label: '작물' },
  { field: 'workTypeCode', group: 'WORK_TYPE', label: '작업 종류' },
];

type FieldsProps = { form: Form<JobFormValues>; restricted: boolean; current?: CurrentCodes };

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
  const codes = useCodes(group);
  const inactive =
    current !== undefined &&
    codes.data !== undefined &&
    !codes.data.some((option) => option.code === current.code)
      ? current
      : null;
  return (
    <div className="flex flex-col gap-4">
      <Select
        label={label}
        name={field}
        disabled={disabled}
        value={form.values[field]}
        onChange={(event) => form.change(field, event.target.value)}
        onBlur={() => form.blur(field)}
        error={form.errors[field]}
      >
        <option value="">선택하세요</option>
        {codes.data?.map((option) => (
          <option key={option.code} value={option.code}>
            {option.codeName}
          </option>
        ))}
        {inactive !== null && <option value={inactive.code}>{inactive.codeName}</option>}
      </Select>
      {codes.isError && <AreaError error={codes.error} onRetry={() => void codes.refetch()} />}
    </div>
  );
}

export function JobFormFields({ form, restricted, current = {} }: FieldsProps) {
  const text = (key: Exclude<keyof JobFormValues, 'workDates'>) => ({
    name: key,
    disabled: restricted,
    value: form.values[key],
    onChange: (event: ChangeEvent<HTMLInputElement>) => form.change(key, event.target.value),
    onBlur: () => form.blur(key),
    error: form.errors[key],
  });
  return (
    <>
      <Input label="제목" {...text('title')} />
      <div className="grid gap-4 sm:grid-cols-3">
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
      </div>
      <Input label="주소" {...text('address')} />
      <JobCalendar
        name="workDates"
        selected={form.values.workDates}
        onChange={(dates) => form.change('workDates', dates)}
        disabled={restricted}
        error={form.errors.workDates}
      />
      <div className="grid gap-4 sm:grid-cols-2">
        <Input label="시작 시간" type="time" {...text('startTime')} />
        <Input label="종료 시간" type="time" {...text('endTime')} />
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <Input label="모집 인원" inputMode="numeric" {...text('headcount')} />
        <Input label="일당" inputMode="numeric" {...text('dailyWage')} />
      </div>
      <div>
        <Textarea
          label="설명"
          name="description"
          value={form.values.description}
          onChange={(event) => form.change('description', event.target.value)}
          onBlur={() => form.blur('description')}
          error={form.errors.description}
        />
        <p className="mt-2 text-right text-xs tabular-nums text-text-muted">
          {form.values.description.length}/{LIMITS.DESCRIPTION_MAX}
        </p>
      </div>
    </>
  );
}

export function PhotoPicker({
  onPick,
  disabled = false,
}: {
  onPick: (files: File[]) => void;
  disabled?: boolean;
}) {
  return (
    <Input
      label="사진"
      name="photos"
      type="file"
      multiple
      accept={PHOTO_ACCEPT}
      disabled={disabled}
      onChange={(event) => {
        const files = Array.from(event.target.files ?? []);
        event.target.value = '';
        if (files.length > 0) {
          onPick(files);
        }
      }}
    />
  );
}
