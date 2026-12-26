import { CheckboxList, CheckboxListItem } from '@astryxdesign/core/CheckboxList';
import type { JobDetail } from '../../api/hooks/useJobs';
import { Button } from '../../components/Button';
import { Seats } from '../../components/Seats';
import { StatusTag } from '../../components/StatusTag';
import { formatDay } from '../../lib/date';
import { APPLICATION_STATUS } from '../../lib/labels';
import { seatsOf } from '../../lib/workTime';

type DateSlots = JobDetail['dateSlots'];

export function WorkDayPicker({
  dateSlots,
  selected,
  error,
  onChange,
}: {
  dateSlots: DateSlots;
  selected: readonly string[];
  error: string | undefined;
  onChange: (dates: string[]) => void;
}) {
  const allDates = dateSlots.map((slot) => slot.workDate);
  const allSelected = selected.length === allDates.length;
  return (
    <section className="work-days">
      <CheckboxList
        label="일할 날"
        value={[...selected]}
        onChange={(next) => onChange([...next].sort())}
        status={error === undefined || error === '' ? undefined : { type: 'error', message: error }}
      >
        {dateSlots.map((slot) => (
          <CheckboxListItem
            key={slot.workDate}
            value={slot.workDate}
            label={formatDay(slot.workDate)}
            aria-label={`${formatDay(slot.workDate)}, ${seatsOf(slot.remaining)}`}
            endContent={<Seats remaining={slot.remaining} />}
          />
        ))}
      </CheckboxList>
      {allDates.length > 1 && (
        <Button variant="ghost" size="sm" onClick={() => onChange(allSelected ? [] : allDates)}>
          {allSelected ? '전체 해제' : '전체 선택'}
        </Button>
      )}
    </section>
  );
}

export function WorkDayList({
  dateSlots,
  application,
}: {
  dateSlots: DateSlots;
  application: JobDetail['myApplication'];
}) {
  const status =
    application?.status === 'APPLIED' || application?.status === 'ACCEPTED'
      ? application.status
      : null;
  const applied = status === null ? [] : (application?.workDates ?? []);
  const days =
    applied.length === 0 ? dateSlots : dateSlots.filter((slot) => applied.includes(slot.workDate));
  return (
    <section className="work-days">
      <h2>{applied.length === 0 ? '일할 날' : '지원한 날'}</h2>
      <ul>
        {days.map((slot) => (
          <li key={slot.workDate}>
            {formatDay(slot.workDate)}
            {status === null || applied.length === 0 ? (
              <Seats remaining={slot.remaining} />
            ) : (
              <StatusTag {...APPLICATION_STATUS[status]} />
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
