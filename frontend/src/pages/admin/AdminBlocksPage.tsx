import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import { useAdminBlocks, useReleaseBlock, type Block } from '../../api/hooks/useAdminBlocks';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { FieldAction } from '../../components/Field';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { Table, Td } from '../../components/Table';
import { formatDate } from '../../lib/date';
import { BLOCK_ACTIVE } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { optionalNonNegativeIntRule, type Rules } from '../../lib/validation';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema<'/api/admin/blocks'> = {
  fields: {
    memberId: { kind: 'nonNegativeInt' },
    active: { kind: 'oneOf', values: ['true', 'false'] },
  },
};

const COLUMNS = [
  '회원 A',
  '회원 B',
  '사유',
  '신고',
  '차단자',
  '차단일',
  '상태',
  '',
  '해제일',
  '해제자',
  '해제 사유',
] as const;

type FilterValues = { memberId: string; active: string };

const FILTER_RULES: Rules<FilterValues> = { memberId: [optionalNonNegativeIntRule] };

function dateOrDash(value: string | null | undefined): string {
  return value == null ? '-' : formatDate(value);
}

function FilterForm({
  initial,
  onSearch,
}: {
  initial: FilterValues;
  onSearch: (values: FilterValues) => void;
}) {
  const form = useForm(initial, FILTER_RULES);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (form.validateForSubmit(event.currentTarget)) {
      onSearch(form.values);
    }
  }

  return (
    <form aria-label="차단 검색" noValidate onSubmit={submit}>
      <PagePanel label="검색 조건">
        <HStack gap={3} align="start" wrap="wrap">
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
          <Select
            label="상태"
            name="active"
            size="medium"
            value={form.values.active}
            onChange={(event) => form.change('active', event.target.value)}
          >
            <option value="">전체</option>
            <option value="true">{BLOCK_ACTIVE.true.label}</option>
            <option value="false">{BLOCK_ACTIVE.false.label}</option>
          </Select>
          <FieldAction>
            <Button type="submit">검색</Button>
          </FieldAction>
        </HStack>
      </PagePanel>
    </form>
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

function BlockRow({ block, onRelease }: { block: Block; onRelease: () => void }) {
  return (
    <TableRow>
      <Td>{block.memberA.name}</Td>
      <Td>{block.memberB.name}</Td>
      <Td wrap>
        <Lines text={block.reason} />
      </Td>
      <Td>
        {block.reportId == null ? (
          '-'
        ) : (
          <Link href={`/admin/reports/${block.reportId}`}>{block.reportId}</Link>
        )}
      </Td>
      <Td>{block.blockedBy.name}</Td>
      <Td>{formatDate(block.createdAt)}</Td>
      <Td>
        <Badge {...(block.active ? BLOCK_ACTIVE.true : BLOCK_ACTIVE.false)} />
      </Td>
      <Td>
        {block.active && (
          <Button variant="outline" size="sm" onClick={onRelease}>
            해제
          </Button>
        )}
      </Td>
      <Td>{dateOrDash(block.releasedAt)}</Td>
      <Td>{block.releasedBy?.name ?? '-'}</Td>
      <Td wrap>
        <Lines text={block.releaseReason ?? '-'} />
      </Td>
    </TableRow>
  );
}

function BlockList({
  params,
  page,
  onPage,
}: {
  params: QueryValues<'/api/admin/blocks'>;
  page: number;
  onPage: (page: number) => void;
}) {
  const blocks = useAdminBlocks(params);
  const [releasing, setReleasing] = useState<Block | null>(null);
  return (
    <>
      <BlockListView blocks={blocks} page={page} onPage={onPage} onRelease={setReleasing} />
      {releasing !== null && <ReleaseModal block={releasing} onClose={() => setReleasing(null)} />}
    </>
  );
}

function BlockListView({
  blocks,
  page,
  onPage,
  onRelease,
}: {
  blocks: ReturnType<typeof useAdminBlocks>;
  page: number;
  onPage: (page: number) => void;
  onRelease: (block: Block) => void;
}) {
  return (
    <QueryArea query={blocks} rows={5}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="조건에 맞는 차단이 없어요." />;
        }
        return (
          <ListBusy busy={blocks.isPlaceholderData}>
            <VStack gap={4}>
              <Table columns={COLUMNS}>
                {data.content.map((block) => (
                  <BlockRow key={block.id} block={block} onRelease={() => onRelease(block)} />
                ))}
              </Table>
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

export function AdminBlocksPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader title="차단 목록" />
      <FilterForm
        key={`${query.values['memberId'] ?? ''}|${query.values['active'] ?? ''}`}
        initial={{ memberId: query.values['memberId'] ?? '', active: query.values['active'] ?? '' }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <BlockList params={params} page={query.page} onPage={changePage} />
    </Page>
  );
}
