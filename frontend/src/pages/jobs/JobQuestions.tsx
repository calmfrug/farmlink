import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState, type FormEvent } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import {
  useAnswerQuestion,
  useCreateQuestion,
  useDeleteQuestion,
  useJobQuestions,
  type JobQuestion,
} from '../../api/hooks/useJobQuestions';
import { jobDetailQueryKey, type JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { Textarea } from '../../components/Textarea';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { errorView } from '../../lib/errors';
import { useForm } from '../../lib/useForm';
import { answerRule, questionRule } from '../../lib/validation';
import { JobQuestionList } from './JobQuestionList';
import { answerAction, askBox } from './questionActions';

const CARD = 'rounded-3xl bg-surface p-6';
const PAGE_KEY = 'qpage';
const PAGE = /^[1-9]\d*$/;

function pageOf(search: URLSearchParams): number {
  const value = search.get(PAGE_KEY) ?? '';
  return PAGE.test(value) ? Number(value) : 1;
}

function AskForm({ jobId, onCreated }: { jobId: number; onCreated: () => void }) {
  const create = useCreateQuestion(jobId);
  const form = useForm({ content: '' }, { content: [questionRule] });

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (!form.validateForSubmit(event.currentTarget)) {
      return;
    }
    create.mutate(form.values.content, {
      onSuccess: () => {
        form.reset();
        onCreated();
      },
    });
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col items-start gap-3">
      <Textarea
        label="문의 내용"
        name="content"
        className="w-full"
        value={form.values.content}
        disabled={create.isPending}
        onChange={(event) => form.change('content', event.target.value)}
        onBlur={() => form.blur('content')}
        error={form.errors.content}
      />
      <Button type="submit" disabled={create.isPending}>
        {create.isPending ? '처리 중...' : '문의 등록'}
      </Button>
    </form>
  );
}

function DeleteModal({
  jobId,
  questionId,
  onClose,
}: {
  jobId: number;
  questionId: number;
  onClose: () => void;
}) {
  const remove = useDeleteQuestion(jobId);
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

function AnswerForm({
  jobId,
  item,
  onClose,
}: {
  jobId: number;
  item: JobQuestion;
  onClose: () => void;
}) {
  const answer = useAnswerQuestion(jobId);
  const form = useForm({ answer: item.answer ?? '' }, { answer: [answerRule] });

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (!form.validateForSubmit(event.currentTarget)) {
      return;
    }
    answer.mutate({ questionId: item.id, answer: form.values.answer }, { onSuccess: onClose });
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-3">
      <Textarea
        label="답변"
        name="answer"
        value={form.values.answer}
        disabled={answer.isPending}
        onChange={(event) => form.change('answer', event.target.value)}
        onBlur={() => form.blur('answer')}
        error={form.errors.answer}
      />
      <div className="flex gap-2">
        <Button type="submit" disabled={answer.isPending}>
          {answer.isPending ? '처리 중...' : '저장'}
        </Button>
        <Button variant="secondary" disabled={answer.isPending} onClick={onClose}>
          닫기
        </Button>
      </div>
    </form>
  );
}

function RowActions({ job, me, item }: { job: JobDetail; me: Me | null; item: JobQuestion }) {
  const [editing, setEditing] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const action = answerAction(job, me, item.answer !== null);
  if (editing) {
    return <AnswerForm jobId={job.id} item={item} onClose={() => setEditing(false)} />;
  }
  if (action === 'none' && !item.deletable) {
    return null;
  }
  return (
    <div className="flex gap-2">
      {action !== 'none' && (
        <Button variant="secondary" onClick={() => setEditing(true)}>
          {action === 'edit' ? '답변 수정' : '답변'}
        </Button>
      )}
      {item.deletable && (
        <Button variant="secondary" onClick={() => setDeleting(true)}>
          삭제
        </Button>
      )}
      {deleting && (
        <DeleteModal jobId={job.id} questionId={item.id} onClose={() => setDeleting(false)} />
      )}
    </div>
  );
}

function AskArea({ job, me, onCreated }: { job: JobDetail; me: Me | null; onCreated: () => void }) {
  const location = useLocation();
  switch (askBox(job, me)) {
    case 'form':
      return <AskForm jobId={job.id} onCreated={onCreated} />;
    case 'login':
      return (
        <Link
          to={`/login?next=${encodeURIComponent(location.pathname + location.search)}`}
          className={`self-start ${LINK}`}
        >
          로그인하고 문의하기
        </Link>
      );
    case 'none':
      return null;
  }
}

function QuestionList({
  job,
  me,
  page,
  onPage,
}: {
  job: JobDetail;
  me: Me | null;
  page: number;
  onPage: (page: number) => void;
}) {
  const client = useQueryClient();
  const questions = useJobQuestions(job.id, { page: String(page - 1) });
  const notFound = questions.isError && errorView(questions.error, 'query').display === 'notFound';

  useEffect(() => {
    if (notFound) {
      void client.invalidateQueries({ queryKey: jobDetailQueryKey(job.id) });
    }
  }, [notFound, client, job.id]);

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
        <JobQuestionList
          items={questions.data.content}
          renderActions={(item) => <RowActions job={job} me={me} item={item} />}
        />
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={questions.data.totalPages} onChange={onPage} />
      </div>
    </>
  );
}

export function JobQuestions({ job, me }: { job: JobDetail; me: Me | null }) {
  const [search, setSearch] = useSearchParams();
  const page = pageOf(search);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set(PAGE_KEY, String(next));
      return params;
    });
  }

  return (
    <section aria-label="문의" className={`${CARD} flex flex-col gap-4`}>
      <h2 className="text-lg font-bold text-text">문의</h2>
      <AskArea job={job} me={me} onCreated={() => changePage(1)} />
      <QuestionList job={job} me={me} page={page} onPage={changePage} />
    </section>
  );
}
