import type { JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { viewerOf } from './applyButton';

export type QuestionTarget = Pick<JobDetail, 'status' | 'poster'>;
export type AskBox = 'form' | 'login' | 'none';
export type AnswerAction = 'answer' | 'edit' | 'none';

export function askBox(job: QuestionTarget, me: Me | null): AskBox {
  switch (viewerOf(job, me)) {
    case 'guest':
      return 'login';
    case 'user':
      return job.status === 'OPEN' ? 'form' : 'none';
    case 'admin':
    case 'owner':
      return 'none';
  }
}

export function answerAction(job: QuestionTarget, me: Me | null, answered: boolean): AnswerAction {
  if (viewerOf(job, me) !== 'owner') {
    return 'none';
  }
  return answered ? 'edit' : 'answer';
}
