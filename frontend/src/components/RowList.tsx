import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

export function RowList({ label, children }: { label: string; children: ReactNode }) {
  return (
    <ul className="rows" aria-label={label}>
      {children}
    </ul>
  );
}

type RowProps = {
  title: string;
  to?: string;
  level?: 2 | 3;
  note?: readonly string[];
  detail?: ReactNode;
  middle?: ReactNode;
  end?: ReactNode;
};

export function Row({ title, to, level = 2, note, detail, middle, end }: RowProps) {
  const Title = level === 2 ? 'h2' : 'h3';
  const content = (
    <>
      <div>
        <Title>{title}</Title>
        {note !== undefined && (
          <p className="row-note">
            {note.map((text, index) => (
              <span key={index}>{text}</span>
            ))}
          </p>
        )}
        {detail}
      </div>
      {middle !== undefined && <div className="row-middle">{middle}</div>}
      {end !== undefined && <div className="row-end">{end}</div>}
    </>
  );
  return (
    <li>
      {to === undefined ? (
        <div className="row">{content}</div>
      ) : (
        <Link className="row" to={to}>
          {content}
        </Link>
      )}
    </li>
  );
}
