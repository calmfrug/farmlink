/**
 * @file ui:segmented-control
 * @requires @seed-design/react@^2.0.0 || ^3.0.0
 **/

import { HStack, SegmentedControl as SeedSegmentedControl } from '@seed-design/react';
import { NotificationBadgePositioner, NotificationBadge } from '@seed-design/react';
import * as React from 'react';

export type SegmentedControlProps = Omit<SeedSegmentedControl.RootProps, 'asChild'>;

/**
 * @see https://seed-design.io/react/components/segmented-control
 */
export const SegmentedControl = React.forwardRef<HTMLDivElement, SegmentedControlProps>(
  ({ children, ...otherProps }, ref) => {
    return (
      <SeedSegmentedControl.Root ref={ref} {...otherProps}>
        {children}
        <SeedSegmentedControl.Indicator />
      </SeedSegmentedControl.Root>
    );
  },
);
SegmentedControl.displayName = 'SegmentedControl';

export interface SegmentedControlItemProps extends Omit<SeedSegmentedControl.ItemProps, 'asChild'> {
  inputProps?: React.InputHTMLAttributes<HTMLInputElement>;

  rootRef?: React.Ref<HTMLLabelElement>;

  notification?: boolean;
}

/**
 * @see https://seed-design.io/react/components/segmented-control#segmentedcontrolitem
 */
export const SegmentedControlItem = React.forwardRef<HTMLInputElement, SegmentedControlItemProps>(
  ({ children, inputProps, rootRef, notification, ...otherProps }, ref) => {
    return (
      <SeedSegmentedControl.Item ref={rootRef} {...otherProps}>
        <SeedSegmentedControl.ItemHiddenInput ref={ref} {...inputProps} />
        {notification ? (
          <HStack position="relative" align="flex-start">
            {children}
            <NotificationBadgePositioner size="small" attach="text">
              <NotificationBadge />
            </NotificationBadgePositioner>
          </HStack>
        ) : (
          children
        )}
      </SeedSegmentedControl.Item>
    );
  },
);
SegmentedControlItem.displayName = 'SegmentedControlItem';

/**
 * This file is a snippet from SEED Design, helping you get started quickly with @seed-design/* packages.
 * You can extend this snippet however you want.
 */
