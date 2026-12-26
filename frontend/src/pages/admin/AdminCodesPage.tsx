import { HStack, VStack } from '@astryxdesign/core/Layout';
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
import { AdminPage } from '../../components/AdminPage';
import { Card } from '../../components/Card';
import { Chips } from '../../components/Chips';
import { DataTable } from '../../components/DataTable';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { EmptyState } from '../../components/EmptyState';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { StatusTag } from '../../components/StatusTag';
import { Select } from '../../components/Select';
import { showsInForm } from '../../lib/errors';
import type { BadgeLabel } from '../../lib/labels';
import { parseListQuery, type UrlSchema } from '../../lib/listParams';
import { useForm, type Form } from '../../lib/useForm';
import { codeNameRule, codeRule, sortOrderRule, type Rules } from '../../lib/validation';
import { CODE_GROUPS, isEditableGroup } from './codeGroups';

const DEFAULT_GROUP: CodeGroup = 'REGION';
const SCHEMA: UrlSchema = {
  fields: { group: { kind: 'oneOf', values: Object.keys(CODE_GROUPS) } },
};

const GROUP_OPTIONS: readonly { value: CodeGroup; label: string }[] = [
  { value: 'REGION', label: CODE_GROUPS.REGION },
  { value: 'CROP', label: CODE_GROUPS.CROP },
  { value: 'WORK_TYPE', label: CODE_GROUPS.WORK_TYPE },
  { value: 'REPORT_REASON', label: CODE_GROUPS.REPORT_REASON },
];

const USE_YN = {
  Y: { label: '사용', tone: 'success' },
  N: { label: '사용 안 함', tone: 'neutral' },
} as const satisfies Record<UseYn, BadgeLabel>;
const READ_ONLY_COLUMNS = [
  '코드',
  '코드 이름',
  { label: '정렬 순서', kind: 'number' },
  '사용',
] as const;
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

function CreateForm({ group }: { group: CodeGroup }) {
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
        <fieldset className="admin-fields" aria-label="새 코드">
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
        </fieldset>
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

function EditForm({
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
            <option value="Y">{USE_YN.Y.label}</option>
            <option value="N">{USE_YN.N.label}</option>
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
            <Button variant="secondary" size="sm" disabled={update.isPending} onClick={onClose}>
              닫기
            </Button>
          </FieldAction>
        </HStack>
      </VStack>
    </form>
  );
}

function CodeTable({ group, codes }: { group: CodeGroup; codes: readonly AdminCode[] }) {
  const [editing, setEditing] = useState<readonly string[]>([]);
  const editable = isEditableGroup(group);
  return (
    <DataTable
      caption={`${CODE_GROUPS[group]} 코드`}
      columns={editable ? EDITABLE_COLUMNS : READ_ONLY_COLUMNS}
      rows={codes.map((item) => {
        if (editing.includes(item.code)) {
          const close = () => setEditing((open) => open.filter((code) => code !== item.code));
          return {
            key: item.code,
            cells: [item.code],
            rest: <EditForm group={group} item={item} onClose={close} />,
          };
        }
        const cells = [
          item.code,
          item.codeName,
          item.sortOrder,
          <StatusTag {...USE_YN[item.useYn]} />,
        ];
        return {
          key: item.code,
          cells: editable
            ? [
                ...cells,
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => setEditing((open) => [...open, item.code])}
                >
                  수정
                </Button>,
              ]
            : cells,
        };
      })}
    />
  );
}

function CodeList({ group }: { group: CodeGroup }) {
  const codes = useAdminCodes(group);
  return (
    <QueryArea query={codes} rows={5}>
      {(data) => (
        <>
          {data.length === 0 ? (
            <EmptyState message="등록된 코드가 없어요." />
          ) : (
            <CodeTable group={group} codes={data} />
          )}
          {isEditableGroup(group) && (
            <Card label="코드 추가">
              <CreateForm group={group} />
            </Card>
          )}
        </>
      )}
    </QueryArea>
  );
}

export function AdminCodesPage() {
  const [search, setSearch] = useSearchParams();
  const group = groupOf(search);

  return (
    <AdminPage title="공통코드">
      <Chips
        label="그룹"
        options={GROUP_OPTIONS}
        value={group}
        onChange={(next) => setSearch({ group: next })}
      />
      {!isEditableGroup(group) && <p className="sub">신고 사유는 바꿀 수 없어요.</p>}
      <CodeList key={group} group={group} />
    </AdminPage>
  );
}
