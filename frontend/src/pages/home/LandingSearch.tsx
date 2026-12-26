import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useCodes } from '../../api/hooks/useCodes';
import { useJobDateCounts } from '../../api/hooks/useJobs';
import { Button } from '../../components/Button';
import { DayWeek } from '../../components/DayWeek';
import { Select } from '../../components/Select';
import { addDays, dayOfMonth, todayKst } from '../../lib/date';

const DAYS_SHOWN = 7;

function submitLabel(day: string | null, count: number): string {
  if (day === null) {
    return '일자리 보기';
  }
  const jobs = count > 0 ? `일자리 ${count}곳` : '일자리';
  return `${dayOfMonth(day)}일 ${jobs} 보기`;
}

export function LandingSearch() {
  const navigate = useNavigate();
  const regions = useCodes('REGION').data ?? [];
  const [regionCode, setRegionCode] = useState('');
  const [picked, setPicked] = useState<string | null>(null);

  const today = todayKst();
  const days = Array.from({ length: DAYS_SHOWN }, (_, index) => addDays(today, index));
  const query = useJobDateCounts(regionCode === '' ? {} : { regionCode }, {
    from: today,
    to: addDays(today, DAYS_SHOWN - 1),
  });
  const received = query.isError
    ? undefined
    : query.data && Object.fromEntries(query.data.map((item) => [item.workDate, item.count]));
  const counts = query.isPlaceholderData ? undefined : received;
  const day = picked ?? days.find((date) => (received?.[date] ?? 0) > 0) ?? null;

  function submit(event: FormEvent) {
    event.preventDefault();
    const params = new URLSearchParams({
      ...(regionCode === '' ? {} : { regionCode }),
      ...(day === null ? {} : { dateFrom: day, dateTo: day }),
    });
    void navigate({ pathname: '/jobs', search: params.toString() });
  }

  return (
    <form role="search" aria-label="공고 찾기" className="landing-search" onSubmit={submit}>
      <Select
        label="지역"
        name="regionCode"
        value={regionCode}
        onChange={(event) => setRegionCode(event.target.value)}
      >
        <option value="">전국</option>
        {regions.map((region) => (
          <option key={region.code} value={region.code}>
            {region.codeName}
          </option>
        ))}
      </Select>
      <DayWeek label="일할 날" days={days} selected={day} counts={counts} onChange={setPicked} />
      <Button type="submit" size="lg" width="100%">
        {submitLabel(day, day === null ? 0 : (counts?.[day] ?? 0))}
      </Button>
    </form>
  );
}
