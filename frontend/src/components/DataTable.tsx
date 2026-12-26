import type { ReactNode } from 'react';

export type DataColumn = string | { label: string; kind: 'number' | 'text' };

export type DataRow = {
  key: string | number;
  cells: readonly ReactNode[];
  rest?: ReactNode;
};

const classOf = (column: DataColumn | undefined) =>
  typeof column === 'object' ? `cell-${column.kind}` : undefined;

const labelOf = (column: DataColumn) => (typeof column === 'string' ? column : column.label);

export function DataTable({
  caption,
  columns,
  rows,
}: {
  caption: string;
  columns: readonly DataColumn[];
  rows: readonly DataRow[];
}) {
  if (rows.length === 0) {
    return null;
  }
  return (
    <div className="data-table">
      <table role="table">
        <caption>{caption}</caption>
        <thead role="rowgroup">
          <tr role="row">
            {columns.map((column) => (
              <th key={labelOf(column)} role="columnheader" scope="col" className={classOf(column)}>
                {labelOf(column)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody role="rowgroup">
          {rows.map(({ key, cells, rest }) => (
            <tr key={key} role="row">
              {columns.slice(0, cells.length).map((column, index) => (
                <td
                  key={labelOf(column)}
                  role="cell"
                  data-label={labelOf(column)}
                  className={classOf(column)}
                >
                  <div>{cells[index]}</div>
                </td>
              ))}
              {rest !== undefined && (
                <td role="cell" colSpan={columns.length - cells.length} className="cell-rest">
                  {rest}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
