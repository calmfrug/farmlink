import { useEffect, useId, type ReactNode } from 'react';
import { Button } from '../../Button';
import { TRANSITION } from '../../styles';

type GlassModalProps = {
  title: string;
  description?: string;
  children?: ReactNode;
  actions?: ReactNode;
  cancelLabel?: string;
  closeDisabled?: boolean;
  onClose: () => void;
};

export function GlassModal({
  title,
  description,
  children,
  actions,
  cancelLabel = '취소',
  closeDisabled = false,
  onClose,
}: GlassModalProps) {
  const titleId = useId();
  const descriptionId = useId();

  useEffect(() => {
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === 'Escape' && !closeDisabled) {
        onClose();
      }
    }
    document.addEventListener('keydown', closeOnEscape);
    return () => document.removeEventListener('keydown', closeOnEscape);
  }, [onClose, closeDisabled]);

  return (
    <div className={`fixed inset-0 z-40 bg-black/30 ${TRANSITION}`}>
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={description === undefined ? undefined : descriptionId}
        className="glass-strong mx-auto mt-24 max-w-md rounded-3xl p-6 text-text"
      >
        <h2 id={titleId} className="text-xl font-bold tracking-tight">
          {title}
        </h2>
        {description !== undefined && (
          <p id={descriptionId} className="mt-2 text-base text-text-sub">
            {description}
          </p>
        )}
        {children}
        <div className="mt-6 flex gap-2">
          <Button
            variant="secondary"
            className="flex-1"
            autoFocus
            disabled={closeDisabled}
            onClick={onClose}
          >
            {cancelLabel}
          </Button>
          {actions}
        </div>
      </div>
    </div>
  );
}
