/**
 * @file ui:date-picker
 * @requires @seed-design/react@^3.6.0
 **/

import {
  IconChevronDownFill,
  IconChevronLeftLine,
  IconChevronRightLine,
} from '@karrotmarket/react-monochrome-icon';
import {
  DatePicker as SeedDatePicker,
  WheelPicker,
  type DatePickerRootProps,
} from '@seed-design/react';
import * as React from 'react';

type DistributiveOmit<T, K extends PropertyKey> = T extends unknown ? Omit<T, K> : never;

export type DatePickerProps = DistributiveOmit<DatePickerRootProps, 'children' | 'visibleRange'>;

/**
 * @see https://seed-design.io/react/components/date-picker
 */
export const DatePicker = React.forwardRef<HTMLDivElement, DatePickerProps>((props, ref) => (
  <SeedDatePicker.Root ref={ref} visibleRange="month" {...props}>
    <SeedDatePicker.Header
      leftIcon={<IconChevronLeftLine />}
      rightIcon={<IconChevronRightLine />}
      headerIcon={<IconChevronDownFill />}
    />
    <SeedDatePicker.Calendar
      leftIcon={<IconChevronLeftLine />}
      rightIcon={<IconChevronRightLine />}
    />
    <SeedDatePicker.Wheel>
      {({ rootProps, columns }) => (
        <WheelPicker.Root {...rootProps}>
          {columns.map(({ id, ...column }) => (
            <WheelPicker.Column key={id} {...column} />
          ))}
        </WheelPicker.Root>
      )}
    </SeedDatePicker.Wheel>
  </SeedDatePicker.Root>
));
DatePicker.displayName = 'DatePicker';
