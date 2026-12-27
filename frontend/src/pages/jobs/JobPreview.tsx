import { useCodes } from '../../api/hooks/useCodes';
import type { JobDetail } from '../../api/hooks/useJobs';
import { useAuth } from '../../auth/useAuth';
import { RowList } from '../../components/RowList';
import { formatWon } from '../../lib/format';
import { isNonNegativeInt, withoutSeparators } from '../../lib/validation';
import { dailyWageOf, durationOf, workMinutesOf } from '../../lib/workTime';
import type { CurrentCodes, JobFormValues } from './JobFormFields';
import { JobRow } from './JobRow';

type Pay = { dailyWage: number; hourlyWage: number | null; workMinutes: number | null };

function amountOf(value: string): number | null {
  const amount = withoutSeparators(value);
  return isNonNegativeInt(amount) && Number(amount) > 0 ? Number(amount) : null;
}

function minutesOf({ startTime, endTime, restMinutes }: JobFormValues): number | null {
  if (startTime === '' || endTime === '') {
    return null;
  }
  const minutes = workMinutesOf(startTime, endTime, Number(restMinutes));
  return minutes > 0 ? minutes : null;
}

function payOf(values: JobFormValues): Pay | null {
  const workMinutes = minutesOf(values);
  if (values.payType === 'DAILY') {
    const dailyWage = amountOf(values.dailyWage);
    return dailyWage === null ? null : { dailyWage, hourlyWage: null, workMinutes };
  }
  const hourlyWage = amountOf(values.hourlyWage);
  return hourlyWage === null || workMinutes === null
    ? null
    : { dailyWage: dailyWageOf(hourlyWage, workMinutes), hourlyWage, workMinutes };
}

export function JobPaySummary({ values }: { values: JobFormValues }) {
  const pay = payOf(values);
  const headcount = amountOf(values.headcount);
  if (pay === null) {
    return null;
  }
  const { dailyWage, workMinutes } = pay;
  const days = values.workDates.length;
  return (
    <p className="pay-summary">
      한 사람이 하루 {workMinutes !== null && `${durationOf(workMinutes)} 일하고 `}
      <b>{formatWon(dailyWage)}</b>을 받아요.
      {headcount !== null && days > 0 && (
        <>
          {` ${headcount}명씩 ${days}일이면 모두 `}
          <b>{formatWon(dailyWage * headcount * days)}</b>이에요.
        </>
      )}
    </p>
  );
}

export function JobPreview({
  values,
  job,
  current = {},
}: {
  values: JobFormValues;
  job?: JobDetail;
  current?: CurrentCodes;
}) {
  const auth = useAuth();
  const regions = useCodes('REGION');
  const pay = payOf(values);
  const headcount = amountOf(values.headcount);
  const firstWorkDate = [...values.workDates].sort()[0];
  const accepted =
    job?.dateSlots.find(({ workDate }) => workDate === firstWorkDate)?.acceptedCount ?? 0;
  const remaining = Math.max((headcount ?? 0) - accepted, 0);
  const endTimeMissing = values.endTime === '' && (job === undefined || job.endTime != null);
  const region = [
    ...(regions.data ?? []),
    ...(current.regionCode ? [current.regionCode] : []),
  ].find(({ code }) => code === values.regionCode);
  return (
    <aside className="job-preview" aria-label="미리보기">
      <p>작업자에게 이렇게 보여요</p>
      {pay === null ||
      headcount === null ||
      firstWorkDate === undefined ||
      values.startTime === '' ||
      endTimeMissing ? (
        <p className="job-preview-empty">작업일과 시간, 급여, 모집 인원을 넣으면 보여요.</p>
      ) : (
        <RowList label="미리보기 공고">
          <JobRow
            day={firstWorkDate}
            job={{
              ...pay,
              id: null,
              title: values.title.trim() === '' ? '제목을 적어 주세요' : values.title,
              regionName: region?.codeName ?? '지역',
              posterName: auth.status === 'member' ? auth.me.name : '',
              posterAvgRating: job?.poster.avgRating ?? null,
              startTime: values.startTime,
              endTime: values.endTime === '' ? null : values.endTime,
              firstWorkDate,
              workDayCount: values.workDates.length,
              remainingHeadcount: remaining,
              remainingOnDate: remaining,
            }}
          />
        </RowList>
      )}
    </aside>
  );
}
