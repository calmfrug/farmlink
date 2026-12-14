import { useRef, useState, type ReactNode } from 'react';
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
import { AreaError } from '../../components/AreaError';
import { PageHeader } from '../../components/PageHeader';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { SkeletonRows } from '../../components/Skeleton';
import { CARD, LINK, PAGE } from '../../components/styles';
import { StatusPage } from '../../components/StatusPage';
import { Table, Td } from '../../components/Table';
import { Textarea } from '../../components/Textarea';
import { Modal } from '../../components/Modal';
import { formatDate, todayKst } from '../../lib/date';
import { errorView, showsInForm } from '../../lib/errors';
import {
  APPLICATION_STATUS,
  JOB_STATUS,
  MEMBER_STATUS,
  REPORT_DIRECTION,
  REPORT_STATUS,
  REPORTER_ROLE,
  SEEKER_POST_STATUS,
  gradeBadge,
  type BadgeLabel,
} from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { reasonRule } from '../../lib/validation';
import { isEntityId } from '../../lib/ids';
import { canHideJob } from './jobActions';
import { HideModal as JobHideModal } from './AdminJobDetailPage';
import { HideModal as SeekerHideModal } from './AdminSeekerPostsPage';

const LIST_PATH = '/admin/reports';
const ACCEPT_NOTICE = '두 회원이 서로 차단되고 둘 사이의 APPLIED 지원이 취소돼요.';
const WITHDRAWN_NOTICE = '탈퇴 회원이 있어 승인해도 차단은 생성하지 않아요.';
const DEALING_COLUMNS = ['공고', '신고자 역할', '지원일', '지원 상태', '노쇼 날수'] as const;
const PAST_COLUMNS = ['방향', '사유 유형', '상태', '접수일'] as const;

function Party({ party }: { party: ReportParty }) {
  return (
    <span className="flex flex-wrap items-center gap-2">
      <span>{party.name}</span>
      <Badge {...gradeBadge(party.gradeCode)} />
      <Badge {...MEMBER_STATUS[party.status]} />
    </span>
  );
}

function Fields({ items }: { items: readonly (readonly [label: string, value: ReactNode])[] }) {
  return (
    <dl className="mt-4 grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2">
      {items.map(([label, value]) => (
        <div key={label} className="flex flex-col gap-1">
          <dt className="text-xs font-medium text-text-muted">{label}</dt>
          <dd className="text-sm text-text">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

function Summary({ report }: { report: ReportDetail }) {
  return (
    <section aria-label="신고 내용" className={CARD}>
      <Fields
        items={[
          ['신고자', <Party key="reporter" party={report.reporter} />],
          ['피신고자', <Party key="target" party={report.target} />],
          ['사유 유형', report.reasonName],
          ['접수일', formatDate(report.createdAt)],
          ['내용', report.content],
        ]}
      />
    </section>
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
  return (
    <section aria-label="신고한 글" className={`${CARD} flex flex-col gap-3`}>
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-xs font-medium text-text-muted">신고한 글</span>
        <Link to={title.to} className={LINK}>
          {title.text}
        </Link>
        {badge !== undefined && <Badge {...badge} />}
        {hideable && (
          <Button variant="outline" size="sm" className="ml-auto" onClick={() => setHiding(true)}>
            글 내리기
          </Button>
        )}
      </div>
      {status === 'HIDDEN' && (
        <p className="text-sm text-fg-critical">{`내린 사유: ${report.postHiddenReason ?? ''}`}</p>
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
    </section>
  );
}

function DealingRow({ dealing }: { dealing: Dealing }) {
  return (
    <tr>
      <Td>{dealing.jobTitle ?? '-'}</Td>
      <Td>{REPORTER_ROLE[dealing.reporterRole]}</Td>
      <Td>{formatDate(dealing.appliedAt)}</Td>
      <Td>
        <Badge {...APPLICATION_STATUS[dealing.status]} />
      </Td>
      <Td>{dealing.noShowDays}</Td>
    </tr>
  );
}

function PastReportRow({ past }: { past: PastReport }) {
  return (
    <tr>
      <Td>{REPORT_DIRECTION[past.direction]}</Td>
      <Td>{past.reasonName}</Td>
      <Td>
        <Badge {...REPORT_STATUS[past.status]} />
      </Td>
      <Td>{formatDate(past.createdAt)}</Td>
    </tr>
  );
}

function History({ report }: { report: ReportDetail }) {
  return (
    <section aria-label="거래 이력" className={`${CARD} flex flex-col gap-4`}>
      <h2 className="text-lg font-bold tracking-tight text-text">두 회원의 거래 이력</h2>
      {report.dealings.length === 0 ? (
        <p className="text-sm text-text-sub">거래 이력: 없음</p>
      ) : (
        <Table columns={DEALING_COLUMNS}>
          {report.dealings.map((dealing) => (
            <DealingRow key={dealing.applicationId} dealing={dealing} />
          ))}
        </Table>
      )}
      {report.pastReports.length === 0 ? (
        <p className="text-sm text-text-sub">서로에 대한 과거 신고: 없음</p>
      ) : (
        <Table columns={PAST_COLUMNS}>
          {report.pastReports.map((past) => (
            <PastReportRow key={past.id} past={past} />
          ))}
        </Table>
      )}
    </section>
  );
}

function Result({ report }: { report: ReportDetail }) {
  return (
    <section aria-label="처리 결과" className={CARD}>
      <Fields
        items={[
          ['처리 사유', report.adminComment ?? '-'],
          ['처리자', report.admin?.name ?? '-'],
          ['처리일', report.processedAt == null ? '-' : formatDate(report.processedAt)],
          ['차단 번호', report.blockId ?? '-'],
        ]}
      />
    </section>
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
      actions={
        <Button pending={pending} className="flex-1" disabled={pending} onClick={onConfirm}>
          승인
        </Button>
      }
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
    <form
      ref={formRef}
      aria-label="처리"
      noValidate
      onSubmit={(event) => event.preventDefault()}
      className={`${CARD} flex flex-col gap-4`}
    >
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
      {withdrawn && <p className="text-sm text-text-sub">{WITHDRAWN_NOTICE}</p>}
      <div className="flex justify-end gap-2">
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
      </div>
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
  );
}

function ReportView({ report }: { report: ReportDetail }) {
  return (
    <>
      <Link to={LIST_PATH} className={`self-start ${LINK}`}>
        목록으로
      </Link>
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
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <ReportContent id={Number(id)} /> : <ReportNotFound />}
    </div>
  );
}
