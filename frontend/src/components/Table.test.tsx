import { TableRow } from '@astryxdesign/core/Table';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Table, Td } from './Table';

describe('Table', () => {
  it('[UI-TABLE] 열 제목과 셀 내용을 표로 보여준다', () => {
    render(
      <Table columns={['이름', '일당']}>
        <TableRow>
          <Td>김농부</Td>
          <Td numeric>120,000원</Td>
        </TableRow>
      </Table>,
    );
    expect(screen.getByRole('columnheader', { name: '일당' })).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: '120,000원' })).toBeInTheDocument();
  });
});
