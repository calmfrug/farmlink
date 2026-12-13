/**
 * @file ui:dialog
 * @requires @seed-design/react@^3.0.0
 **/

import IconXmarkLine from '@karrotmarket/react-monochrome-icon/IconXmarkLine';
import { Dialog, Icon } from '@seed-design/react';
import { forwardRef } from 'react';
import { ActionButton, type ActionButtonProps } from './action-button';
import type * as React from 'react';

export interface DialogRootProps extends Dialog.RootProps {
  /**
   * @default false
   */
  closeOnInteractOutside?: Dialog.RootProps['closeOnInteractOutside'];
}

/**
 * @see https://seed-design.io/react/components/dialog
 */
export const DialogRoot = (props: DialogRootProps) => {
  return <Dialog.Root closeOnInteractOutside={false} {...props} />;
};
DialogRoot.displayName = 'DialogRoot';

export type DialogTriggerProps = Dialog.TriggerProps;

export const DialogTrigger = Dialog.Trigger;

export interface DialogContentProps extends Omit<Dialog.ContentProps, 'title' | 'asChild'> {
  title?: React.ReactNode;

  description?: React.ReactNode;

  /**
   * @default true
   */
  showCloseButton?: boolean;
}

export const DialogContent = forwardRef<HTMLDivElement, DialogContentProps>(
  ({ children, title, description, showCloseButton = true, ...otherProps }, ref) => {
    const shouldRenderHeader = title || description || showCloseButton;

    return (
      <Dialog.Positioner>
        <Dialog.Backdrop />
        <Dialog.Content ref={ref} {...otherProps}>
          {shouldRenderHeader && (
            <Dialog.Header>
              {title && <Dialog.Title>{title}</Dialog.Title>}
              {description && <Dialog.Description>{description}</Dialog.Description>}
              {showCloseButton && (
                <Dialog.CloseButton aria-label="닫기">
                  <Icon svg={<IconXmarkLine />} />
                </Dialog.CloseButton>
              )}
            </Dialog.Header>
          )}
          {children}
        </Dialog.Content>
      </Dialog.Positioner>
    );
  },
);

DialogContent.displayName = 'DialogContent';

export type DialogBodyProps = Dialog.BodyProps;

export const DialogBody = Dialog.Body;

export type DialogFooterProps = Dialog.FooterProps;

export const DialogFooter = Dialog.Footer;

export type DialogActionProps = Omit<Dialog.ActionProps, 'color'> & ActionButtonProps;

export const DialogAction = forwardRef<HTMLButtonElement, DialogActionProps>((props, ref) => {
  return (
    <Dialog.Action asChild>
      <ActionButton {...props} ref={ref} />
    </Dialog.Action>
  );
});

DialogAction.displayName = 'DialogAction';

/**
 * This file is a snippet from SEED Design, helping you get started quickly with @seed-design/* packages.
 * You can extend this snippet however you want.
 */
