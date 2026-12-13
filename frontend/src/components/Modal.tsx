import { useEffect, useRef, type ReactNode } from 'react';
import {
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogRoot,
  AlertDialogTitle,
} from '../../seed-design/ui/alert-dialog';
import { DialogBody, DialogContent, DialogFooter, DialogRoot } from '../../seed-design/ui/dialog';
import { Button } from './Button';

type ModalProps = {
  title: string;
  description?: ReactNode;
  children?: ReactNode;
  actions?: ReactNode;
  cancelLabel?: string;
  closeDisabled?: boolean;
  onClose: () => void;
};

export function Modal({
  title,
  description,
  children,
  actions,
  cancelLabel = '취소',
  closeDisabled = false,
  onClose,
}: ModalProps) {
  const cancelRef = useRef<HTMLButtonElement>(null);
  useEffect(() => cancelRef.current?.focus(), []);
  const rootProps = {
    open: true,
    closeOnInteractOutside: false,
    closeOnEscape: !closeDisabled,
    onOpenChange: (open: boolean) => {
      if (!open && !closeDisabled) {
        onClose();
      }
    },
  };
  const buttons = (
    <>
      <Button
        ref={cancelRef}
        variant="secondary"
        className="flex-1"
        disabled={closeDisabled}
        onClick={onClose}
      >
        {cancelLabel}
      </Button>
      {actions}
    </>
  );

  if (children === undefined) {
    return (
      <AlertDialogRoot {...rootProps}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{title}</AlertDialogTitle>
            {description !== undefined && (
              <AlertDialogDescription>{description}</AlertDialogDescription>
            )}
          </AlertDialogHeader>
          <AlertDialogFooter>{buttons}</AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialogRoot>
    );
  }
  return (
    <DialogRoot {...rootProps}>
      <DialogContent
        title={title}
        {...(description === undefined ? {} : { description })}
        showCloseButton={false}
      >
        <DialogBody>{children}</DialogBody>
        <DialogFooter>{buttons}</DialogFooter>
      </DialogContent>
    </DialogRoot>
  );
}
