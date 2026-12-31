import { Banner } from '@astryxdesign/core/Banner';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { ArrowLeft } from 'lucide-react';
import { useCallback, useState } from 'react';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useApply } from '../../api/hooks/useApplications';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { CancelApplicationModal } from '../../components/CancelApplicationModal';
import { Card } from '../../components/Card';
import { ImpactTarget } from '../../components/ImpactTarget';
import { Lines } from '../../components/Lines';
import { Page } from '../../components/Page';
import { QueryArea } from '../../components/QueryArea';
import { ReportModal } from '../../components/ReportModal';
import { SkeletonRows } from '../../components/Skeleton';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { useHitstop } from '../../lib/impact';
import { BLINDED_NOTICE_TITLE, isBlinded } from '../../lib/labels';
import { durationOf } from '../../lib/workTime';
import { NARROW_SCREEN } from '../../routes/narrowScreen';
import { decideApplyButton, viewerOf } from './applyButton';
import { JobDescription, JobHead, JobKeyFacts, JobPlace, JobPoster, JobSection } from './JobBody';
import { JobNotFound } from './JobNotFound';
import { JobQuestions } from './JobQuestions';
import { WeatherList } from './JobWeather';
import { WorkDayList, WorkDayPicker } from './WorkDayPicker';

const GUEST_ADDRESS_NOTE = '로그인하면 자세한 주소와 지도를 볼 수 있어요.';

function workDatesMessage(error: unknown): string | undefined {
  if (error === null) {
    return undefined;
  }
  const view = errorView(error, 'form');
  if (view.display !== 'field' && view.display !== 'form') {
    return undefined;
  }
  return (
    view.fieldErrors.find((fieldError) => fieldError.field === 'workDates')?.message ?? view.message
  );
}

const NO_DATES_ID = 'job-apply-no-dates';

function useApplySection(job: JobDetail, me: Me | null, pickedDay: string | null) {
  const hold = useHitstop();
  const apply = useApply(job.id, hold);
  const [emphasized, setEmphasized] = useState(false);
  const clearEmphasis = useCallback(() => setEmphasized(false), []);
  const [confirmingId, setConfirmingId] = useState<number | null>(null);
  const allDates = job.dateSlots.map((slot) => slot.workDate);
  const [picked, setPicked] = useState<string[]>(
    pickedDay !== null && allDates.includes(pickedDay) ? [pickedDay] : allDates,
  );
  const button = decideApplyButton(job, me, todayKst());
  const selected = picked.filter((date) => allDates.includes(date));
  const noDates = selected.length === 0 && !apply.isPending;
  const closedPicked = job.dateSlots.some(
    (slot) => slot.remaining === 0 && selected.includes(slot.workDate),
  );
  return {
    apply,
    emphasized,
    setEmphasized,
    clearEmphasis,
    confirmingId,
    setConfirmingId,
    setPicked,
    button,
    selected,
    noDates,
    closedPicked,
  };
}

type ApplyPanel = ReturnType<typeof useApplySection>;

function ApplyAction({ panel }: { panel: ApplyPanel }) {
  const navigate = useNavigate();
  const location = useLocation();
  const { apply, emphasized, setEmphasized, clearEmphasis, setConfirmingId, button } = panel;
  const { selected, noDates } = panel;

  switch (button.kind) {
    case 'login':
      return (
        <Button
          size="lg"
          width="100%"
          onClick={() => {
            void navigate(`/login?next=${encodeURIComponent(location.pathname + location.search)}`);
          }}
        >
          지원하기
        </Button>
      );
    case 'apply':
      return (
        <>
          <Button
            pending={apply.isPending}
            size="lg"
            width="100%"
            disabled={apply.isPending || selected.length === 0}
            aria-describedby={noDates ? NO_DATES_ID : undefined}
            onClick={() => apply.mutate(selected, { onSuccess: () => setEmphasized(true) })}
          >
            지원하기
          </Button>
          {noDates && (
            <p id={NO_DATES_ID} className="sub">
              지원할 날짜를 하나 이상 골라 주세요.
            </p>
          )}
        </>
      );
    case 'cancel': {
      const { applicationId } = button;
      return (
        <ImpactTarget active={emphasized} onDone={clearEmphasis} width="100%">
          <Button
            variant="secondary"
            size="lg"
            width="100%"
            onClick={() => setConfirmingId(applicationId)}
          >
            지원 취소
          </Button>
        </ImpactTarget>
      );
    }
    case 'disabled':
      return (
        <Button variant="secondary" size="lg" width="100%" disabled>
          {button.label}
        </Button>
      );
    case 'none':
      return null;
  }
}

function daysWorked(job: JobDetail, { button, selected }: ApplyPanel): number | null {
  switch (button.kind) {
    case 'apply':
      return selected.length;
    case 'login':
      return 1;
    case 'cancel':
      return job.myApplication?.workDates.length || null;
    case 'disabled':
    case 'none':
      return null;
  }
}

function PayTotal({ job, panel }: { job: JobDetail; panel: ApplyPanel }) {
  const days = daysWorked(job, panel);
  if (days === null) {
    return null;
  }
  const isHourly = typeof job.hourlyWage === 'number' && typeof job.workMinutes === 'number';
  return (
    <p className="pay-total" aria-live="polite">
      {isHourly ? `${durationOf(job.workMinutes ?? 0)}씩 ${days}일` : `${days}일 일하면`}{' '}
      <strong>{formatWon(job.dailyWage * days)}</strong>
    </p>
  );
}

function WorkDays({ job, panel }: { job: JobDetail; panel: ApplyPanel }) {
  const { apply, button, selected, setPicked, closedPicked } = panel;
  if (button.kind !== 'apply') {
    return <WorkDayList dateSlots={job.dateSlots} application={job.myApplication} />;
  }
  return (
    <>
      <WorkDayPicker
        dateSlots={job.dateSlots}
        selected={selected}
        error={workDatesMessage(apply.error)}
        onChange={setPicked}
      />
      {closedPicked && (
        <p className="sub">
          마감한 날짜는 대기예요. 수락된 사람이 취소해 고른 날짜마다 자리가 있으면 지원한 순서대로
          자동으로 수락돼요.
        </p>
      )}
    </>
  );
}

function ApplyHint({ job, panel }: { job: JobDetail; panel: ApplyPanel }) {
  return panel.button.kind === 'apply' || job.myApplication?.status === 'APPLIED' ? (
    <p className="sub">구인자가 수락하면 근무가 확정돼요.</p>
  ) : null;
}

type OwnerNotice = { status: 'error' | 'info' | 'warning'; title?: string; text: string };

function statusNotices(job: JobDetail): OwnerNotice[] {
  if (job.status === 'HIDDEN') {
    return [
      {
        status: 'error',
        title: '관리자가 내린 공고예요.',
        text: `내린 사유: ${job.hiddenReason ?? '-'}`,
      },
    ];
  }
  if (job.status === 'CANCELED') {
    return [{ status: 'info', text: `취소 사유: ${job.cancelReason ?? '-'}` }];
  }
  return [];
}

const BLINDED_NOTICE: OwnerNotice = {
  status: 'warning',
  title: BLINDED_NOTICE_TITLE,
  text: '검토하는 동안 검색에 나오지 않아요. 진행 중인 지원과 근무는 그대로예요. 문제가 없으면 다시 보여요.',
};

function ownerNotices(job: JobDetail): OwnerNotice[] {
  return [...(isBlinded(job) ? [BLINDED_NOTICE] : []), ...statusNotices(job)];
}

function OwnerGuide({ job }: { job: JobDetail }) {
  const notices = ownerNotices(job);
  if (notices.length === 0) {
    return null;
  }
  return (
    <section className="owner-guide" aria-label="작성자 안내">
      {notices.map((notice) => (
        <Banner
          key={notice.text}
          status={notice.status}
          title={
            notice.title ?? (
              <Lines text={notice.text} type="label" weight="semibold" color="inherit" />
            )
          }
          description={
            notice.title === undefined ? undefined : (
              <Lines text={notice.text} type="supporting" color="inherit" />
            )
          }
        />
      ))}
    </section>
  );
}

function JobDetailView({ job, me }: { job: JobDetail; me: Me | null }) {
  const viewer = viewerOf(job, me);
  const [search] = useSearchParams();
  const pickedDay = search.get('date');
  const applyPanel = useApplySection(job, me, pickedDay);
  const [reporting, setReporting] = useState(false);
  const isNarrow = useMediaQuery(NARROW_SCREEN);
  const listDay = job.workDates.find((date) => date === pickedDay);
  const days = <WorkDays job={job} panel={applyPanel} />;
  const action = (
    <>
      <PayTotal job={job} panel={applyPanel} />
      <ApplyAction panel={applyPanel} />
    </>
  );
  const hint = <ApplyHint job={job} panel={applyPanel} />;
  return (
    <>
      <Link
        className="back-link"
        to={listDay === undefined ? '/jobs' : `/jobs?dateFrom=${listDay}&dateTo=${listDay}`}
        aria-label="목록으로"
      >
        <ArrowLeft size={22} aria-hidden="true" />
        목록
      </Link>
      <article className="job-detail">
        <section aria-label="공고 내용">
          <JobHead job={job} isOwner={viewer === 'owner'} />
          {viewer === 'owner' && <OwnerGuide job={job} />}
          <JobKeyFacts key={job.id} job={job} />
          {isNarrow && (
            <>
              {days}
              {hint}
            </>
          )}
          {job.description != null && <JobDescription text={job.description} />}
          <JobPlace job={job} note={viewer === 'guest' ? GUEST_ADDRESS_NOTE : undefined} />
          {job.weather.length > 0 && (
            <JobSection title="작업일 예보">
              <WeatherList weather={job.weather} />
            </JobSection>
          )}
          <JobPoster job={job} showsProfile={viewer === 'user'} />
          <JobSection title="문의">
            <JobQuestions job={job} me={me} />
          </JobSection>
          {viewer === 'user' && (
            <Button variant="ghost" className="quiet" onClick={() => setReporting(true)}>
              신고하기
            </Button>
          )}
        </section>
        {!isNarrow && (
          <aside aria-label="지원">
            <Card>
              {days}
              {action}
              {hint}
            </Card>
          </aside>
        )}
      </article>
      {isNarrow && applyPanel.button.kind !== 'none' && (
        <aside className="apply-dock" aria-label="지원">
          {action}
        </aside>
      )}
      {applyPanel.confirmingId !== null && (
        <CancelApplicationModal
          applicationId={applyPanel.confirmingId}
          workDates={job.myApplication?.workDates ?? []}
          description="취소한 지원은 되돌릴 수 없어요."
          onClose={() => applyPanel.setConfirmingId(null)}
        />
      )}
      {reporting && (
        <ReportModal
          targetId={job.poster.id}
          jobPostId={job.id}
          onClose={() => setReporting(false)}
        />
      )}
    </>
  );
}

function JobDetailContent({ id }: { id: number }) {
  const detail = useJobDetail(id);
  const auth = useAuth();
  if (auth.status === 'loading') {
    return <SkeletonRows rows={5} />;
  }
  return (
    <QueryArea query={detail} rows={5} notFound={<JobNotFound />}>
      {(data) => {
        switch (auth.status) {
          case 'error':
            return <AreaError error={auth.error} onRetry={auth.retry} />;
          case 'guest':
            return <JobDetailView key={data.id} job={data} me={null} />;
          case 'member':
            return <JobDetailView key={data.id} job={data} me={auth.me} />;
        }
      }}
    </QueryArea>
  );
}

export function JobDetailPage() {
  const { id } = useParams();
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? <JobDetailContent id={Number(id)} /> : <JobNotFound />}
    </Page>
  );
}
