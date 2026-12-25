type PathOf = (jobPostId: number | null) => string | null;

function ofJob(path: (jobPostId: number) => string): PathOf {
  return (jobPostId) => (jobPostId === null ? null : path(jobPostId));
}

const APPLICANTS = ofJob((jobPostId) => `/my/jobs/${jobPostId}/applicants`);
const MY_APPLICATIONS: PathOf = () => '/my/applications';
const JOB_DETAIL = ofJob((jobPostId) => `/jobs/${jobPostId}`);
const RECEIVED_OFFERS: PathOf = () => '/my/offers';
const SENT_OFFERS = ofJob((jobPostId) => `/my/jobs/${jobPostId}/applicants?tab=offers`);
const MY_SEEKER_POSTS: PathOf = () => '/my/seeker-posts';
const MY_PAGE: PathOf = () => '/my';

const PATHS: Readonly<Record<string, PathOf>> = {
  APPLICATION_RECEIVED: APPLICANTS,
  APPLICATION_ACCEPTED: MY_APPLICATIONS,
  APPLICATION_REJECTED: MY_APPLICATIONS,
  APPLICATION_CANCELED_BY_WORKER: APPLICANTS,
  APPLICATION_CANCELED_BY_POSTER: MY_APPLICATIONS,
  APPLICATION_EXPIRED: MY_APPLICATIONS,
  JOB_CANCELED: MY_APPLICATIONS,
  JOB_HIDDEN: JOB_DETAIL,
  JOB_BLINDED: JOB_DETAIL,
  JOB_UNBLINDED: JOB_DETAIL,
  SEEKER_POST_BLINDED: MY_SEEKER_POSTS,
  SEEKER_POST_UNBLINDED: MY_SEEKER_POSTS,
  SEEKER_POST_HIDDEN: MY_SEEKER_POSTS,
  QUESTION_RECEIVED: JOB_DETAIL,
  QUESTION_ANSWERED: JOB_DETAIL,
  SETTLEMENT_PAID: () => '/my/settlements?as=WORKER',
  ATTENDANCE_NO_SHOW: MY_APPLICATIONS,
  ATTENDANCE_DISPUTED: APPLICANTS,
  DISPUTE_RESULT_TO_POSTER: APPLICANTS,
  DISPUTE_RESULT_TO_WORKER: MY_APPLICATIONS,
  AUTO_ATTENDANCE_SOON: APPLICANTS,
  WORK_REMINDER: MY_APPLICATIONS,
  BACKFILL_ACCEPTED_TO_WORKER: MY_APPLICATIONS,
  BACKFILL_ACCEPTED_TO_POSTER: APPLICANTS,
  OFFER_RECEIVED: RECEIVED_OFFERS,
  OFFER_CANCELED: RECEIVED_OFFERS,
  OFFER_ACCEPTED: APPLICANTS,
  OFFER_DECLINED: SENT_OFFERS,
  GRADE_UP: MY_PAGE,
  GRADE_DOWN: MY_PAGE,
  WEATHER_ALERT: JOB_DETAIL,
};

export function notificationPath(type: string, jobPostId: number | null): string | null {
  return Object.hasOwn(PATHS, type) ? PATHS[type](jobPostId) : null;
}
