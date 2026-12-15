import { Center } from '@astryxdesign/core/Center';
import { useQueryClient, type QueryKey } from '@tanstack/react-query';
import { useEffect, useState, type ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useJobQuestions, type JobQuestion } from '../../api/hooks/useJobQuestions';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Modal } from '../../components/Modal';
import { errorView } from '../../lib/errors';
import { JobQuestionList } from './JobQuestionList';

const PAGE_KEY = 'qpage';
const PAGE = /^[1-9]\d*$/;

type DeleteQuestion = {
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

export function DeleteModal({
  questionId,
  remove,
  onClose,
}: {
  questionId: number;
  remove: DeleteQuestion;
  onClose: () => void;
}) {
  return (
    <Modal
      title="문의를 삭제할까요?"
      cancelLabel="닫기"
      closeDisabled={remove.isPending}
      onClose={onClose}
      action={{
        label: '삭제',
        destructive: true,
        pending: remove.isPending,
        onAction: () => remove.mutate(questionId, { onSettled: onClose }),
      }}
    />
  );
}

export function DeleteQuestionAction({
  questionId,
  remove,
}: {
  questionId: number;
  remove: DeleteQuestion;
}) {
  const [deleting, setDeleting] = useState(false);
  return (
    <>
      <Button variant="secondary" onClick={() => setDeleting(true)}>
        삭제
      </Button>
      {deleting && (
        <DeleteModal questionId={questionId} remove={remove} onClose={() => setDeleting(false)} />
      )}
    </>
  );
}

export function QuestionPage({
  jobId,
  jobKeyOf,
  page,
  onPage,
  renderActions,
}: {
  jobId: number;
  jobKeyOf: (jobId: number) => QueryKey;
  page: number;
  onPage: (page: number) => void;
  renderActions: (item: JobQuestion) => ReactNode;
}) {
  const client = useQueryClient();
  const questions = useJobQuestions(jobId, { page: String(page - 1) });
  const notFound = questions.isError && errorView(questions.error, 'query').display === 'notFound';

  useEffect(() => {
    if (notFound) {
      void client.invalidateQueries({ queryKey: jobKeyOf(jobId) });
    }
  }, [notFound, client, jobKeyOf, jobId]);

  if (questions.isPending) {
    return <SkeletonRows rows={3} />;
  }
  if (questions.isError && questions.data === undefined) {
    return <AreaError error={questions.error} onRetry={() => void questions.refetch()} />;
  }
  const pastLastPage = questions.data.content.length === 0 && questions.data.totalElements > 0;
  return (
    <ListBusy busy={questions.isPlaceholderData}>
      <>
        {!pastLastPage && (
          <JobQuestionList items={questions.data.content} renderActions={renderActions} />
        )}
        <Center axis="horizontal">
          <Pagination page={page} totalPages={questions.data.totalPages} onChange={onPage} />
        </Center>
      </>
    </ListBusy>
  );
}
