import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { useId, useState, type FormEvent } from 'react';
import {
  useAssignGrade,
  useDismissPasswordReset,
  useResetPassword,
  useResumeMember,
  useSuspendMember,
  useUpdateMember,
  useWithdrawMember,
  type AdminMember,
  type AssignGradeRequest,
  type UpdateMemberRequest,
} from '../../api/hooks/useAdminMembers';
import { useCodes } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { PhoneField } from '../../components/PhoneField';
import { ReasonModal } from '../../components/ReasonModal';
import { Select } from '../../components/Select';
import { Textarea } from '../../components/Textarea';
import { useToast } from '../../components/Toast';
import { Modal } from '../../components/Modal';
import { isRetryable } from '../../api/queryClient';
import { showsInForm } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { GRADE } from '../../lib/labels';
import { useForm, type Form } from '../../lib/useForm';
import {
  lockedUntilRule,
  nameRule,
  phoneRule,
  reasonRule,
  required,
  type Rule,
  type Rules,
} from '../../lib/validation';

type ModalProps = { member: AdminMember; onClose: () => void };

function formHandlers<T extends object>(
  form: Form<T>,
  element: HTMLFormElement,
  onClose: () => void,
) {
  return {
    onSuccess: onClose,
    onError: (error: unknown) => {
      if (showsInForm(error)) {
        form.showError(error, element);
        return;
      }
      if (!isRetryable(error)) {
        onClose();
      }
    },
  };
}

const STATUS_TEXT = {
  suspend: { title: '회원을 정지할까요?', label: '정지 사유', confirm: '정지', destructive: true },
  resume: { title: '정지를 해제할까요?', label: '해제 사유', confirm: '해제', destructive: false },
  withdraw: {
    title: '회원을 탈퇴 처리할까요?',
    description: '탈퇴 처리하면 이메일, 이름, 연락처를 지워요. 되돌릴 수 없어요.',
    label: '탈퇴 처리 사유',
    confirm: '탈퇴 처리',
    destructive: true,
  },
} as const;

type StatusText = {
  title: string;
  description?: string;
  label: string;
  confirm: string;
  destructive: boolean;
};
type StatusMutation = ReturnType<typeof useSuspendMember>;

function StatusReasonModal({
  text,
  mutation,
  onClose,
}: {
  text: StatusText;
  mutation: StatusMutation;
  onClose: () => void;
}) {
  return (
    <ReasonModal
      title={text.title}
      {...(text.description === undefined ? {} : { description: text.description })}
      label={text.label}
      mode="required"
      confirmLabel={text.confirm}
      pending={mutation.isPending}
      destructive={text.destructive}
      onConfirm={(reason, options) => mutation.mutate(reason, options)}
      onClose={onClose}
    />
  );
}

export function SuspendModal({ member, onClose }: ModalProps) {
  const suspend = useSuspendMember(member.id);
  return <StatusReasonModal text={STATUS_TEXT.suspend} mutation={suspend} onClose={onClose} />;
}

export function ResumeModal({ member, onClose }: ModalProps) {
  const resume = useResumeMember(member.id);
  return <StatusReasonModal text={STATUS_TEXT.resume} mutation={resume} onClose={onClose} />;
}

export function WithdrawModal({ member, onClose }: ModalProps) {
  const withdraw = useWithdrawMember(member.id);
  const count = member.activity?.unpaidSettlementAsWorkerCount ?? 0;
  const amount = formatWon(member.activity?.unpaidSettlementAsWorkerAmount ?? 0);
  const { description } = STATUS_TEXT.withdraw;
  const text = {
    ...STATUS_TEXT.withdraw,
    description:
      count === 0
        ? description
        : `${description} 받지 못한 일당이 ${count}건, ${amount} 있어요. 탈퇴하면 구인자가 연락할 수 없어요.`,
  };
  return <StatusReasonModal text={text} mutation={withdraw} onClose={onClose} />;
}

export function DismissResetModal({ member, onClose }: ModalProps) {
  const dismiss = useDismissPasswordReset(member.id);
  return (
    <ReasonModal
      title="재설정 요청을 무시할까요?"
      description="무시하면 요청 표시가 사라져요. 회원이 다시 요청할 수 있어요."
      label="무시 사유"
      mode="required"
      confirmLabel="무시"
      pending={dismiss.isPending}
      destructive={false}
      onConfirm={(reason, options) => dismiss.mutate(reason, options)}
      onClose={onClose}
    />
  );
}

type EditValues = { name: string; phone: string; regionCode: string; reason: string };

const optionalPhone: Rule<string> = (value) => (value === '' ? null : phoneRule(value));

const EDIT_RULES: Rules<EditValues> = {
  name: [nameRule],
  phone: [optionalPhone],
  reason: [reasonRule],
};

function editValuesOf(member: AdminMember): EditValues {
  return {
    name: member.name ?? '',
    phone: member.phone ?? '',
    regionCode: member.regionCode ?? '',
    reason: '',
  };
}

function editRequest(values: EditValues, initial: EditValues): UpdateMemberRequest {
  const body: UpdateMemberRequest = { reason: values.reason };
  if (values.name !== initial.name) {
    body.name = values.name;
  }
  if (values.phone !== initial.phone) {
    body.phone = values.phone === '' ? null : values.phone;
  }
  if (values.regionCode !== initial.regionCode) {
    body.regionCode = values.regionCode === '' ? null : values.regionCode;
  }
  return body;
}

export function EditMemberModal({ member, onClose }: ModalProps) {
  const formId = useId();
  const [initial] = useState(() => editValuesOf(member));
  const form = useForm(initial, EDIT_RULES);
  const update = useUpdateMember(member.id);
  const regions = useCodes('REGION');
  const inactiveRegion =
    initial.regionCode !== '' &&
    regions.data !== undefined &&
    !regions.data.some((region) => region.code === initial.regionCode)
      ? { code: initial.regionCode, label: member.regionName ?? initial.regionCode }
      : null;

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    update.mutate(editRequest(form.values, initial), formHandlers(form, element, onClose));
  }

  return (
    <Modal
      title="회원 정보 수정"
      cancelLabel="닫기"
      closeDisabled={update.isPending}
      onClose={onClose}
      actions={
        <Button pending={update.isPending} type="submit" form={formId} disabled={update.isPending}>
          저장
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <Input
            label="이름"
            mark="required"
            name="name"
            value={form.values.name}
            disabled={update.isPending}
            onChange={(event) => form.change('name', event.target.value)}
            onBlur={() => form.blur('name')}
            error={form.errors.name}
          />
          <PhoneField
            label="연락처"
            name="phone"
            value={form.values.phone}
            disabled={update.isPending}
            onValueChange={(phone) => form.change('phone', phone)}
            onBlur={() => form.blur('phone')}
            error={form.errors.phone}
          />
          <VStack gap={4}>
            <Select
              label="지역"
              name="regionCode"
              value={form.values.regionCode}
              disabled={update.isPending}
              onChange={(event) => form.change('regionCode', event.target.value)}
              error={form.errors.regionCode}
            >
              <option value="">선택하지 않음</option>
              {regions.data?.map((region) => (
                <option key={region.code} value={region.code}>
                  {region.codeName}
                </option>
              ))}
              {inactiveRegion !== null && (
                <option value={inactiveRegion.code}>{inactiveRegion.label}</option>
              )}
            </Select>
            {regions.isLoadingError && (
              <AreaError error={regions.error} onRetry={() => void regions.refetch()} />
            )}
          </VStack>
          <Textarea
            label="수정 사유"
            mark="required"
            name="reason"
            value={form.values.reason}
            disabled={update.isPending}
            onChange={(event) => form.change('reason', event.target.value)}
            onBlur={() => form.blur('reason')}
            error={form.errors.reason}
          />
        </VStack>
      </form>
    </Modal>
  );
}

const GRADE_INITIAL: AssignGradeRequest = { gradeCode: '', lockedUntil: '', reason: '' };

const GRADE_RULES: Rules<AssignGradeRequest> = {
  gradeCode: [required],
  lockedUntil: [required, lockedUntilRule],
  reason: [reasonRule],
};

export function GradeModal({ member, onClose }: ModalProps) {
  const formId = useId();
  const form = useForm(GRADE_INITIAL, GRADE_RULES);
  const assign = useAssignGrade(member.id);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    assign.mutate(form.values, formHandlers(form, element, onClose));
  }

  return (
    <Modal
      title="등급을 지정할까요?"
      cancelLabel="닫기"
      closeDisabled={assign.isPending}
      onClose={onClose}
      actions={
        <Button pending={assign.isPending} type="submit" form={formId} disabled={assign.isPending}>
          지정
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <Select
            label="등급"
            name="gradeCode"
            value={form.values.gradeCode}
            disabled={assign.isPending}
            onChange={(event) => form.change('gradeCode', event.target.value)}
            onBlur={() => form.blur('gradeCode')}
            error={form.errors.gradeCode}
          >
            <option value="">선택하세요</option>
            {Object.entries(GRADE).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Input
            label="만료일"
            name="lockedUntil"
            type="date"
            value={form.values.lockedUntil}
            disabled={assign.isPending}
            onChange={(event) => form.change('lockedUntil', event.target.value)}
            onBlur={() => form.blur('lockedUntil')}
            error={form.errors.lockedUntil}
          />
          <Textarea
            label="지정 사유"
            name="reason"
            value={form.values.reason}
            disabled={assign.isPending}
            onChange={(event) => form.change('reason', event.target.value)}
            onBlur={() => form.blur('reason')}
            error={form.errors.reason}
          />
        </VStack>
      </form>
    </Modal>
  );
}

const TEMPORARY_NOTICE =
  '창을 닫으면 다시 볼 수 없어요. 회원에게 전달하고 로그인한 뒤 바꾸라고 알려 주세요.';
const COPY_FAILED = '복사하지 못했어요. 임시 비밀번호를 직접 선택해 복사해 주세요.';

export function ResetPasswordModal({ member, onClose }: ModalProps) {
  const toast = useToast();
  const [temporaryPassword, setTemporaryPassword] = useState<string | null>(null);
  const reset = useResetPassword(member.id, setTemporaryPassword);

  if (temporaryPassword !== null) {
    const copy = async () => {
      try {
        await navigator.clipboard.writeText(temporaryPassword);
      } catch {
        toast.show(COPY_FAILED, 'error');
      }
    };
    return (
      <Modal
        title="임시 비밀번호를 발급했어요"
        description={TEMPORARY_NOTICE}
        cancelLabel="닫기"
        onClose={onClose}
        actions={<Button onClick={() => void copy()}>복사</Button>}
      >
        <Text as="p" type="code">
          {temporaryPassword}
        </Text>
      </Modal>
    );
  }

  return (
    <ReasonModal
      title="임시 비밀번호를 발급할까요?"
      label="발급 사유"
      mode="required"
      confirmLabel="발급"
      pending={reset.isPending}
      destructive={false}
      onConfirm={(reason, options) => reset.mutate(reason, { onError: options.onError })}
      onClose={onClose}
    />
  );
}
