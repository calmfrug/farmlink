import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type ReviewRole = 'WORKER' | 'POSTER';
export type ReviewState = 'form' | 'written' | 'closed' | 'unavailable';

export function reviewStateOf(_application: {
  status: ApplicationStatus;
  reviewable: boolean;
  myReviewWritten: boolean;
  role: ReviewRole;
}): ReviewState {
  return 'unavailable';
}
