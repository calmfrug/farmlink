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
import type { ReactNode } from 'react';

const WRAP_MIN_WIDTH = 160;

type TableProps = { columns: readonly string[]; children: ReactNode };

export function Table({ columns, children }: TableProps) {
  return (
    <Text as="div" textWrap="nowrap">
      <AstryxTable>
        <TableHeader>
          <TableRow isHeaderRow>
            {columns.map((column) => (
              <TableHeaderCell key={column} scope="col">
                {column}
              </TableHeaderCell>
            ))}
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
  wrap = false,
}: {
  children: ReactNode;
  colSpan?: number;
  numeric?: boolean;
  wrap?: boolean;
}) {
  const reflow = wrap || colSpan !== undefined;
  const content =
    numeric || reflow ? (
      <Text as="div" textWrap={reflow ? 'wrap' : undefined} hasTabularNumbers={numeric}>
        {children}
      </Text>
    ) : (
      children
    );
  return (
    <TableCell colSpan={colSpan}>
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
