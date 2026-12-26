import type { QueryKey } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  useAdminJob,
  useHideJob,
  useUnblindJob,
  jobKey,
  useDeleteQuestionByAdmin,
} from '../../api/hooks/useAdminJobs';
import type { JobDetail } from '../../api/hooks/useJobs';
import { AdminPage, CardPair } from '../../components/AdminPage';
import { Actions, AskBox } from '../../components/AskBox';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { FactList, type Fact } from '../../components/FactList';
import { GradeToken } from '../../components/GradeToken';
import { Lines } from '../../components/Lines';
import { JobMap } from '../../components/map/JobMap';
import { PostTags } from '../../components/PostTags';
import { QueryArea } from '../../components/QueryArea';
import { ReasonModal } from '../../components/ReasonModal';
import { StatusPage } from '../../components/StatusPage';
import { UnblindButton } from '../../components/UnblindButton';
import { formatDateTime, formatMonthDay, todayKst, weekdayOf } from '../../lib/date';
import { formatRating, formatWon } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { isBlinded, JOB_STATUS } from '../../lib/labels';
import { payText, workTimeOf } from '../../lib/workTime';
import { JobPhotosButton } from '../jobs/JobBody';
import { WeatherList } from '../jobs/JobWeather';
import { DeleteQuestionAction, QuestionPage, useQuestionPage } from '../jobs/QuestionPanel';
import { canHideJob } from './jobActions';

const LIST_PATH = '/admin/jobs';

export function HideModal({
  jobId,
  refreshKeys,
  onClose,
}: {
  jobId: number;
  refreshKeys?: readonly QueryKey[];
  onClose: () => void;
}) {
  const hide = useHideJob(jobId, refreshKeys);
  return (
    <ReasonModal
      title="공고를 내릴까요?"
      description="내리면 작성자 말고는 볼 수 없어요. 진행 중인 지원과 제안은 취소돼요. 노쇼 이의가 있거나 오늘 출근을 신고한 지원은 처리가 끝날 때까지 남아요. 되돌릴 수 없어요."
      label="내린 사유"
      mode="required"
      confirmLabel="내리기"
      pending={hide.isPending}
      onConfirm={(reason, options) =>
        void hide.mutateAsync(reason).then(options.onSuccess, options.onError)
      }
      onClose={onClose}
    />
  );
}

export function UnblindJobButton({
  jobId,
  refreshKeys,
}: {
  jobId: number;
  refreshKeys?: readonly QueryKey[];
}) {
  return <UnblindButton unblind={useUnblindJob(jobId, refreshKeys)} />;
}

function HideButton({ job }: { job: JobDetail }) {
  const [open, setOpen] = useState(false);
  if (!canHideJob(job, todayKst())) {
    return null;
  }
  return (
    <>
      <Button variant="secondary" size="sm" onClick={() => setOpen(true)}>
        내리기
      </Button>
      {open && <HideModal jobId={job.id} onClose={() => setOpen(false)} />}
    </>
  );
}

function BlindedBox({ job }: { job: JobDetail }) {
  return (
    <AskBox
      title="신고가 들어와 검색에서 가려졌어요."
      actions={
        <>
          <HideButton job={job} />
          <UnblindJobButton jobId={job.id} />
        </>
      }
    >
      {job.blindedAt != null && `${formatDateTime(job.blindedAt)}부터 가려짐`}
    </AskBox>
  );
}

function Reasons({ job }: { job: JobDetail }) {
  const lines = [
    job.hiddenReason ? `내린 사유: ${job.hiddenReason}` : null,
    job.cancelReason ? `취소 사유: ${job.cancelReason}` : null,
  ].filter((line) => line !== null);
  if (lines.length === 0) {
    return null;
  }
  return (
    <Card label="처리 사유">
      {lines.map((line) => (
        <Lines key={line} text={line} />
      ))}
    </Card>
  );
}

function QuestionActions({ jobId, questionId }: { jobId: number; questionId: number }) {
  const remove = useDeleteQuestionByAdmin(jobId);
  return (
    <Actions>
      <DeleteQuestionAction questionId={questionId} remove={remove} />
    </Actions>
  );
}

function Questions({ jobId }: { jobId: number }) {
  const [page, changePage] = useQuestionPage();
  return (
    <QuestionPage
      jobId={jobId}
      jobKeyOf={jobKey}
      page={page}
      onPage={changePage}
      renderActions={(item) => <QuestionActions jobId={jobId} questionId={item.id} />}
    />
  );
}

function factsOf(job: JobDetail): Fact[] {
  const { poster } = job;
  return [
    [
      '구인자',
      <>
        <Link to={`/admin/members/${poster.id}`}>{poster.name}</Link>{' '}
        <GradeToken code={poster.gradeCode} />
      </>,
    ],
    ['구인자 평점', formatRating(poster.avgRating)],
    ['구인 완료', `${poster.completedCount ?? 0}건`],
    ['지역', job.regionName],
    ['주소', job.address],
    ['품목', job.cropName],
    ['작업 종류', job.workTypeName],
    ...(job.workDetail == null ? [] : [['세부 작업', job.workDetail] as const]),
    ['급여', payText(job)],
    ...(typeof job.hourlyWage === 'number'
      ? [['하루 급여', formatWon(job.dailyWage)] as const]
      : []),
    ['일하는 시간', workTimeOf(job)],
    ['작업일', job.workDates.map((day) => `${formatMonthDay(day)} ${weekdayOf(day)}`).join(', ')],
    ['남은 인원', `${job.remainingHeadcount} / ${job.headcount}명`],
  ];
}

function JobDetailView({ job }: { job: JobDetail }) {
  const blinded = isBlinded(job);
  return (
    <AdminPage
      backTo={LIST_PATH}
      title={job.title}
      badge={<PostTags badge={JOB_STATUS[job.status]} post={job} />}
      action={blinded ? undefined : <HideButton job={job} />}
    >
      {blinded && <BlindedBox job={job} />}
      <Reasons job={job} />
      <CardPair>
        <Card title="하는 일">
          <Lines text={job.description ?? '-'} />
          <JobPhotosButton job={job} />
          <JobMap job={job} />
        </Card>
        <Card title="공고 내용">
          <FactList items={factsOf(job)} />
        </Card>
      </CardPair>
      {job.weather.length > 0 && (
        <Card title="작업일 예보">
          <WeatherList weather={job.weather} />
        </Card>
      )}
      <Card title="문의">
        <Questions jobId={job.id} />
      </Card>
    </AdminPage>
  );
}

function JobDetailContent({ id }: { id: number }) {
  const detail = useAdminJob(id);
  return (
    <QueryArea query={detail} rows={5} notFound={<NotFoundJob />}>
      {(data) => <JobDetailView job={data} />}
    </QueryArea>
  );
}

function NotFoundJob() {
  return <StatusPage title="공고를 찾을 수 없어요." link={{ to: LIST_PATH, label: '목록으로' }} />;
}

export function AdminJobDetailPage() {
  const { id } = useParams();
  return id !== undefined && isEntityId(id) ? (
    <JobDetailContent id={Number(id)} />
  ) : (
    <NotFoundJob />
  );
}
