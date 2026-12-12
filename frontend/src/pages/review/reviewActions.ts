import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type ReviewRole = 'WORKER' | 'POSTER';
export type ReviewState = 'form' | 'written' | 'closed' | 'unavailable';

export function reviewStateOf({
  status,
  reviewable,
  myReviewWritten,
  role,
}: {
  status: ApplicationStatus;
  reviewable: boolean;
  myReviewWritten: boolean;
  role: ReviewRole;
}): ReviewState {
  if (myReviewWritten) {
    return 'written';
  }
  if (reviewable) {
    return 'form';
  }
  const expired = status === 'COMPLETED' || (status === 'NO_SHOW' && role === 'POSTER');
  return expired ? 'closed' : 'unavailable';
}
