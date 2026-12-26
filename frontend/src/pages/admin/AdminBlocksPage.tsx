import { useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAdminBlocks, useReleaseBlock, type Block } from '../../api/hooks/useAdminBlocks';
import type { QueryValues } from '../../api/paths';
import { AdminFilter } from '../../components/AdminFilter';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Button } from '../../components/Button';
import { Chips } from '../../components/Chips';
import { DataTable } from '../../components/DataTable';
import { Input } from '../../components/Input';
import { Lines } from '../../components/Lines';
import { ReasonModal } from '../../components/ReasonModal';
import { StatusTag } from '../../components/StatusTag';
import { formatDate } from '../../lib/date';
import { BLOCK_ACTIVE } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { optionalNonNegativeIntRule, type Rules } from '../../lib/validation';

const SCHEMA: ListSchema<'/api/admin/blocks'> = {
  fields: {
    memberId: { kind: 'nonNegativeInt' },
    active: { kind: 'oneOf', values: ['true', 'false'] },
  },
};

const COLUMNS = [
  '두 회원',
  '상태',
  '관리',
  { label: '차단 사유', kind: 'text' },
  '신고',
  '차단일',
  '해제일',
  { label: '해제 사유', kind: 'text' },
] as const;
const ACTIVE_OPTIONS = [
  { value: '', label: '전체' },
  { value: 'true', label: BLOCK_ACTIVE.true.label },
  { value: 'false', label: BLOCK_ACTIVE.false.label },
];

type FilterValues = { memberId: string; active: string };

const FILTER_RULES: Rules<FilterValues> = { memberId: [optionalNonNegativeIntRule] };

function Handled({ at, by }: { at: string; by: string | undefined }) {
  return (
    <>
      {formatDate(at)} <small>{by}</small>
    </>
  );
}

function FilterForm({
  initial,
  onSearch,
}: {
  initial: FilterValues;
  onSearch: (values: FilterValues) => void;
}) {
  const form = useForm(initial, FILTER_RULES);

  const formRef = useRef<HTMLFormElement>(null);

  function search(values: FilterValues): void {
    if (formRef.current !== null && form.validateForSubmit(formRef.current)) {
      onSearch(values);
    }
  }

  return (
    <AdminFilter
      ref={formRef}
      label="차단 검색"
      onSubmit={() => search(form.values)}
      quick={
        <Chips
          label="상태"
          options={ACTIVE_OPTIONS}
          value={initial.active}
          onChange={(active) => search({ ...form.values, active })}
        />
      }
    >
      <Input
        label="회원 번호"
        name="memberId"
        inputMode="numeric"
        size="medium"
        value={form.values.memberId}
        onChange={(event) => form.change('memberId', event.target.value)}
        onBlur={() => form.blur('memberId')}
        error={form.errors.memberId}
      />
    </AdminFilter>
  );
}

function ReleaseModal({ block, onClose }: { block: Block; onClose: () => void }) {
  const release = useReleaseBlock();
  return (
    <ReasonModal
      title="차단을 해제할까요?"
      label="해제 사유"
      mode="required"
      confirmLabel="해제"
      pending={release.isPending}
      destructive={false}
      onConfirm={(reason, options) =>
        release.mutate(
          { id: block.id, reason },
          { onSuccess: options.onSuccess, onError: options.onError },
        )
      }
      onClose={onClose}
    />
  );
}

function rowOf(block: Block, onRelease: (block: Block) => void) {
  return {
    key: block.id,
    cells: [
      `${block.memberA.name}, ${block.memberB.name}`,
      <StatusTag {...(block.active ? BLOCK_ACTIVE.true : BLOCK_ACTIVE.false)} />,
      block.active ? (
        <Button variant="secondary" size="sm" onClick={() => onRelease(block)}>
          해제
        </Button>
      ) : (
        '-'
      ),
      <Lines text={block.reason} />,
      block.reportId == null ? (
        '-'
      ) : (
        <Link to={`/admin/reports/${block.reportId}`}>{`#${block.reportId}`}</Link>
      ),
      <Handled at={block.createdAt} by={block.blockedBy.name} />,
      block.releasedAt == null ? (
        '-'
      ) : (
        <Handled at={block.releasedAt} by={block.releasedBy?.name} />
      ),
      <Lines text={block.releaseReason ?? '-'} />,
    ],
  };
}

function BlockList({ params, page }: { params: QueryValues<'/api/admin/blocks'>; page: number }) {
  const blocks = useAdminBlocks(params);
  const [releasing, setReleasing] = useState<Block | null>(null);
  return (
    <>
      <AdminList query={blocks} empty="조건에 맞는 차단이 없어요." page={page}>
        {(items) => (
          <DataTable
            caption="차단 목록"
            columns={COLUMNS}
            rows={items.map((block) => rowOf(block, setReleasing))}
          />
        )}
      </AdminList>
      {releasing !== null && <ReleaseModal block={releasing} onClose={() => setReleasing(null)} />}
    </>
  );
}

export function AdminBlocksPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};

  return (
    <AdminPage title="차단">
      <FilterForm
        key={`${query.values['memberId'] ?? ''}|${query.values['active'] ?? ''}`}
        initial={{ memberId: query.values['memberId'] ?? '', active: query.values['active'] ?? '' }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <BlockList params={params} page={query.page} />
    </AdminPage>
  );
}
