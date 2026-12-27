import { AlertDialog } from '@astryxdesign/core/AlertDialog';
import { Dialog, DialogHeader } from '@astryxdesign/core/Dialog';
import { HStack } from '@astryxdesign/core/HStack';
import { VStack } from '@astryxdesign/core/VStack';
import { Text } from '@astryxdesign/core/Text';
import { useId, type ReactNode } from 'react';
import { Button } from './Button';

type ModalAction = {
  label: string;
  destructive?: boolean;
  pending?: boolean;
  onAction: () => void;
};

type ModalBase = {
  title: string;
  cancelLabel?: string;
  closeDisabled?: boolean;
  onClose: () => void;
};

type ConfirmModalProps = ModalBase & {
  description?: string;
  action: ModalAction;
  children?: undefined;
  actions?: undefined;
};

type DialogModalProps = ModalBase & {
  description?: ReactNode;
  children?: ReactNode;
  actions?: ReactNode;
  action?: undefined;
};

type ModalProps = ConfirmModalProps | DialogModalProps;

export function Modal({
  title,
  description,
  children,
  actions,
  action,
  cancelLabel = '취소',
  closeDisabled = false,
  onClose,
}: ModalProps) {
  const descriptionId = useId();

  function onOpenChange(open: boolean): void {
    if (!open && !closeDisabled) {
      onClose();
    }
  }

  if (action !== undefined) {
    return (
      <AlertDialog
        isOpen
        onOpenChange={onOpenChange}
        title={title}
        description={typeof description === 'string' ? description : ''}
        cancelLabel={cancelLabel}
        actionLabel={action.label}
        actionVariant={action.destructive === true ? 'destructive' : 'primary'}
        isActionLoading={action.pending === true}
        onAction={action.onAction}
      />
    );
  }
  return (
    <Dialog
      isOpen
      onOpenChange={onOpenChange}
      purpose={closeDisabled ? 'required' : 'form'}
      maxHeight="calc(100dvh - 3rem)"
      aria-describedby={description === undefined ? undefined : descriptionId}
    >
      <VStack gap={4}>
        <DialogHeader
          title={title}
          subtitle={
            description === undefined ? undefined : <Text id={descriptionId}>{description}</Text>
          }
        />
        {children}
        <HStack gap={2} hAlign="end" className="modal-actions">
          <Button variant="secondary" disabled={closeDisabled} onClick={onClose}>
            {cancelLabel}
          </Button>
          {actions}
        </HStack>
      </VStack>
    </Dialog>
  );
}
