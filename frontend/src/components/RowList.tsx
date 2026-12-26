import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

export function RowList({ label, children }: { label: string; children: ReactNode }) {
  return (
    <ul className="rows" aria-label={label}>
      {children}
    </ul>
  );
}

export function NoteLine({ notes }: { notes: readonly ReactNode[] }) {
  return (
    <p className="row-note">
      {notes.map((text, index) => (
        <span key={index}>{text}</span>
      ))}
    </p>
  );
}

type RowProps = {
  title: ReactNode;
  to?: string;
  start?: ReactNode;
  level?: 2 | 3;
  note?: readonly ReactNode[];
  detail?: ReactNode;
  middle?: ReactNode;
  end?: ReactNode;
  below?: ReactNode;
  isHighlighted?: boolean;
};

export function Row({
  title,
  to,
  start,
  level = 2,
  note,
  detail,
  middle,
  end,
  below,
  isHighlighted = false,
}: RowProps) {
  const Title = level === 2 ? 'h2' : 'h3';
  return (
    <li className={isHighlighted ? 'row-highlighted' : undefined}>
      <div className={to === undefined ? 'row' : 'row row-link'}>
        {start}
        <div>
          <Title>{to === undefined ? title : <Link to={to}>{title}</Link>}</Title>
          {note !== undefined && <NoteLine notes={note} />}
          {detail}
        </div>
        {middle !== undefined && <div className="row-middle">{middle}</div>}
        {end !== undefined && <div className="row-end">{end}</div>}
        {below !== undefined && <div className="row-below">{below}</div>}
      </div>
    </li>
  );
}
