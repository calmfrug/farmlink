import type { ReactNode } from 'react';
import type { JobQuestion } from '../../api/hooks/useJobQuestions';
import { EmptyState } from '../../components/EmptyState';
import { Lines } from '../../components/Lines';
import { formatDateTime } from '../../lib/date';

type JobQuestionListProps = {
  items: readonly JobQuestion[];
  renderActions?: (item: JobQuestion) => ReactNode;
};

function Answer({ item }: { item: JobQuestion }) {
  if (item.answer == null) {
    return <p className="sub">답변 대기</p>;
  }
  return (
    <blockquote>
      <b>구인자 답변</b>
      <Lines text={item.answer} />
      {item.answeredAt != null && <p className="sub">{formatDateTime(item.answeredAt)}</p>}
    </blockquote>
  );
}

export function JobQuestionList({ items, renderActions }: JobQuestionListProps) {
  if (items.length === 0) {
    return <EmptyState message="아직 문의가 없어요." />;
  }
  return (
    <ul className="questions">
      {items.map((item) => (
        <li key={item.id}>
          <Lines text={item.content} />
          <p className="sub">
            <b>{item.asker.name}</b> <time>{formatDateTime(item.createdAt)}</time>
          </p>
          <Answer item={item} />
          {renderActions?.(item)}
        </li>
      ))}
    </ul>
  );
}
