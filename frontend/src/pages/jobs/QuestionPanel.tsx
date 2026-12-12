import { useQueryClient, type QueryKey } from '@tanstack/react-query';
import { useEffect, useState, type ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useJobQuestions, type JobQuestion } from '../../api/hooks/useJobQuestions';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { errorView } from '../../lib/errors';
import { JobQuestionList } from './JobQuestionList';

const PAGE_KEY = 'qpage';
const PAGE = /^[1-9]\d*$/;

type DeleteQuestion = (jobId: number) => {
  mutate: (questionId: number, options: { onSettled: () => void }) => void;
  isPending: boolean;
};

export function useQuestionPage(): [number, (next: number) => void] {
  const [search, setSearch] = useSearchParams();
  const value = search.get(PAGE_KEY) ?? '';
  const page = PAGE.test(value) ? Number(value) : 1;

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set(PAGE_KEY, String(next));
      return params;
    });
  }

  return [page, changePage];
}

function DeleteModal({
  jobId,
  questionId,
  useDelete,
  onClose,
}: {
  jobId: number;
  questionId: number;
  useDelete: DeleteQuestion;
  onClose: () => void;
}) {
  const remove = useDelete(jobId);
  return (
    <GlassModal
      title="문의를 삭제할까요?"
      cancelLabel="닫기"
      closeDisabled={remove.isPending}
      onClose={onClose}
      actions={
        <Button
          variant="danger"
          className="flex-1"
          disabled={remove.isPending}
          onClick={() => remove.mutate(questionId, { onSettled: onClose })}
        >
          {remove.isPending ? '처리 중...' : '삭제'}
        </Button>
      }
    />
  );
}

export function DeleteQuestionAction({
  jobId,
  questionId,
  useDelete,
}: {
  jobId: number;
  questionId: number;
  useDelete: DeleteQuestion;
}) {
  const [deleting, setDeleting] = useState(false);
  return (
    <>
      <Button variant="secondary" onClick={() => setDeleting(true)}>
        삭제
      </Button>
      {deleting && (
        <DeleteModal
          jobId={jobId}
          questionId={questionId}
          useDelete={useDelete}
          onClose={() => setDeleting(false)}
        />
      )}
    </>
  );
}

export function QuestionPage({
  jobId,
  jobQueryKey,
  page,
  onPage,
  renderActions,
}: {
  jobId: number;
  jobQueryKey: QueryKey;
  page: number;
  onPage: (page: number) => void;
  renderActions: (item: JobQuestion) => ReactNode;
}) {
  const client = useQueryClient();
  const questions = useJobQuestions(jobId, { page: String(page - 1) });
  const notFound = questions.isError && errorView(questions.error, 'query').display === 'notFound';

  useEffect(() => {
    if (notFound) {
      void client.invalidateQueries({ queryKey: jobQueryKey });
    }
  }, [notFound, client, jobQueryKey]);

  if (questions.isPending) {
    return <SkeletonRows rows={3} />;
  }
  if (questions.isError) {
    return <AreaError error={questions.error} onRetry={() => void questions.refetch()} />;
  }
  const pastLastPage = questions.data.content.length === 0 && questions.data.totalElements > 0;
  return (
    <>
      {!pastLastPage && (
        <JobQuestionList items={questions.data.content} renderActions={renderActions} />
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={questions.data.totalPages} onChange={onPage} />
      </div>
    </>
  );
}
