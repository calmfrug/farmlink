import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { ApiError } from '../../api/client';
import {
  useAdminCodes,
  useCreateCode,
  useUpdateCode,
  type AdminCode,
  type UpdateCodeRequest,
  type UseYn,
} from '../../api/hooks/useAdminCodes';
import type { CodeGroup } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { EmptyState } from '../../components/EmptyState';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Segmented } from '../../components/Segmented';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { showsInForm } from '../../lib/errors';
import { parseListQuery, type ListSchema } from '../../lib/listParams';
import { useForm, type Form } from '../../lib/useForm';
import { codeNameRule, codeRule, sortOrderRule, type Rules } from '../../lib/validation';
import { CODE_GROUPS, isEditableGroup } from './codeGroups';

const DEFAULT_GROUP: CodeGroup = 'REGION';
const SCHEMA: ListSchema = {
  fields: { group: { kind: 'oneOf', values: Object.keys(CODE_GROUPS) } },
};

const GROUP_OPTIONS: readonly { value: CodeGroup; label: string }[] = [
  { value: 'REGION', label: CODE_GROUPS.REGION },
  { value: 'CROP', label: CODE_GROUPS.CROP },
  { value: 'WORK_TYPE', label: CODE_GROUPS.WORK_TYPE },
  { value: 'REPORT_REASON', label: CODE_GROUPS.REPORT_REASON },
];

const USE_YN: Readonly<Record<UseYn, string>> = { Y: '사용', N: '사용 안 함' };
const READ_ONLY_COLUMNS = ['코드', '코드 이름', '정렬 순서', '사용'] as const;
const EDITABLE_COLUMNS = [...READ_ONLY_COLUMNS, '처리'] as const;

type CreateValues = { code: string; codeName: string; sortOrder: string };
type EditValues = { codeName: string; sortOrder: string; useYn: UseYn };

const CREATE_RULES: Rules<CreateValues> = {
  code: [codeRule],
  codeName: [codeNameRule],
  sortOrder: [sortOrderRule],
};
const EDIT_RULES: Rules<EditValues> = {
  codeName: [codeNameRule],
  sortOrder: [sortOrderRule],
};

function groupOf(search: URLSearchParams): CodeGroup {
  const group = parseListQuery(search, SCHEMA).values['group'];
  switch (group) {
    case 'CROP':
    case 'WORK_TYPE':
    case 'REPORT_REASON':
      return group;
    default:
      return DEFAULT_GROUP;
  }
}

function handleFailure<T extends object>(
  form: Form<T>,
  element: HTMLFormElement,
  onClose?: (error: unknown) => void,
) {
  return (error: unknown) => {
    if (showsInForm(error)) {
      form.showError(error, element);
      return;
    }
    onClose?.(error);
  };
}

function closeOnStale(onClose: () => void) {
  return (error: unknown) => {
    if (error instanceof ApiError && (error.status === 404 || error.status === 409)) {
      onClose();
    }
  };
}

function CreateRow({ group }: { group: CodeGroup }) {
  const create = useCreateCode(group);
  const form = useForm<CreateValues>({ code: '', codeName: '', sortOrder: '' }, CREATE_RULES);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    create.mutate(
      {
        code: form.values.code,
        codeName: form.values.codeName,
        sortOrder: Number(form.values.sortOrder),
      },
      { onSuccess: form.reset, onError: handleFailure(form, element) },
    );
  }

  return (
    <form aria-label="코드 추가" noValidate onSubmit={submit}>
      <VStack gap={2}>
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <HStack gap={3} align="start" wrap="wrap">
          <Input
            label="코드"
            name="code"
            size="medium"
            value={form.values.code}
            disabled={create.isPending}
            onChange={(event) => form.change('code', event.target.value)}
            onBlur={() => form.blur('code')}
            error={form.errors.code}
          />
          <Input
            label="코드 이름"
            name="codeName"
            size="medium"
            value={form.values.codeName}
            disabled={create.isPending}
            onChange={(event) => form.change('codeName', event.target.value)}
            onBlur={() => form.blur('codeName')}
            error={form.errors.codeName}
          />
          <Input
            label="정렬 순서"
            name="sortOrder"
            inputMode="numeric"
            size="medium"
            value={form.values.sortOrder}
            disabled={create.isPending}
            onChange={(event) => form.change('sortOrder', event.target.value)}
            onBlur={() => form.blur('sortOrder')}
            error={form.errors.sortOrder}
          />
          <FieldAction>
            <Button pending={create.isPending} type="submit" disabled={create.isPending}>
              추가
            </Button>
          </FieldAction>
        </HStack>
      </VStack>
    </form>
  );
}

function changesOf(values: EditValues, item: AdminCode): UpdateCodeRequest {
  const changes: UpdateCodeRequest = {};
  if (values.codeName !== item.codeName) {
    changes.codeName = values.codeName;
  }
  if (Number(values.sortOrder) !== item.sortOrder) {
    changes.sortOrder = Number(values.sortOrder);
  }
  if (values.useYn !== item.useYn) {
    changes.useYn = values.useYn;
  }
  return changes;
}

function EditRow({
  group,
  item,
  onClose,
}: {
  group: CodeGroup;
  item: AdminCode;
  onClose: () => void;
}) {
  const update = useUpdateCode(group);
  const form = useForm<EditValues>(
    { codeName: item.codeName, sortOrder: String(item.sortOrder), useYn: item.useYn },
    EDIT_RULES,
  );

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    const changes = changesOf(form.values, item);
    if (Object.keys(changes).length === 0) {
      onClose();
      return;
    }
    update.mutate(
      { code: item.code, changes },
      { onSuccess: onClose, onError: handleFailure(form, element, closeOnStale(onClose)) },
    );
  }

  return (
    <TableRow>
      <Td>{item.code}</Td>
      <Td colSpan={EDITABLE_COLUMNS.length - 1}>
        <form aria-label={`${item.code} 수정`} noValidate onSubmit={submit}>
          <VStack gap={2}>
            {form.formError !== null && <FormErrorBox message={form.formError} />}
            <HStack gap={3} align="start" wrap="wrap">
              <Input
                label="코드 이름"
                name="codeName"
                size="medium"
                value={form.values.codeName}
                disabled={update.isPending}
                onChange={(event) => form.change('codeName', event.target.value)}
                onBlur={() => form.blur('codeName')}
                error={form.errors.codeName}
              />
              <Input
                label="정렬 순서"
                name="sortOrder"
                inputMode="numeric"
                size="medium"
                value={form.values.sortOrder}
                disabled={update.isPending}
                onChange={(event) => form.change('sortOrder', event.target.value)}
                onBlur={() => form.blur('sortOrder')}
                error={form.errors.sortOrder}
              />
              <Select
                label="사용 여부"
                name="useYn"
                size="medium"
                value={form.values.useYn}
                disabled={update.isPending}
                onChange={(event) => form.change('useYn', event.target.value === 'N' ? 'N' : 'Y')}
              >
                <option value="Y">{USE_YN.Y}</option>
                <option value="N">{USE_YN.N}</option>
              </Select>
              <FieldAction>
                <Button
                  pending={update.isPending}
                  type="submit"
                  variant="secondary"
                  size="sm"
                  disabled={update.isPending}
                >
                  저장
                </Button>
                <Button variant="outline" size="sm" disabled={update.isPending} onClick={onClose}>
                  닫기
                </Button>
              </FieldAction>
            </HStack>
          </VStack>
        </form>
      </Td>
    </TableRow>
  );
}

function CodeRow({
  group,
  item,
  editable,
}: {
  group: CodeGroup;
  item: AdminCode;
  editable: boolean;
}) {
  const [editing, setEditing] = useState(false);
  if (editing) {
    return <EditRow group={group} item={item} onClose={() => setEditing(false)} />;
  }
  return (
    <TableRow>
      <Td>{item.code}</Td>
      <Td>{item.codeName}</Td>
      <Td>{item.sortOrder}</Td>
      <Td>{USE_YN[item.useYn]}</Td>
      {editable && (
        <Td>
          <Button variant="outline" size="sm" onClick={() => setEditing(true)}>
            수정
          </Button>
        </Td>
      )}
    </TableRow>
  );
}

function CodeList({ group }: { group: CodeGroup }) {
  const codes = useAdminCodes(group);
  const editable = isEditableGroup(group);
  if (codes.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (codes.isError && codes.data === undefined) {
    return <AreaError error={codes.error} onRetry={() => void codes.refetch()} />;
  }
  return (
    <VStack gap={4}>
      {codes.data.length === 0 ? (
        <EmptyState message="등록된 코드가 없어요." />
      ) : (
        <Table columns={editable ? EDITABLE_COLUMNS : READ_ONLY_COLUMNS}>
          {codes.data.map((item) => (
            <CodeRow key={item.code} group={group} item={item} editable={editable} />
          ))}
        </Table>
      )}
      {editable && <CreateRow key={group} group={group} />}
    </VStack>
  );
}

export function AdminCodesPage() {
  const [search, setSearch] = useSearchParams();
  const group = groupOf(search);

  return (
    <Page>
      <PageHeader title="공통코드" />
      <Segmented
        label="그룹"
        options={GROUP_OPTIONS}
        value={group}
        onChange={(next) => setSearch({ group: next })}
      />
      <CodeList key={group} group={group} />
    </Page>
  );
}
