import { useState } from 'react';
import {
  isAwaitingPoster,
  useCancelApplication,
  useCancelRemaining,
} from '../api/hooks/useApplications';
import { todayKst } from '../lib/date';
import { Modal } from './Modal';

const REMAINING_NOTICE =
  '구인자가 지난 근무를 아직 처리하지 않아 지원 전체는 취소할 수 없어요. 오늘부터 남은 근무만 취소할 수 있어요. 취소한 날은 되돌릴 수 없어요.';

function CancelRemainingModal({
  applicationId,
  onClose,
}: {
  applicationId: number;
  onClose: () => void;
}) {
  const cancel = useCancelRemaining();
  return (
    <Modal
      title="남은 날만 취소할까요?"
      description={REMAINING_NOTICE}
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      action={{
        label: '남은 날 취소',
        destructive: true,
        pending: cancel.isPending,
        onAction: () => cancel.mutate(applicationId, { onSettled: onClose }),
      }}
    />
  );
}

export function CancelApplicationModal({
  applicationId,
  workDates,
  description,
  onClose,
}: {
  applicationId: number;
  workDates: readonly string[];
  description: string;
  onClose: () => void;
}) {
  const [blocked, setBlocked] = useState(false);
  const canCancelRemaining = (error: unknown) =>
    isAwaitingPoster(error) && workDates.some((date) => date >= todayKst());
  const cancel = useCancelApplication('action', canCancelRemaining);
  if (blocked) {
    return <CancelRemainingModal applicationId={applicationId} onClose={onClose} />;
  }
  return (
    <Modal
      title="지원을 취소할까요?"
      description={description}
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      action={{
        label: '지원 취소',
        destructive: true,
        pending: cancel.isPending,
        onAction: () =>
          cancel.mutate(
            { applicationId },
            {
              onSuccess: onClose,
              onError: (error) => (canCancelRemaining(error) ? setBlocked(true) : onClose()),
            },
          ),
      }}
    />
  );
}
