type PathOf = (jobPostId: number) => string;

const APPLICANTS: PathOf = (jobPostId) => `/my/jobs/${jobPostId}/applicants`;
const MY_APPLICATIONS: PathOf = () => '/my/applications';
const JOB_DETAIL: PathOf = (jobPostId) => `/jobs/${jobPostId}`;

const PATHS: Readonly<Record<string, PathOf>> = {
  APPLICATION_RECEIVED: APPLICANTS,
  APPLICATION_ACCEPTED: MY_APPLICATIONS,
  APPLICATION_REJECTED: MY_APPLICATIONS,
  APPLICATION_CANCELED_BY_WORKER: APPLICANTS,
  APPLICATION_CANCELED_BY_POSTER: MY_APPLICATIONS,
  JOB_CANCELED: MY_APPLICATIONS,
  JOB_APPROVED: JOB_DETAIL,
  JOB_REJECTED: JOB_DETAIL,
  QUESTION_RECEIVED: JOB_DETAIL,
  QUESTION_ANSWERED: JOB_DETAIL,
  SETTLEMENT_PAID: () => '/my/settlements?as=WORKER',
};

export function notificationPath(type: string, jobPostId: number): string | null {
  return Object.hasOwn(PATHS, type) ? PATHS[type](jobPostId) : null;
}
