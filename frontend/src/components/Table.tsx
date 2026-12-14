import type { ReactNode } from 'react';

type TableProps = { columns: readonly string[]; children: ReactNode };

export function Table({ columns, children }: TableProps) {
  return (
    <div className="overflow-x-auto rounded-2xl bg-bg-layer-default px-2">
      <table className="table w-full text-sm">
        <thead>
          <tr className="text-left text-xs font-medium text-text-muted">
            {columns.map((column) => (
              <th key={column} scope="col" className="px-4 py-3">
                {column}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}

export function Td({ children, colSpan }: { children: ReactNode; colSpan?: number }) {
  return (
    <td colSpan={colSpan} className="border-t border-border px-4 py-4">
      {children}
    </td>
  );
}
