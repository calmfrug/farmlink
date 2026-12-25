import { Page } from '../../components/Page';
import type { QueryKey } from '@tanstack/react-query';
import { useState } from 'react';
import { Banner } from '@astryxdesign/core/Banner';
import { HStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Heading, Text } from '@astryxdesign/core/Text';
import { useParams } from 'react-router-dom';
import { Panel } from './Panel';
import {
  useAdminJob,
  useHideJob,
  useUnblindJob,
  jobKey,
  useDeleteQuestionByAdmin,
} from '../../api/hooks/useAdminJobs';
import type { JobDetail } from '../../api/hooks/useJobs';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { ReasonModal } from '../../components/ReasonModal';
import { UnblindButton } from '../../components/UnblindButton';
import { StatusPage } from '../../components/StatusPage';
import { formatDateTime, todayKst } from '../../lib/date';
import { isBlinded } from '../../lib/labels';
import { JobHeading, JobInfo, JobPhotos, PosterRow } from '../jobs/JobInfo';
import { DeleteQuestionAction, QuestionPage, useQuestionPage } from '../jobs/QuestionPanel';
import { canHideJob } from './jobActions';
import { isEntityId } from '../../lib/ids';
import { Lines } from '../../components/Lines';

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

function Decision({ job }: { job: JobDetail }) {
  const [open, setOpen] = useState(false);
  const hideable = canHideJob(job, todayKst());
  const blinded = isBlinded(job);
  if (!hideable && !blinded) {
    return null;
  }
  return (
    <HStack gap={2} align="center" wrap="wrap">
      {hideable && (
        <Button variant="danger" onClick={() => setOpen(true)}>
          내리기
        </Button>
      )}
      {blinded && <UnblindJobButton jobId={job.id} />}
      {open && <HideModal jobId={job.id} onClose={() => setOpen(false)} />}
    </HStack>
  );
}

function Reasons({ job }: { job: JobDetail }) {
  const lines = [
    job.hiddenReason ? { status: 'error' as const, text: `내린 사유: ${job.hiddenReason}` } : null,
    job.cancelReason ? { status: 'info' as const, text: `취소 사유: ${job.cancelReason}` } : null,
  ].filter((line) => line !== null);
  if (lines.length === 0) {
    return null;
  }
  return (
    <Panel label="처리 사유">
      {lines.map((line) => (
        <Banner
          key={line.text}
          status={line.status}
          title={<Lines text={line.text} type="label" weight="semibold" color="inherit" />}
        />
      ))}
    </Panel>
  );
}

function QuestionActions({ jobId, questionId }: { jobId: number; questionId: number }) {
  const remove = useDeleteQuestionByAdmin(jobId);
  return (
    <HStack gap={2}>
      <DeleteQuestionAction questionId={questionId} remove={remove} />
    </HStack>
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

function JobDetailView({ job }: { job: JobDetail }) {
  return (
    <>
      <HStack>
        <Link href={LIST_PATH}>목록으로</Link>
      </HStack>
      <JobHeading
        job={job}
        note={
          isBlinded(job) && job.blindedAt != null ? (
            <Text color="secondary" textWrap="nowrap">
              {`${formatDateTime(job.blindedAt)}부터 가려짐`}
            </Text>
          ) : undefined
        }
      />
      <Reasons job={job} />
      <Decision job={job} />
      <JobPhotos key={job.id} job={job} />
      <JobInfo job={job} aside={<PosterRow job={job} showActions={false} />} />
      <Panel label="문의">
        <Heading level={3}>문의</Heading>
        <Questions jobId={job.id} />
      </Panel>
    </>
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
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? <JobDetailContent id={Number(id)} /> : <NotFoundJob />}
    </Page>
  );
}
