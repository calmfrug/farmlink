import type { ReactNode } from 'react';
import type { JobQuestion } from '../../api/hooks/useJobQuestions';

type JobQuestionListProps = {
  items: readonly JobQuestion[];
  renderActions?: (item: JobQuestion) => ReactNode;
};

export function JobQuestionList(_props: JobQuestionListProps) {
  return null;
}
