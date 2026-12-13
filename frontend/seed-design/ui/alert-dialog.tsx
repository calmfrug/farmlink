/**
 * @file ui:alert-dialog
 * @requires @seed-design/react@^3.0.0
 **/

import { AlertDialog } from '@seed-design/react';
import { forwardRef } from 'react';
import { ActionButton, type ActionButtonProps } from './action-button';

export type AlertDialogRootProps = AlertDialog.RootProps;

/**
 * @see https://seed-design.io/react/components/alert-dialog
 */
export const AlertDialogRoot = AlertDialog.Root;

export type AlertDialogContentProps = AlertDialog.ContentProps;

export const AlertDialogContent = forwardRef<HTMLDivElement, AlertDialogContentProps>(
  ({ children, ...otherProps }, ref) => {
    return (
      <AlertDialog.Positioner>
        <AlertDialog.Backdrop />
        <AlertDialog.Content ref={ref} {...otherProps}>
          {children}
        </AlertDialog.Content>
      </AlertDialog.Positioner>
    );
  },
);

export type AlertDialogTriggerProps = AlertDialog.TriggerProps;

export const AlertDialogTrigger = AlertDialog.Trigger;

export type AlertDialogHeaderProps = AlertDialog.HeaderProps;

export const AlertDialogHeader = AlertDialog.Header;

export type AlertDialogTitleProps = AlertDialog.TitleProps;

export const AlertDialogTitle = AlertDialog.Title;

export type AlertDialogDescriptionProps = AlertDialog.DescriptionProps;

export const AlertDialogDescription = AlertDialog.Description;

export type AlertDialogFooterProps = AlertDialog.FooterProps;

export const AlertDialogFooter = AlertDialog.Footer;

export type AlertDialogActionProps = Omit<AlertDialog.ActionProps, 'color'> & ActionButtonProps;

export const AlertDialogAction = forwardRef<HTMLButtonElement, AlertDialogActionProps>(
  (props, ref) => {
    return (
      <AlertDialog.Action asChild>
        <ActionButton {...props} ref={ref} />
      </AlertDialog.Action>
    );
  },
);

/**
 * This file is a snippet from SEED Design, helping you get started quickly with @seed-design/* packages.
 * You can extend this snippet however you want.
 */
