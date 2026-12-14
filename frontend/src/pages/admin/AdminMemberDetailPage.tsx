import { PageBanner, PageBannerButton } from '../../../seed-design/ui/page-banner';
import { useState, type ReactNode } from 'react';
import { useParams, useSearchParams } from 'react-router-dom';
import {
  useAdminMember,
  useMemberHistory,
  type AdminMember,
  type MemberHistory,
} from '../../api/hooks/useAdminMembers';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { PageHeader } from '../../components/PageHeader';
import { RowMenu, type RowMenuItem } from '../../components/RowMenu';
import { CARD, PAGE } from '../../components/styles';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { Table, Td } from '../../components/Table';
import { formatDateTime } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatRating, formatWon } from '../../lib/format';
import { ADMIN_ACTION, MEMBER_STATUS, MEMBER_TYPE, gradeBadge } from '../../lib/labels';
import { parseListQuery } from '../../lib/listParams';
import { memberActions, type MemberActions } from './memberActions';
import { changeLines } from './memberHistory';
import {
  EditMemberModal,
  GradeModal,
  ResetPasswordModal,
  DismissResetModal,
  ResumeModal,
  SuspendModal,
  WithdrawModal,
} from './MemberModals';
import { isEntityId } from '../../lib/ids';

const HISTORY_COLUMNS = ['일시', '처리자', '처리', '변경 내용', '사유'] as const;

type Dialog = keyof MemberActions | 'dismissReset';

const MENU_ITEMS: readonly { action: keyof MemberActions; label: string; critical?: true }[] = [
  { action: 'suspend', label: '정지' },
  { action: 'resume', label: '해제' },
  { action: 'grade', label: '등급 지정' },
  { action: 'resetPassword', label: '임시 비밀번호 발급' },
  { action: 'withdraw', label: '탈퇴 처리', critical: true },
];

type FieldItem = readonly [label: string, value: ReactNode];

function dateTimeOrDash(value: string | undefined | null): string {
  return value === undefined || value === null ? '-' : formatDateTime(value);
}

function textOrDash(value: string | number | undefined | null): string {
  return value === undefined || value === null || value === '' ? '-' : String(value);
}

function basicFields(member: AdminMember): FieldItem[] {
  return [
    ['ID', member.id],
    ['이메일', textOrDash(member.email)],
    ['이름', textOrDash(member.name)],
    ['연락처', textOrDash(member.phone)],
    ['지역', textOrDash(member.regionName)],
    ['회원 유형', MEMBER_TYPE[member.memberType]],
    ['상태', <Badge key="status" {...MEMBER_STATUS[member.status]} />],
    ['등급', <Badge key="grade" {...gradeBadge(member.gradeCode)} />],
    ['등급 고정 만료일', textOrDash(member.gradeLockedUntil)],
    ['가입일', dateTimeOrDash(member.createdAt)],
    ['탈퇴일', dateTimeOrDash(member.withdrawnAt)],
    ['재설정 요청', dateTimeOrDash(member.passwordResetRequestedAt)],
    ['이용약관 동의', dateTimeOrDash(member.termsAgreedAt)],
    ['개인정보 동의', dateTimeOrDash(member.privacyAgreedAt)],
    ['로그인 실패 횟수', textOrDash(member.loginFailCount)],
    ['로그인 잠금 만료', dateTimeOrDash(member.loginLockedUntil)],
  ];
}

function activityFields(activity: NonNullable<AdminMember['activity']>): FieldItem[] {
  const count = (value: number | undefined) => textOrDash(value);
  return [
    ['등록 공고', count(activity.postedCount)],
    ['모집 중 공고', count(activity.openPostCount)],
    ['구인 완료', count(activity.completedAsPoster)],
    ['미지급 정산', count(activity.unpaidSettlementAsPosterCount)],
    ['미지급 정산 금액', formatWon(activity.unpaidSettlementAsPosterAmount ?? 0)],
    ['지원', count(activity.appliedCount)],
    ['진행 중 근무', count(activity.acceptedWorkCount)],
    ['근무 완료', count(activity.completedAsWorker)],
    ['최근 90일 노쇼', count(activity.noShowDays90d)],
    ['평균 평점', formatRating(activity.avgRating)],
    ['받은 평가', count(activity.reviewCount)],
    ['받은 신고', count(activity.reportsReceivedCount)],
    ['낸 신고', count(activity.reportsFiledCount)],
    ['활성 차단', count(activity.activeBlockCount)],
  ];
}

function Fields({ title, items }: { title: string; items: readonly FieldItem[] }) {
  return (
    <section aria-label={title} className={`${CARD} gap-4`}>
      <h2 className="text-lg font-bold tracking-tight text-text">{title}</h2>
      <dl className="grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-3">
        {items.map(([label, value]) => (
          <div key={label} className="flex flex-col gap-1">
            <dt className="text-xs font-medium text-text-muted">{label}</dt>
            <dd className="text-sm text-text tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

function HistoryRow({ item }: { item: MemberHistory }) {
  const lines = changeLines(item.changes);
  return (
    <tr>
      <Td>{dateTimeOrDash(item.createdAt)}</Td>
      <Td>{textOrDash(item.adminName)}</Td>
      <Td>{ADMIN_ACTION[item.action]}</Td>
      <Td>
        {lines.length === 0 ? (
          '-'
        ) : (
          <ul className="flex flex-col gap-1">
            {lines.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
        )}
      </Td>
      <Td>{textOrDash(item.reason)}</Td>
    </tr>
  );
}

function HistorySection({ id }: { id: number }) {
  const [search, setSearch] = useSearchParams();
  const { page } = parseListQuery(search, { fields: {} });
  const history = useMemberHistory(id, { page: String(page - 1) });

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  function body() {
    if (history.isPending) {
      return <SkeletonRows rows={3} />;
    }
    if (history.isError) {
      return <AreaError error={history.error} onRetry={() => void history.refetch()} />;
    }
    if (history.data.totalElements === 0) {
      return <EmptyState message="변경 이력이 없어요." />;
    }
    return (
      <>
        <Table columns={HISTORY_COLUMNS}>
          {history.data.content.map((item) => (
            <HistoryRow key={item.id} item={item} />
          ))}
        </Table>
        <div className="flex justify-center">
          <Pagination page={page} totalPages={history.data.totalPages} onChange={changePage} />
        </div>
      </>
    );
  }

  return (
    <section aria-label="변경 이력" className="flex flex-col gap-4">
      <h2 className="text-lg font-bold tracking-tight text-text">변경 이력</h2>
      {body()}
    </section>
  );
}

function ActionDialog({
  dialog,
  member,
  onClose,
}: {
  dialog: Dialog;
  member: AdminMember;
  onClose: () => void;
}) {
  switch (dialog) {
    case 'edit':
      return <EditMemberModal member={member} onClose={onClose} />;
    case 'suspend':
      return <SuspendModal member={member} onClose={onClose} />;
    case 'resume':
      return <ResumeModal member={member} onClose={onClose} />;
    case 'withdraw':
      return <WithdrawModal member={member} onClose={onClose} />;
    case 'grade':
      return <GradeModal member={member} onClose={onClose} />;
    case 'resetPassword':
      return <ResetPasswordModal member={member} onClose={onClose} />;
    case 'dismissReset':
      return <DismissResetModal member={member} onClose={onClose} />;
    default: {
      const exhaustive: never = dialog;
      return exhaustive;
    }
  }
}

function MemberDetail({ member }: { member: AdminMember }) {
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const actions = memberActions(member);
  const menuItems: RowMenuItem[] = MENU_ITEMS.filter((item) => actions[item.action]).map(
    (item) => ({
      label: item.label,
      critical: item.critical === true,
      onSelect: () => setDialog(item.action),
    }),
  );
  return (
    <>
      {member.status === 'SUSPENDED' && (
        <PageBanner
          tone="critical"
          description="정지된 회원이에요. 로그인할 수 없어요. 모집 중인 공고는 검색에 보이지 않아요."
        />
      )}
      {member.passwordResetRequestedAt !== undefined &&
        member.passwordResetRequestedAt !== null && (
          <PageBanner
            tone="warning"
            description={`${formatDateTime(member.passwordResetRequestedAt)}에 비밀번호 재설정을 요청했어요. 가입한 연락처로 본인인지 확인한 뒤 처리해 주세요.`}
            suffix={
              <div className="flex gap-3">
                <PageBannerButton onClick={() => setDialog('resetPassword')}>
                  임시 비밀번호 발급
                </PageBannerButton>
                <PageBannerButton onClick={() => setDialog('dismissReset')}>
                  요청 무시
                </PageBannerButton>
              </div>
            }
          />
        )}
      <PageHeader
        title={textOrDash(member.name)}
        action={
          <div className="flex items-center gap-2">
            {actions.edit && (
              <Button variant="secondary" onClick={() => setDialog('edit')}>
                수정
              </Button>
            )}
            <RowMenu items={menuItems} size="md" />
          </div>
        }
      />
      <Fields title="기본 정보" items={basicFields(member)} />
      {member.activity !== undefined && member.activity !== null && (
        <Fields title="활동" items={activityFields(member.activity)} />
      )}
      <HistorySection id={member.id} />
      {dialog !== null && (
        <ActionDialog dialog={dialog} member={member} onClose={() => setDialog(null)} />
      )}
    </>
  );
}

function MemberNotFound() {
  return (
    <StatusPage
      title="요청한 내용을 찾을 수 없어요"
      link={{ to: '/admin/members', label: '회원 목록' }}
    />
  );
}

function MemberContent({ id }: { id: number }) {
  const member = useAdminMember(id);
  if (member.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (member.isError && errorView(member.error, 'query').display === 'notFound') {
    return <MemberNotFound />;
  }
  if (member.isError && member.data === undefined) {
    return <AreaError error={member.error} onRetry={() => void member.refetch()} />;
  }
  return <MemberDetail member={member.data} />;
}

export function AdminMemberDetailPage() {
  const { id } = useParams();
  return (
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <MemberContent id={Number(id)} /> : <MemberNotFound />}
    </div>
  );
}
