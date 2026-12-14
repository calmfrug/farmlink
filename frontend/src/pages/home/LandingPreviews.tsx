import type { ReactNode } from 'react';
import { Badge } from '../../components/Badge';
import { APPLICATION_STATUS, JOB_STATUS } from '../../lib/labels';
import { Reveal } from './landingMotion';

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'] as const;
const LEADING_BLANKS = ['b1', 'b2'] as const;
const DAYS = Array.from({ length: 31 }, (_, index) => index + 1);
const SELECTED = new Set([16, 17, 18]);

function Calendar() {
  return (
    <div className="w-full max-w-[280px] rounded-2xl bg-bg-layer-basement p-4 text-fg-neutral">
      <div className="mb-3 flex items-baseline justify-between">
        <b className="text-base font-bold">2026년 12월</b>
        <span className="text-[13px] text-fg-neutral-muted">작업일 선택</span>
      </div>
      <div className="grid grid-cols-7 gap-1 text-center text-[13px] tabular-nums">
        {WEEKDAYS.map((weekday) => (
          <span
            key={weekday}
            className="grid h-[22px] place-items-center text-[11px] font-bold text-fg-neutral-subtle"
          >
            {weekday}
          </span>
        ))}
        {LEADING_BLANKS.map((key) => (
          <span key={key} />
        ))}
        {DAYS.map((day) => (
          <span
            key={day}
            className={`grid h-[30px] place-items-center rounded-full ${SELECTED.has(day) ? 'bg-bg-brand-solid font-bold text-fg-on-brand-solid' : ''}`}
          >
            {day}
          </span>
        ))}
      </div>
      <div className="mt-3 border-t border-[rgb(64_79_29/0.14)] pt-3 text-[13px] text-fg-neutral-muted">
        고른 날 <b className="text-fg-brand">3일</b> · 12/16, 12/17, 12/18
      </div>
    </div>
  );
}

export function CalendarPanel() {
  return (
    <Reveal
      decorative
      delay={200}
      className="mx-4 flex items-center justify-center bg-bg-brand-solid p-5 py-8 md:col-start-3 md:mx-0 md:aspect-[3/4] md:self-center"
    >
      <Calendar />
    </Reveal>
  );
}

function PreviewRow({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex items-center justify-between gap-2 rounded-lg bg-bg-layer-basement px-3 py-2.5 text-sm">
      <span>{label}</span>
      {children}
    </div>
  );
}

export function PostPreview() {
  return (
    <Reveal
      decorative
      delay={400}
      className="px-4 pb-14 pt-6 md:col-start-4 md:self-end md:px-6 md:py-8"
    >
      <div className="grid gap-2 rounded-2xl bg-bg-layer-default p-4 text-fg-neutral shadow-[0_0_0_1px_rgb(64_79_29/0.14)]">
        <PreviewRow label="작업일">
          <b className="tabular-nums">12/16 · 12/17 · 12/18</b>
        </PreviewRow>
        <PreviewRow label="일당">
          <b className="tabular-nums">130,000원</b>
        </PreviewRow>
        <PreviewRow label="모집 인원">
          <span className="flex items-center gap-2">
            <b className="tabular-nums">3명</b>
            <Badge {...JOB_STATUS.PENDING} />
          </span>
        </PreviewRow>
        <div className="mt-1 flex items-center gap-2 text-sm font-bold text-fg-brand">
          공고가 게시됐어요 <Badge {...JOB_STATUS.OPEN} />
        </div>
      </div>
    </Reveal>
  );
}

export function WorkerPanel() {
  return (
    <div
      aria-hidden="true"
      className="relative flex items-center justify-center bg-bg-brand-solid px-4 pb-24 pt-8 md:p-12"
    >
      <Reveal
        delay={100}
        className="grid w-full max-w-[380px] gap-3 rounded-2xl bg-bg-layer-default p-5 text-fg-neutral"
      >
        <div className="flex items-center justify-between gap-2">
          <b className="text-lg leading-6">사과 수확 일손 구합니다</b>
          <Badge {...JOB_STATUS.OPEN} />
        </div>
        <div className="text-sm text-fg-neutral-muted">경북 청송 · 사과 · 수확 · 12/16 외 2일</div>
        <div className="flex items-center justify-between gap-2">
          <span className="text-xl font-bold tabular-nums text-fg-brand">130,000원</span>
          <span className="text-[13px] tabular-nums text-fg-neutral-subtle">남은 2/3명</span>
        </div>
        <div className="mt-1 flex h-[52px] items-center justify-center rounded-xl bg-bg-brand-solid text-lg font-bold text-fg-on-brand-solid">
          지원하기
        </div>
      </Reveal>
      <Reveal
        delay={600}
        className="absolute bottom-6 right-4 flex min-h-11 items-center gap-2 rounded-lg bg-bg-layer-basement px-3 py-2.5 text-sm font-bold text-fg-brand shadow-[0_4px_16px_rgb(0_0_0/0.16)] md:bottom-[16%] md:right-[10%]"
      >
        지원했어요 <Badge {...APPLICATION_STATUS.APPLIED} />
      </Reveal>
    </div>
  );
}
