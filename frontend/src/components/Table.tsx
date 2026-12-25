import {
  Table as AstryxTable,
  TableBody,
  TableCell,
  TableHeader,
  TableHeaderCell,
  TableRow,
} from '@astryxdesign/core/Table';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { Children, type ReactNode } from 'react';

const WRAP_MIN_WIDTH = 160;

export type TableColumn = string | { label: string; align: 'end' };

function columnOf(column: TableColumn): { label: string; align: 'end' | undefined } {
  return typeof column === 'string' ? { label: column, align: undefined } : column;
}

type TableProps = { columns: readonly TableColumn[]; children: ReactNode };

export function Table({ columns, children }: TableProps) {
  if (Children.count(children) === 0) {
    return null;
  }
  return (
    <Text as="div" textWrap="nowrap">
      <AstryxTable>
        <TableHeader>
          <TableRow isHeaderRow>
            {columns.map((column) => {
              const { label, align } = columnOf(column);
              return (
                <TableHeaderCell key={label} scope="col" data-align={align}>
                  {align === 'end' ? (
                    <Text as="div" display="block" justify="end">
                      {label}
                    </Text>
                  ) : (
                    label
                  )}
                </TableHeaderCell>
              );
            })}
          </TableRow>
        </TableHeader>
        <TableBody>{children}</TableBody>
      </AstryxTable>
    </Text>
  );
}

export function Td({
  children,
  colSpan,
  numeric = false,
  align,
  wrap = false,
}: {
  children: ReactNode;
  colSpan?: number;
  numeric?: boolean;
  align?: 'end';
  wrap?: boolean;
}) {
  const reflow = wrap || colSpan !== undefined;
  const end = align === 'end';
  const content = end ? (
    <Text as="div" display="block" justify="end" hasTabularNumbers>
      {children}
    </Text>
  ) : numeric || reflow ? (
    <Text as="div" textWrap={reflow ? 'wrap' : undefined} hasTabularNumbers={numeric}>
      {children}
    </Text>
  ) : (
    children
  );
  return (
    <TableCell colSpan={colSpan} data-align={align}>
      {wrap ? (
        <VStack>
          <VStack width={WRAP_MIN_WIDTH} aria-hidden="true" />
          {content}
        </VStack>
      ) : (
        content
      )}
    </TableCell>
  );
}
