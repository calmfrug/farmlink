import { useId, type FormEvent } from 'react';
import { useCheckIn, type ScheduleView } from '../../api/hooks/useMyApplications';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { showsInForm } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { checkinCodeRule } from '../../lib/validation';

type Values = { code: string };

export function CheckInModal({
  applicationId,
  schedule,
  onClose,
}: {
  applicationId: number;
  schedule: ScheduleView;
  onClose: () => void;
}) {
  const formId = useId();
  const checkIn = useCheckIn(applicationId);
  const form = useForm<Values>({ code: '' }, { code: [checkinCodeRule] });

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (!form.validateForSubmit(element)) {
      return;
    }
    checkIn.mutate(
      { scheduleId: schedule.id, code: form.values.code },
      {
        onSuccess: onClose,
        onError: (error) => {
          if (showsInForm(error)) {
            form.showError(error, element);
            return;
          }
          onClose();
        },
      },
    );
  }

  return (
    <GlassModal
      title="출근을 신고할까요?"
      description="구인자에게 받은 현장 확인 코드가 있으면 넣어 주세요. 코드 없이도 신고할 수 있습니다."
      cancelLabel="닫기"
      closeDisabled={checkIn.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={checkIn.isPending}
          type="submit"
          form={formId}
          className="flex-1"
          disabled={checkIn.isPending}
        >
          출근 신고
        </Button>
      }
    >
      <form id={formId} noValidate onSubmit={submit} className="mt-4 flex flex-col gap-4">
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        {schedule.codeInputAvailable ? (
          <Input
            label="현장 확인 코드 (선택)"
            name="code"
            inputMode="numeric"
            autoComplete="off"
            value={form.values.code}
            disabled={checkIn.isPending}
            onChange={(event) => form.change('code', event.target.value)}
            onBlur={() => form.blur('code')}
            error={form.errors.code}
          />
        ) : (
          <p className="text-text-sub">코드 입력 횟수를 넘어 코드 없이 신고합니다.</p>
        )}
      </form>
    </GlassModal>
  );
}
