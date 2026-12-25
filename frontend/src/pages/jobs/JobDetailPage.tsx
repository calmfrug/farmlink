import { Banner } from '@astryxdesign/core/Banner';
import { VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Text } from '@astryxdesign/core/Text';
import { useCallback, useState, type ReactNode } from 'react';
import { useLocation, useNavigate, useParams } from 'react-router-dom';
import { useApply, useCancelApplication } from '../../api/hooks/useApplications';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { QueryArea } from '../../components/QueryArea';
import { Button, LinkButton } from '../../components/Button';
import { DateSlotPicker } from '../../components/DateSlotPicker';
import { ImpactTarget } from '../../components/ImpactTarget';
import { SkeletonRows } from '../../components/Skeleton';
import { Page } from '../../components/Page';
import { Modal } from '../../components/Modal';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { useHitstop } from '../../lib/impact';
import {
  APPLICATION_STATUS,
  BLINDED_NOTICE_TITLE,
  isBlinded,
  type BadgeLabel,
} from '../../lib/labels';
import { decideApplyButton, viewerOf } from './applyButton';
import { JobNotFound } from './JobNotFound';
import { JobHeading, JobInfo, JobPhotos, Panel, PosterRow } from './JobInfo';
import { ReportModal } from '../../components/ReportModal';
import { JobQuestions } from './JobQuestions';
import { isEntityId } from '../../lib/ids';
import { Lines } from '../../components/Lines';

const GUEST_ADDRESS_NOTE = '로그인하면 자세한 주소와 지도를 볼 수 있어요.';
const EDITABLE_STATUSES: readonly JobDetail['status'][] = ['OPEN'];

function CancelModal({ applicationId, onClose }: { applicationId: number; onClose: () => void }) {
  const cancel = useCancelApplication();
  return (
    <Modal
      title="지원을 취소할까요?"
      description="취소한 지원은 되돌릴 수 없어요."
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      action={{
        label: '지원 취소',
        destructive: true,
        pending: cancel.isPending,
        onAction: () => cancel.mutate({ applicationId }, { onSettled: onClose }),
      }}
    />
  );
}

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

function appliedBadges(
  application: JobDetail['myApplication'],
): Record<string, BadgeLabel> | undefined {
  if (application?.status !== 'APPLIED' && application?.status !== 'ACCEPTED') {
    return undefined;
  }
  const badge = APPLICATION_STATUS[application.status];
  return Object.fromEntries(application.workDates.map((date) => [date, badge]));
}

const NO_DATES_ID = 'job-apply-no-dates';

function useApplySection(job: JobDetail, me: Me | null) {
  const hold = useHitstop();
  const apply = useApply(job.id, hold);
  const [emphasized, setEmphasized] = useState(false);
  const clearEmphasis = useCallback(() => setEmphasized(false), []);
  const [confirmingId, setConfirmingId] = useState<number | null>(null);
  const allDates = job.dateSlots.map((slot) => slot.workDate);
  const [picked, setPicked] = useState<string[]>(allDates);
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
    picked,
    setPicked,
    button,
    selected,
    noDates,
    closedPicked,
  };
}

type ApplyPanel = ReturnType<typeof useApplySection>;

function ApplySection({ job, panel }: { job: JobDetail; panel: ApplyPanel }) {
  const navigate = useNavigate();
  const location = useLocation();
  const {
    apply,
    emphasized,
    setEmphasized,
    clearEmphasis,
    setConfirmingId,
    setPicked,
    button,
    selected,
    noDates,
    closedPicked,
  } = panel;

  function action(): ReactNode {
    switch (button.kind) {
      case 'login':
        return (
          <Button
            size="lg"
            width="100%"
            onClick={() => {
              void navigate(
                `/login?next=${encodeURIComponent(location.pathname + location.search)}`,
              );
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
              <Text id={NO_DATES_ID} color="secondary" size="sm">
                지원할 날짜를 하나 이상 골라 주세요.
              </Text>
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

  return (
    <VStack gap={3}>
      <DateSlotPicker
        label={button.kind === 'apply' ? '지원할 날짜' : '날짜별 모집 현황'}
        dateSlots={job.dateSlots}
        headcount={job.headcount ?? 0}
        selection={button.kind === 'apply' ? { selected, onChange: setPicked } : undefined}
        error={button.kind === 'apply' ? workDatesMessage(apply.error) : undefined}
        badges={appliedBadges(job.myApplication)}
      />
      {job.myApplication?.status === 'APPLIED' && (
        <Text color="secondary" size="sm">
          구인자가 수락하면 근무가 확정돼요.
        </Text>
      )}
      {button.kind === 'apply' && (
        <Text color="secondary" size="sm">
          일할 수 있는 날짜를 골라 지원해요.
        </Text>
      )}
      {button.kind === 'apply' && closedPicked && (
        <Text color="secondary" size="sm">
          마감한 날짜는 자리가 나면 자동으로 수락돼요.
        </Text>
      )}
      {action()}
    </VStack>
  );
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
    <Panel label="작성자 안내">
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
    </Panel>
  );
}

function JobDetailView({ job, me }: { job: JobDetail; me: Me | null }) {
  const viewer = viewerOf(job, me);
  const applyPanel = useApplySection(job, me);
  const [reporting, setReporting] = useState(false);
  return (
    <>
      <Link href="/jobs">목록으로</Link>
      <JobHeading
        job={job}
        action={
          viewer === 'owner' && EDITABLE_STATUSES.includes(job.status) ? (
            <LinkButton to={`/jobs/${job.id}/edit`} variant="secondary" size="sm">
              수정
            </LinkButton>
          ) : undefined
        }
      />
      {viewer === 'owner' && <OwnerGuide job={job} />}
      <JobPhotos key={job.id} job={job} />
      <JobInfo
        job={job}
        addressNote={viewer === 'guest' ? GUEST_ADDRESS_NOTE : undefined}
        isWorkFirst
        aside={
          <PosterRow
            job={job}
            showActions={viewer === 'user'}
            onReport={() => setReporting(true)}
          />
        }
      >
        <ApplySection key={job.id} job={job} panel={applyPanel} />
      </JobInfo>
      <JobQuestions job={job} me={me} />
      {applyPanel.confirmingId !== null && (
        <CancelModal
          applicationId={applyPanel.confirmingId}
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
