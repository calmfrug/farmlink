import type { components } from '../schema';

type JobDetailResponse = components['schemas']['JobDetail'];
type JobSummaryResponse = components['schemas']['JobSummary'];
type PosterResponse = components['schemas']['JobPosterSummary'];

export type JobStatus = NonNullable<JobSummaryResponse['status']>;
export type ApplicationStatus = NonNullable<components['schemas']['ApplicationItem']['status']>;
export type MyApplication = { id: number; status: ApplicationStatus };

export type JobDetail = Omit<
  JobDetailResponse,
  'id' | 'status' | 'firstWorkDate' | 'lastWorkDate' | 'poster' | 'myApplication'
> & {
  id: number;
  status: JobStatus;
  firstWorkDate: string;
  lastWorkDate: string;
  poster: PosterResponse & { id: number };
  myApplication: MyApplication | null;
};
