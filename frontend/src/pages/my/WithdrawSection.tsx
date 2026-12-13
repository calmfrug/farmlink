import { useId, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '../../api/client';
import { useWithdraw, type WithdrawRequest } from '../../api/hooks/useMe';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { LINK } from '../../components/styles';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { errorView } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { required, type Rules } from '../../lib/validation';

const TITLE = '탈퇴할까요?';
const NOTICE =
  '탈퇴하면 이메일, 이름, 연락처를 지우고 되돌릴 수 없습니다. 지원, 정산, 평가 이력은 남습니다.';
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
      <GlassModal title={TITLE} description={blocked} cancelLabel="닫기" onClose={onClose}>
        <ul className="mt-4 flex flex-col gap-2">
          {CLEANUP_LINKS.map((link) => (
            <li key={link.to}>
              <Link to={link.to} className={LINK}>
                {link.label}
              </Link>
            </li>
          ))}
        </ul>
      </GlassModal>
    );
  }

  return (
    <GlassModal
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
          className="flex-1"
          disabled={withdraw.isPending}
        >
          탈퇴하기
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit} className="mt-4 flex flex-col gap-4">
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
      </form>
    </GlassModal>
  );
}

export function WithdrawSection() {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button variant="danger" onClick={() => setOpen(true)}>
        탈퇴
      </Button>
      {open && <WithdrawModal onClose={() => setOpen(false)} />}
    </>
  );
}
