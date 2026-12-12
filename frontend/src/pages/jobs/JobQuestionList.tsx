import type { ReactNode } from 'react';
import type { JobQuestion } from '../../api/hooks/useJobQuestions';
import { EmptyState } from '../../components/EmptyState';
import { formatDateTime } from '../../lib/date';

type JobQuestionListProps = {
  items: readonly JobQuestion[];
  renderActions?: (item: JobQuestion) => ReactNode;
};

function Answer({ item }: { item: JobQuestion }) {
  if (item.answer === null) {
    return <p className="text-sm text-text-sub">답변 대기</p>;
  }
  return (
    <div className="rounded-xl bg-bg px-4 py-3">
      <p className="text-sm font-semibold text-text">구인자 답변</p>
      <p className="mt-1 whitespace-pre-line text-sm text-text">{item.answer}</p>
      {item.answeredAt !== null && (
        <p className="mt-1 text-xs text-text-sub">{formatDateTime(item.answeredAt)}</p>
      )}
    </div>
  );
}

export function JobQuestionList({ items, renderActions }: JobQuestionListProps) {
  if (items.length === 0) {
    return <EmptyState message="아직 문의가 없습니다." />;
  }
  return (
    <ul className="flex flex-col gap-4">
      {items.map((item) => (
        <li key={item.id} className="flex flex-col gap-3 rounded-2xl bg-bg p-4">
          <div className="flex items-center gap-2 text-sm text-text-sub">
            <span className="font-semibold text-text">{item.asker.name}</span>
            <span>{formatDateTime(item.createdAt)}</span>
          </div>
          <p className="whitespace-pre-line text-base text-text">{item.content}</p>
          <Answer item={item} />
          {renderActions?.(item)}
        </li>
      ))}
    </ul>
  );
}
