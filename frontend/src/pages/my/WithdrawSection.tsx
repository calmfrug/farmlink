import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { useId, useState, type FormEvent } from 'react';
import { ApiError } from '../../api/client';
import { useWithdraw, type WithdrawRequest } from '../../api/hooks/useMe';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Modal } from '../../components/Modal';
import { errorView } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { required, type Rules } from '../../lib/validation';

const TITLE = '탈퇴할까요?';
const NOTICE =
  '탈퇴하면 이메일, 이름, 연락처를 지워요. 되돌릴 수 없어요. 지원, 정산, 평가 이력은 남아요. 받지 못한 일당이 있으면 먼저 받아 두세요. 탈퇴하면 정산을 볼 수 없고 구인자가 연락할 수 없어요.';
const RULES: Rules<WithdrawRequest> = { password: [required] };
const CLEANUP_LINKS = [
  { to: '/my/jobs', label: '내 공고' },
  { to: '/my/applications', label: '내 지원' },
  { to: '/my/settlements', label: '정산' },
] as const;

function WithdrawModal({ onClose }: { onClose: () => void }) {
  const formId = useId();
  const withdraw = useWithdraw();
  const form = useForm<WithdrawRequest>({ password: '' }, RULES);
  const [blocked, setBlocked] = useState<string | null>(null);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    withdraw.mutate(form.values, {
      onError: (error) => {
        if (error instanceof ApiError && error.code === 'WITHDRAW_BLOCKED') {
          setBlocked(errorView(error, 'form').message);
          return;
        }
        form.showError(error, element);
      },
    });
  }

  if (blocked !== null) {
    return (
      <Modal title={TITLE} description={blocked} cancelLabel="닫기" onClose={onClose}>
        <VStack gap={2} hAlign="start">
          {CLEANUP_LINKS.map((link) => (
            <Link key={link.to} href={link.to}>
              {link.label}
            </Link>
          ))}
        </VStack>
      </Modal>
    );
  }

  return (
    <Modal
      title={TITLE}
      description={NOTICE}
      closeDisabled={withdraw.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={withdraw.isPending}
          type="submit"
          form={formId}
          variant="danger"
          disabled={withdraw.isPending}
        >
          탈퇴하기
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit}>
        <VStack gap={4}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <Input
            label="비밀번호"
            name="password"
            type="password"
            autoComplete="current-password"
            value={form.values.password}
            onChange={(event) => form.change('password', event.target.value)}
            onBlur={() => form.blur('password')}
            error={form.errors.password}
          />
        </VStack>
      </form>
    </Modal>
  );
}

export function WithdrawSection() {
  const [open, setOpen] = useState(false);
  return (
    <>
      <HStack justify="end">
        <Button variant="danger" onClick={() => setOpen(true)}>
          탈퇴
        </Button>
      </HStack>
      {open && <WithdrawModal onClose={() => setOpen(false)} />}
    </>
  );
}
