import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Heading } from '@astryxdesign/core/Text';
import { useState, type FormEvent } from 'react';
import { useLocation } from 'react-router-dom';
import {
  useAnswerQuestion,
  useCreateQuestion,
  useDeleteQuestion,
  type JobQuestion,
} from '../../api/hooks/useJobQuestions';
import { jobDetailQueryKey, type JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { Button } from '../../components/Button';
import { RowMenu, type RowMenuItem } from '../../components/RowMenu';
import { Textarea } from '../../components/Textarea';
import { useForm } from '../../lib/useForm';
import { answerRule, questionRule } from '../../lib/validation';
import { answerAction, askBox } from './questionActions';
import { Panel } from './JobInfo';
import { DeleteModal, QuestionPage, useQuestionPage } from './QuestionPanel';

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
    <form noValidate onSubmit={submit}>
      <VStack gap={3}>
        <Textarea
          label="문의 내용"
          name="content"
          value={form.values.content}
          disabled={create.isPending}
          onChange={(event) => form.change('content', event.target.value)}
          onBlur={() => form.blur('content')}
          error={form.errors.content}
        />
        <HStack justify="end">
          <Button pending={create.isPending} type="submit" disabled={create.isPending}>
            문의 등록
          </Button>
        </HStack>
      </VStack>
    </form>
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
    <form noValidate onSubmit={submit}>
      <VStack gap={3}>
        <Textarea
          label="답변"
          name="answer"
          value={form.values.answer}
          disabled={answer.isPending}
          onChange={(event) => form.change('answer', event.target.value)}
          onBlur={() => form.blur('answer')}
          error={form.errors.answer}
        />
        <HStack gap={2}>
          <Button pending={answer.isPending} type="submit" disabled={answer.isPending}>
            저장
          </Button>
          <Button variant="secondary" disabled={answer.isPending} onClick={onClose}>
            닫기
          </Button>
        </HStack>
      </VStack>
    </form>
  );
}

function RowActions({ job, me, item }: { job: JobDetail; me: Me | null; item: JobQuestion }) {
  const [editing, setEditing] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const remove = useDeleteQuestion(job.id);
  const action = answerAction(job, me, item.answer !== null);
  if (editing) {
    return <AnswerForm jobId={job.id} item={item} onClose={() => setEditing(false)} />;
  }
  if (action === 'none' && !item.deletable) {
    return null;
  }
  const items: RowMenuItem[] = [];
  if (action !== 'none') {
    items.push({
      label: action === 'edit' ? '답변 수정' : '답변',
      onSelect: () => setEditing(true),
    });
  }
  if (item.deletable) {
    items.push({ label: '삭제', critical: true, onSelect: () => setDeleting(true) });
  }
  return (
    <HStack justify="end">
      <RowMenu items={items} />
      {deleting && (
        <DeleteModal questionId={item.id} remove={remove} onClose={() => setDeleting(false)} />
      )}
    </HStack>
  );
}

function AskArea({ job, me, onCreated }: { job: JobDetail; me: Me | null; onCreated: () => void }) {
  const location = useLocation();
  switch (askBox(job, me)) {
    case 'form':
      return <AskForm jobId={job.id} onCreated={onCreated} />;
    case 'login':
      return (
        <Link href={`/login?next=${encodeURIComponent(location.pathname + location.search)}`}>
          로그인하고 문의하기
        </Link>
      );
    case 'none':
      return null;
  }
}

export function JobQuestions({ job, me }: { job: JobDetail; me: Me | null }) {
  const [page, changePage] = useQuestionPage();

  return (
    <Panel label="문의">
      <Heading level={2}>문의</Heading>
      <AskArea job={job} me={me} onCreated={() => changePage(1)} />
      <QuestionPage
        jobId={job.id}
        jobKeyOf={jobDetailQueryKey}
        page={page}
        onPage={changePage}
        renderActions={(item) => <RowActions job={job} me={me} item={item} />}
      />
    </Panel>
  );
}
