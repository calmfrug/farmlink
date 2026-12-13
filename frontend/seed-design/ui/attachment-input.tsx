/**
 * @file ui:attachment-input
 * @requires @seed-design/react@^3.6.0
 **/

import { IconPlusLine, IconXmarkLine } from '@karrotmarket/react-monochrome-icon';
import { AttachmentInput as SeedAttachmentInput } from '@seed-design/react';
import * as React from 'react';

export type AttachmentInputRootProps = SeedAttachmentInput.RootProps;

/**
 * @see https://seed-design.io/react/components/attachment-input
 */
export const AttachmentInputRoot = SeedAttachmentInput.Root;

export const AttachmentInputContainer = SeedAttachmentInput.Container;

export const AttachmentInputHiddenInput = SeedAttachmentInput.HiddenInput;

export const AttachmentInputItemGroup = SeedAttachmentInput.ItemGroup;

export const AttachmentInputItem = SeedAttachmentInput.Item;

export const AttachmentInputItemImage = SeedAttachmentInput.ItemImage;

export const AttachmentInputItemThumbnail = SeedAttachmentInput.ItemThumbnail;

export const AttachmentInputItemBackdrop = SeedAttachmentInput.ItemBackdrop;

export type AttachmentInputTriggerProps = Omit<SeedAttachmentInput.TriggerProps, 'children'>;

export const AttachmentInputTrigger = React.forwardRef<
  HTMLButtonElement,
  AttachmentInputTriggerProps
>((props, ref) => (
  <SeedAttachmentInput.Trigger ref={ref} {...props}>
    <SeedAttachmentInput.TriggerIcon image={<IconPlusLine />} general={<IconPlusLine />} />
    <SeedAttachmentInput.TriggerItemCount />
  </SeedAttachmentInput.Trigger>
));
AttachmentInputTrigger.displayName = 'AttachmentInput.Trigger';

export const AttachmentInputItemRemoveButton = React.forwardRef<
  HTMLButtonElement,
  SeedAttachmentInput.ItemRemoveButtonProps
>((props, ref) => (
  <SeedAttachmentInput.ItemRemoveButton ref={ref} {...props}>
    <IconXmarkLine />
  </SeedAttachmentInput.ItemRemoveButton>
));
AttachmentInputItemRemoveButton.displayName = 'AttachmentInput.ItemRemoveButton';
