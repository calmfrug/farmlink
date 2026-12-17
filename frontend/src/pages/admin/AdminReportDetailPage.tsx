import { useRef, useState } from 'react';
import { Card } from '@astryxdesign/core/Card';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Heading, Text } from '@astryxdesign/core/Text';
import { TableRow } from '@astryxdesign/core/Table';
import { useParams } from 'react-router-dom';
import { Fields, Panel } from './Panel';
import {
  useAcceptReport,
  useAdminReport,
  useDismissReport,
  reportKey,
  type Dealing,
  type PastReport,
  type ReportDetail,
  type ReportParty,
} from '../../api/hooks/useAdminReports';
import { AreaError } from '../../components/AreaError';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Badge, BlindedBadge } from '../../components/Badge';
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { Table, Td } from '../../components/Table';
import { Textarea } from '../../components/Textarea';
import { Modal } from '../../components/Modal';
import { formatDate, formatDateTime, todayKst } from '../../lib/date';
import { errorView, showsInForm } from '../../lib/errors';
import {
  APPLICATION_STATUS,
  JOB_STATUS,
  MEMBER_STATUS,
  REPORT_DIRECTION,
  REPORT_STATUS,
  REPORTER_ROLE,
  SEEKER_POST_STATUS,
  isBlinded,
  type BadgeLabel,
} from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { reasonRule } from '../../lib/validation';
import { isEntityId } from '../../lib/ids';
import { canHideJob } from './jobActions';
import { HideModal as JobHideModal, UnblindJobButton } from './AdminJobDetailPage';
import { HideModal as SeekerHideModal, UnblindSeekerPostButton } from './AdminSeekerPostsPage';

const LIST_PATH = '/admin/reports';
const ACCEPT_NOTICE = '두 회원이 서로 차단돼요. 둘 사이에 신청 중인 지원은 취소돼요.';
const WITHDRAWN_NOTICE = '탈퇴한 회원이 있으면 승인해도 차단하지 않아요.';
const DEALING_COLUMNS = [
  '공고',
  '신고자 역할',
  '지원일',
  '지원 상태',
  { label: '노쇼 날수', align: 'end' },
] as const;
const PAST_COLUMNS = ['방향', '사유 유형', '상태', '접수일'] as const;

function Party({ party }: { party: ReportParty }) {
  return (
    <HStack gap={2} align="center" wrap="wrap">
      <Text>{party.name}</Text>
      <GradeToken code={party.gradeCode} />
      <Badge {...MEMBER_STATUS[party.status]} />
    </HStack>
  );
}

function Summary({ report }: { report: ReportDetail }) {
  return (
    <Panel label="신고 내용">
      <Fields
        items={[
          ['신고자', <Party key="reporter" party={report.reporter} />],
          ['피신고자', <Party key="target" party={report.target} />],
          ['사유 유형', report.reasonName],
          ['접수일', formatDate(report.createdAt)],
          ['내용', report.content],
        ]}
      />
    </Panel>
  );
}

function postBadge(isJob: boolean, status: string): BadgeLabel | undefined {
  const labels: Readonly<Record<string, BadgeLabel>> = isJob ? JOB_STATUS : SEEKER_POST_STATUS;
  return Object.hasOwn(labels, status) ? labels[status] : undefined;
}

function PostCard({ report }: { report: ReportDetail }) {
  const [hiding, setHiding] = useState(false);
  const jobPostId = report.jobPostId ?? null;
  const seekerPostId = report.seekerPostId ?? null;
  if (jobPostId === null && seekerPostId === null) {
    return null;
  }
  const status = report.postStatus ?? '';
  const badge = postBadge(jobPostId !== null, status);
  const hideable =
    report.postOwnedByTarget === true &&
    (jobPostId === null
      ? status === 'OPEN' || status === 'CLOSED'
      : canHideJob({ status, lastWorkDate: report.postLastWorkDate ?? '' }, todayKst()));
  const title =
    jobPostId === null
      ? { to: `/seekers/${seekerPostId}`, text: report.seekerPostTitle ?? String(seekerPostId) }
      : { to: `/admin/jobs/${jobPostId}`, text: report.jobTitle ?? String(jobPostId) };
  const refreshKeys = [reportKey(report.id)];
  const blindedPost = { status, blindedAt: report.postBlindedAt };
  return (
    <Panel label="신고한 글">
      <HStack gap={2} align="center" wrap="wrap" justify="between">
        <HStack gap={2} align="center" wrap="wrap">
          <Text color="secondary">신고한 글</Text>
          <Link href={title.to}>{title.text}</Link>
          {badge !== undefined && <Badge {...badge} />}
          <BlindedBadge post={blindedPost} />
          {blindedPost.blindedAt != null && isBlinded(blindedPost) && (
            <Text color="secondary" textWrap="nowrap">
              {`${formatDateTime(blindedPost.blindedAt)}부터 가려짐`}
            </Text>
          )}
        </HStack>
        <HStack gap={2} align="center" wrap="wrap">
          {isBlinded(blindedPost) &&
            (jobPostId === null ? (
              <UnblindSeekerPostButton postId={seekerPostId ?? 0} refreshKeys={refreshKeys} />
            ) : (
              <UnblindJobButton jobId={jobPostId} refreshKeys={refreshKeys} />
            ))}
          {hideable && (
            <Button variant="outline" size="sm" onClick={() => setHiding(true)}>
              글 내리기
            </Button>
          )}
        </HStack>
      </HStack>
      {status === 'HIDDEN' && <Text>{`내린 사유: ${report.postHiddenReason ?? ''}`}</Text>}
      {hiding &&
        (jobPostId === null ? (
          <SeekerHideModal
            postId={seekerPostId ?? 0}
            refreshKeys={refreshKeys}
            onClose={() => setHiding(false)}
          />
        ) : (
          <JobHideModal
            jobId={jobPostId}
            refreshKeys={refreshKeys}
            onClose={() => setHiding(false)}
          />
        ))}
    </Panel>
  );
}

function DealingRow({ dealing }: { dealing: Dealing }) {
  return (
    <TableRow>
      <Td wrap>{dealing.jobTitle ?? '-'}</Td>
      <Td>{REPORTER_ROLE[dealing.reporterRole]}</Td>
      <Td>{formatDate(dealing.appliedAt)}</Td>
      <Td>
        <Badge {...APPLICATION_STATUS[dealing.status]} />
      </Td>
      <Td align="end">{dealing.noShowDays}</Td>
    </TableRow>
  );
}

function PastReportRow({ past }: { past: PastReport }) {
  return (
    <TableRow>
      <Td>{REPORT_DIRECTION[past.direction]}</Td>
      <Td>{past.reasonName}</Td>
      <Td>
        <Badge {...REPORT_STATUS[past.status]} />
      </Td>
      <Td>{formatDate(past.createdAt)}</Td>
    </TableRow>
  );
}

function History({ report }: { report: ReportDetail }) {
  return (
    <Panel label="거래 이력">
      <Heading level={3}>두 회원의 거래 이력</Heading>
      {report.dealings.length === 0 ? (
        <Text color="secondary">거래 이력: 없음</Text>
      ) : (
        <Table columns={DEALING_COLUMNS}>
          {report.dealings.map((dealing) => (
            <DealingRow key={dealing.applicationId} dealing={dealing} />
          ))}
        </Table>
      )}
      {report.pastReports.length === 0 ? (
        <Text color="secondary">서로에 대한 과거 신고: 없음</Text>
      ) : (
        <Table columns={PAST_COLUMNS}>
          {report.pastReports.map((past) => (
            <PastReportRow key={past.id} past={past} />
          ))}
        </Table>
      )}
    </Panel>
  );
}

function Result({ report }: { report: ReportDetail }) {
  return (
    <Panel label="처리 결과">
      <Fields
        items={[
          ['처리 사유', report.adminComment ?? '-'],
          ['처리자', report.admin?.name ?? '-'],
          ['처리일', report.processedAt == null ? '-' : formatDate(report.processedAt)],
          ['차단 번호', report.blockId ?? '-'],
        ]}
      />
    </Panel>
  );
}

function AcceptModal({
  pending,
  onConfirm,
  onClose,
}: {
  pending: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  return (
    <Modal
      title="신고를 승인할까요?"
      description={ACCEPT_NOTICE}
      closeDisabled={pending}
      onClose={onClose}
      action={{ label: '승인', pending, onAction: onConfirm }}
    />
  );
}

function ProcessForm({ report }: { report: ReportDetail }) {
  const form = useForm({ comment: '' }, { comment: [reasonRule] });
  const formRef = useRef<HTMLFormElement>(null);
  const accept = useAcceptReport(report.id);
  const dismiss = useDismissReport(report.id);
  const [confirming, setConfirming] = useState(false);
  const pending = accept.isPending || dismiss.isPending;
  const withdrawn = report.reporter.status === 'WITHDRAWN' || report.target.status === 'WITHDRAWN';

  function valid(): boolean {
    return formRef.current !== null && form.validateForSubmit(formRef.current);
  }

  function showFailure(error: unknown): void {
    if (formRef.current !== null && showsInForm(error)) {
      form.showError(error, formRef.current);
    }
  }

  return (
    <form ref={formRef} aria-label="처리" noValidate onSubmit={(event) => event.preventDefault()}>
      <Card>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <Textarea
            label="처리 사유"
            name="comment"
            value={form.values.comment}
            disabled={pending}
            onChange={(event) => form.change('comment', event.target.value)}
            onBlur={() => form.blur('comment')}
            error={form.errors.comment}
          />
          {withdrawn && <Text color="secondary">{WITHDRAWN_NOTICE}</Text>}
          <HStack gap={2} justify="end">
            <Button
              variant="secondary"
              disabled={pending}
              onClick={() => {
                if (valid()) {
                  dismiss.mutate(form.values.comment, { onError: showFailure });
                }
              }}
            >
              기각
            </Button>
            <Button
              variant="danger"
              disabled={pending}
              onClick={() => {
                if (valid()) {
                  setConfirming(true);
                }
              }}
            >
              승인
            </Button>
          </HStack>
          {confirming && (
            <AcceptModal
              pending={accept.isPending}
              onConfirm={() =>
                accept.mutate(form.values.comment, {
                  onError: showFailure,
                  onSettled: () => setConfirming(false),
                })
              }
              onClose={() => setConfirming(false)}
            />
          )}
        </VStack>
      </Card>
    </form>
  );
}

function ReportView({ report }: { report: ReportDetail }) {
  return (
    <>
      <HStack>
        <Link href={LIST_PATH}>목록으로</Link>
      </HStack>
      <PageHeader
        title={`신고 #${report.id}`}
        badge={<Badge {...REPORT_STATUS[report.status]} />}
      />
      <Summary report={report} />
      <PostCard report={report} />
      <History report={report} />
      {report.status === 'RECEIVED' ? <ProcessForm report={report} /> : <Result report={report} />}
    </>
  );
}

function ReportNotFound() {
  return (
    <StatusPage title="요청한 내용을 찾을 수 없어요" link={{ to: LIST_PATH, label: '목록으로' }} />
  );
}

function ReportContent({ id }: { id: number }) {
  const report = useAdminReport(id);
  if (report.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (report.isError && errorView(report.error, 'query').display === 'notFound') {
    return <ReportNotFound />;
  }
  if (report.isError && report.data === undefined) {
    return <AreaError error={report.error} onRetry={() => void report.refetch()} />;
  }
  return <ReportView report={report.data} />;
}

export function AdminReportDetailPage() {
  const { id } = useParams();
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? <ReportContent id={Number(id)} /> : <ReportNotFound />}
    </Page>
  );
}
