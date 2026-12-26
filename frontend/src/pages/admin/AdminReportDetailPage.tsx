import { ArrowRight } from 'lucide-react';
import { useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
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
import { AdminPage } from '../../components/AdminPage';
import { Actions } from '../../components/AskBox';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { Columns } from '../../components/Columns';
import { DataTable } from '../../components/DataTable';
import { FactList } from '../../components/FactList';
import { FormErrorBox } from '../../components/FormErrorBox';
import { GradeToken } from '../../components/GradeToken';
import { Lines } from '../../components/Lines';
import { Modal } from '../../components/Modal';
import { PostTags } from '../../components/PostTags';
import { QueryArea } from '../../components/QueryArea';
import { StatusPage } from '../../components/StatusPage';
import { StatusTag } from '../../components/StatusTag';
import { Textarea } from '../../components/Textarea';
import { formatDate, formatDateTime, todayKst } from '../../lib/date';
import { showsInForm } from '../../lib/errors';
import { isEntityId } from '../../lib/ids';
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
import { HideModal as JobHideModal, UnblindJobButton } from './AdminJobDetailPage';
import { HideModal as SeekerHideModal, UnblindSeekerPostButton } from './AdminSeekerPostsPage';
import { canHideJob } from './jobActions';

const LIST_PATH = '/admin/reports';
const ACCEPT_NOTICE = '두 회원이 서로 차단돼요. 둘 사이에 신청 중인 지원은 취소돼요.';
const WITHDRAWN_NOTICE = '탈퇴한 회원이 있으면 승인해도 차단하지 않아요.';
const DISMISS_NOTICE = '신고만 닫혀요. 가려진 글은 따로 다시 보이게 해야 해요.';
const DEALING_COLUMNS = [
  { label: '공고', kind: 'text' },
  '신고자 역할',
  '지원일',
  '지원 상태',
  { label: '노쇼 날수', kind: 'number' },
] as const;
const PAST_COLUMNS = ['방향', '사유 유형', '상태', '접수일'] as const;

function Party({ role, party }: { role: string; party: ReportParty }) {
  return (
    <li>
      <small>{role}</small>
      <p>
        <Link to={`/admin/members/${party.id}`}>{party.name}</Link>
        <GradeToken code={party.gradeCode} />
        <StatusTag {...MEMBER_STATUS[party.status]} />
      </p>
    </li>
  );
}

function Summary({ report }: { report: ReportDetail }) {
  return (
    <Card label="신고 내용">
      <ul className="report-parties">
        <Party role="신고자" party={report.reporter} />
        <li aria-hidden="true">
          <ArrowRight size={18} />
        </li>
        <Party role="피신고자" party={report.target} />
      </ul>
      <blockquote className="report-content">
        <Lines text={report.content} />
      </blockquote>
      <p className="row-note sub">
        <span>{report.reasonName}</span>
        <span>{`${formatDateTime(report.createdAt)}에 접수`}</span>
      </p>
    </Card>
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
  const blinded = isBlinded(blindedPost);
  return (
    <Card title="신고한 글">
      <header className="reported-post">
        <h3>
          <Link to={title.to}>{title.text}</Link>
        </h3>
        <PostTags badge={badge} post={blindedPost} />
      </header>
      {blinded && blindedPost.blindedAt != null && (
        <p className="sub">{`${formatDateTime(blindedPost.blindedAt)}부터 가려짐`}</p>
      )}
      {status === 'HIDDEN' && <Lines text={`내린 사유: ${report.postHiddenReason ?? ''}`} />}
      {(blinded || hideable) && (
        <Actions>
          {blinded &&
            (jobPostId === null ? (
              <UnblindSeekerPostButton postId={seekerPostId ?? 0} refreshKeys={refreshKeys} />
            ) : (
              <UnblindJobButton jobId={jobPostId} refreshKeys={refreshKeys} />
            ))}
          {hideable && (
            <Button variant="secondary" size="sm" onClick={() => setHiding(true)}>
              글 내리기
            </Button>
          )}
        </Actions>
      )}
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
    </Card>
  );
}

function dealingRow(dealing: Dealing) {
  return {
    key: dealing.applicationId,
    cells: [
      dealing.jobTitle ?? '-',
      REPORTER_ROLE[dealing.reporterRole],
      formatDate(dealing.appliedAt),
      <StatusTag {...APPLICATION_STATUS[dealing.status]} />,
      dealing.noShowDays,
    ],
  };
}

function pastReportRow(past: PastReport) {
  return {
    key: past.id,
    cells: [
      REPORT_DIRECTION[past.direction],
      past.reasonName,
      <StatusTag {...REPORT_STATUS[past.status]} />,
      formatDate(past.createdAt),
    ],
  };
}

function History({ report }: { report: ReportDetail }) {
  return (
    <section className="admin-stack" aria-label="거래 이력">
      {report.dealings.length === 0 ? (
        <p className="sub">거래 이력: 없음</p>
      ) : (
        <DataTable
          caption="두 회원의 거래 이력"
          columns={DEALING_COLUMNS}
          rows={report.dealings.map(dealingRow)}
        />
      )}
      {report.pastReports.length === 0 ? (
        <p className="sub">서로에 대한 과거 신고: 없음</p>
      ) : (
        <DataTable
          caption="서로에 대한 과거 신고"
          columns={PAST_COLUMNS}
          rows={report.pastReports.map(pastReportRow)}
        />
      )}
    </section>
  );
}

function Result({ report }: { report: ReportDetail }) {
  return (
    <Card title="처리 결과">
      <FactList
        items={[
          ['처리 사유', <Lines text={report.adminComment ?? '-'} />],
          ['처리자', report.admin?.name ?? '-'],
          ['처리일', report.processedAt == null ? '-' : formatDate(report.processedAt)],
          ['차단 번호', report.blockId ?? '-'],
        ]}
      />
    </Card>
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
    <Card title="판정">
      <form
        ref={formRef}
        className="judge"
        aria-label="처리"
        noValidate
        onSubmit={(event) => event.preventDefault()}
      >
        <FactList
          layout="stacked"
          items={[
            ['승인하면', ACCEPT_NOTICE],
            ['기각하면', DISMISS_NOTICE],
          ]}
        />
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
        {withdrawn && <p className="sub">{WITHDRAWN_NOTICE}</p>}
        <Actions>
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
            disabled={pending}
            onClick={() => {
              if (valid()) {
                setConfirming(true);
              }
            }}
          >
            승인
          </Button>
        </Actions>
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
      </form>
    </Card>
  );
}

function ReportView({ report }: { report: ReportDetail }) {
  return (
    <AdminPage
      backTo={LIST_PATH}
      title={`신고 #${report.id}`}
      badge={<StatusTag {...REPORT_STATUS[report.status]} />}
    >
      <Columns
        side={
          report.status === 'RECEIVED' ? (
            <ProcessForm report={report} />
          ) : (
            <Result report={report} />
          )
        }
      >
        <Summary report={report} />
        <PostCard report={report} />
        <History report={report} />
      </Columns>
    </AdminPage>
  );
}

function ReportNotFound() {
  return (
    <StatusPage title="요청한 내용을 찾을 수 없어요" link={{ to: LIST_PATH, label: '목록으로' }} />
  );
}

function ReportContent({ id }: { id: number }) {
  const report = useAdminReport(id);
  return (
    <QueryArea query={report} rows={5} notFound={<ReportNotFound />}>
      {(data) => <ReportView report={data} />}
    </QueryArea>
  );
}

export function AdminReportDetailPage() {
  const { id } = useParams();
  return id !== undefined && isEntityId(id) ? (
    <ReportContent id={Number(id)} />
  ) : (
    <ReportNotFound />
  );
}
