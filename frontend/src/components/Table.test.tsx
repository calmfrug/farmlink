import { Text } from '@astryxdesign/core/Text';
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

  it('[UI-TABLE] Given 행이 없음, When 렌더, Then 머리글만 있는 표를 그리지 않는다', () => {
    render(<Table columns={['이름']}>{[]}</Table>);

    expect(screen.queryByRole('table')).toBeNull();
  });

  it('[UI-TABLE] Given columns에 align end 항목과 Td align end, When 렌더, Then 머리글과 값만 end 정렬이다', () => {
    render(
      <Table columns={['이름', { label: '일당', align: 'end' }]}>
        <TableRow>
          <Td>김농부</Td>
          <Td align="end">120,000원</Td>
        </TableRow>
      </Table>,
    );

    expect(screen.getByRole('columnheader', { name: '일당' })).toHaveAttribute('data-align', 'end');
    expect(screen.getByRole('columnheader', { name: '이름' })).not.toHaveAttribute('data-align');
    expect(screen.getByRole('cell', { name: '120,000원' })).toHaveAttribute('data-align', 'end');
    expect(screen.getByRole('cell', { name: '김농부' })).not.toHaveAttribute('data-align');
  });

  it('(ID 없음) Given align end인 열, When 렌더, Then 머리글과 값의 글자가 Text justify end와 같은 모양이다', () => {
    const { container: reference } = render(
      <>
        <Text as="div" display="block">
          기준
        </Text>
        <Text as="div" display="block" justify="end">
          기준
        </Text>
      </>,
    );
    const [plain, end] = Array.from(reference.children);
    const endOnly = Array.from(end?.classList ?? []).filter(
      (name) => plain?.classList.contains(name) !== true,
    );
    expect(endOnly).not.toEqual([]);

    render(
      <Table columns={['이름', { label: '일당', align: 'end' }]}>
        <TableRow>
          <Td>김농부</Td>
          <Td align="end">120,000원</Td>
        </TableRow>
      </Table>,
    );

    expect(screen.getByText('일당')).toHaveClass(...endOnly);
    expect(screen.getByText('120,000원')).toHaveClass(...endOnly);
    expect(screen.getByText('이름')).not.toHaveClass(...endOnly);
  });
});
