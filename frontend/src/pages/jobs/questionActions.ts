import type { JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';

export type QuestionTarget = Pick<JobDetail, 'status' | 'poster'>;
export type AskBox = 'form' | 'login' | 'none';
export type AnswerAction = 'answer' | 'edit' | 'none';

export function askBox(_job: QuestionTarget, _me: Me | null): AskBox {
  return 'none';
}

export function answerAction(
  _job: QuestionTarget,
  _me: Me | null,
  _answered: boolean,
): AnswerAction {
  return 'none';
}
