type PathOf = (jobPostId: number) => string;

const APPLICANTS: PathOf = (jobPostId) => `/my/jobs/${jobPostId}/applicants`;
const MY_APPLICATIONS: PathOf = () => '/my/applications';
const JOB_DETAIL: PathOf = (jobPostId) => `/jobs/${jobPostId}`;
const RECEIVED_OFFERS: PathOf = () => '/my/offers';
const SENT_OFFERS: PathOf = (jobPostId) => `/my/jobs/${jobPostId}/applicants?tab=offers`;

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
  ATTENDANCE_NO_SHOW: MY_APPLICATIONS,
  ATTENDANCE_DISPUTED: APPLICANTS,
  DISPUTE_RESULT_TO_POSTER: APPLICANTS,
  DISPUTE_RESULT_TO_WORKER: MY_APPLICATIONS,
  AUTO_ATTENDANCE_SOON: APPLICANTS,
  OFFER_RECEIVED: RECEIVED_OFFERS,
  OFFER_CANCELED: RECEIVED_OFFERS,
  OFFER_ACCEPTED: APPLICANTS,
  OFFER_DECLINED: SENT_OFFERS,
};

export function notificationPath(type: string, jobPostId: number): string | null {
  return Object.hasOwn(PATHS, type) ? PATHS[type](jobPostId) : null;
}
