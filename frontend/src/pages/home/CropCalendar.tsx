import { useMediaQuery } from '@astryxdesign/core/hooks';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { Link } from 'react-router-dom';
import { monthOf, todayKst } from '../../lib/date';
import { NARROW_SCREEN } from '../../routes/narrowScreen';
import {
  CROPS,
  barSpan,
  harvestCropsIn,
  joinNames,
  workIsActive,
  type Crop,
  type CropBar,
} from './cropCalendarData';

const MONTHS = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] as const;

type Segment = { columns: number; bar?: CropBar; key: string };

function segmentsOf(crop: Crop): readonly Segment[] {
  const segments: Segment[] = [];
  let cursor = 1;
  for (const bar of crop.bars) {
    if (bar.start > cursor) {
      segments.push({ columns: bar.start - cursor, key: `gap-${cursor}-${bar.start}` });
    }
    segments.push({
      columns: barSpan(bar),
      bar,
      key: `bar-${bar.work}-${bar.start}-${bar.end}`,
    });
    cursor = bar.end + 1;
  }
  if (cursor <= 12) {
    segments.push({ columns: 13 - cursor, key: `gap-${cursor}-13` });
  }
  return segments;
}

function barClass(crop: Crop, { work }: CropBar, month: number): string {
  if (work === '심기') {
    return 'crop-bar crop-bar-plant';
  }
  return workIsActive(crop, work, month) ? 'crop-bar crop-bar-now' : 'crop-bar';
}

function CropRow({ crop, month }: { crop: Crop; month: number }) {
  return (
    <tr>
      <td>
        <Link to={`/jobs?keyword=${encodeURIComponent(crop.name)}`}>{crop.name}</Link>
        {crop.works.map((work) => (
          <VisuallyHidden key={`${work.work}-${work.start}-${work.end}`}>
            {`${work.work} ${work.start}월~${work.end}월`}
          </VisuallyHidden>
        ))}
      </td>
      {segmentsOf(crop).map(({ key, columns, bar }) => (
        <td key={key} colSpan={columns} aria-hidden="true">
          {bar !== undefined && (
            <p className={barClass(crop, bar, month)}>{columns > 1 && bar.work}</p>
          )}
        </td>
      ))}
    </tr>
  );
}

export function CropCalendar() {
  const isNarrow = useMediaQuery(NARROW_SCREEN);
  const month = monthOf(todayKst());
  const crops = harvestCropsIn(month);

  return (
    <section aria-labelledby="landing-calendar-title" className="crop-calendar">
      <h2 id="landing-calendar-title">
        {`${month}월은 ${joinNames(crops.map((crop) => crop.name))} 철`}
      </h2>
      <p>작물을 누르면 공고가 나와요.</p>
      <table role="presentation">
        <thead aria-hidden="true">
          <tr>
            <td />
            {MONTHS.map((item) => (
              <td key={item} className={item === month ? 'month-now' : undefined}>
                {isNarrow ? item : `${item}월`}
              </td>
            ))}
          </tr>
        </thead>
        <tbody>
          {CROPS.map((crop) => (
            <CropRow key={crop.name} crop={crop} month={month} />
          ))}
        </tbody>
      </table>
      <p className="crop-calendar-note">지역과 품종마다 시기가 달라요. (농촌진흥청 자료)</p>
    </section>
  );
}
