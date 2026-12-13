import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { isApplicationStatus, type ApplicationStatus } from './useJobs';

type ApplicationItemResponse = components['schemas']['ApplicationItem'];
type ApplicationPageResponse = components['schemas']['PageResponseApplicationItem'];
type ScheduleItemResponse = components['schemas']['ScheduleItem'];
type AttendanceResultResponse = components['schemas']['AttendanceResult'];

export type ApplicationJob = {
  id: number;
  title: string;
  firstWorkDate: string;
  lastWorkDate: string;
  dailyWage: number;
};
export type ApplicationView = Omit<
  ApplicationItemResponse,
  'id' | 'status' | 'job' | 'poster' | 'applicant'
> & {
  id: number;
  status: ApplicationStatus;
  job: ApplicationJob;
  poster: components['schemas']['ApplicationPosterSummary'] | null;
  applicant: components['schemas']['ApplicationApplicantSummary'] | null;
};
export type ApplicationViewPage = {
  content: ApplicationView[];
  totalElements: number;
  totalPages: number;
};
export type MyApplicationsParams = Readonly<Record<string, string>>;

export type Attendance = 'PENDING' | 'ATTENDED' | 'NO_SHOW' | 'DISPUTED';
export type ScheduleView = Omit<
  ScheduleItemResponse,
  'id' | 'workDate' | 'attendance' | 'noShowFrom'
> & {
  id: number;
  workDate: string;
  attendance: Attendance;
  noShowFrom: string;
};
export type AttendanceOutcome = {
  schedule: ScheduleView;
  applicationStatus: ApplicationStatus;
  settlementId: number | null;
};
export type MarkAttendance = { scheduleId: number; attendance: 'ATTENDED' | 'NO_SHOW' };

function isAttendance(value: unknown): value is Attendance {
  return value === 'PENDING' || value === 'ATTENDED' || value === 'NO_SHOW' || value === 'DISPUTED';
}

function parseApplication(item: ApplicationItemResponse): ApplicationView {
  const { id, status, job } = item;
  if (
    typeof id !== 'number' ||
    !isApplicationStatus(status) ||
    typeof job?.id !== 'number' ||
    typeof job.title !== 'string' ||
    typeof job.firstWorkDate !== 'string' ||
    typeof job.lastWorkDate !== 'string' ||
    typeof job.dailyWage !== 'number'
  ) {
    throw new Error(
      '지원 응답에 id, status, job의 id·title·작업일·dailyWage 중 빠진 값이 있습니다.',
    );
  }
  const { id: jobId, title, firstWorkDate, lastWorkDate, dailyWage } = job;
  return {
    ...item,
    id,
    status,
    job: { id: jobId, title, firstWorkDate, lastWorkDate, dailyWage },
    poster: item.poster ?? null,
    applicant: item.applicant ?? null,
  };
}

function parseSchedule(item: ScheduleItemResponse): ScheduleView {
  const { id, workDate, attendance, noShowFrom } = item;
  if (
    typeof id !== 'number' ||
    typeof workDate !== 'string' ||
    !isAttendance(attendance) ||
    typeof noShowFrom !== 'string'
  ) {
    throw new Error('근무 응답에 id, workDate, attendance, noShowFrom 중 빠진 값이 있습니다.');
  }
  return { ...item, id, workDate, attendance, noShowFrom };
}

function parseOutcome(body: AttendanceResultResponse): AttendanceOutcome {
  if (body.schedule === undefined || !isApplicationStatus(body.applicationStatus)) {
    throw new Error('출근 처리 응답에 schedule, applicationStatus 중 빠진 값이 있습니다.');
  }
  return {
    schedule: parseSchedule(body.schedule),
    applicationStatus: body.applicationStatus,
    settlementId: body.settlementId ?? null,
  };
}

export function useMyApplications(params: MyApplicationsParams) {
  return useQuery({
    queryKey: ['applications', 'mine', params],
    queryFn: async (): Promise<ApplicationViewPage> => {
      const body = await api<ApplicationPageResponse>(
        `/api/applications/mine?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: (body.content ?? []).map(parseApplication),
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

export function useApplication(id: number) {
  return useQuery({
    queryKey: ['applications', 'detail', id],
    queryFn: async () =>
      parseApplication(await api<ApplicationItemResponse>(`/api/applications/${id}`)),
  });
}

function schedulesKey(applicationId: number): QueryKey {
  return ['schedules', applicationId];
}

export function useSchedules(applicationId: number, enabled: boolean) {
  return useQuery({
    queryKey: schedulesKey(applicationId),
    queryFn: async () =>
      (await api<ScheduleItemResponse[]>(`/api/applications/${applicationId}/schedules`)).map(
        parseSchedule,
      ),
    enabled,
  });
}

export function useMarkAttendance(applicationId: number) {
  const client = useQueryClient();
  const attended = useActionResult('출근 처리했습니다.');
  const noShow = useActionResult('노쇼 처리했습니다.');
  const keys: readonly QueryKey[] = [
    schedulesKey(applicationId),
    ['applications'],
    ['settlements'],
  ];
  return useMutation({
    mutationFn: async ({ scheduleId, attendance }: MarkAttendance) =>
      parseOutcome(
        await api<AttendanceResultResponse>(`/api/schedules/${scheduleId}/attendance`, {
          method: 'PATCH',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ attendance }),
        }),
      ),
    onSuccess: ({ schedule }, { attendance }) => {
      client.setQueryData<ScheduleView[]>(schedulesKey(applicationId), (rows) =>
        rows?.map((row) => (row.id === schedule.id ? schedule : row)),
      );
      return (attendance === 'ATTENDED' ? attended : noShow).succeeded(keys);
    },
    onError: (error) => attended.failed(error, keys),
  });
}

export type CheckIn = { scheduleId: number; code?: string };
export type Dispute = { scheduleId: number; reason: string };

function postJson(body: object | undefined): RequestInit {
  return body === undefined
    ? { method: 'POST' }
    : {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      };
}

export function useCheckIn(applicationId: number) {
  const result = useActionResult('출근을 신고했습니다.', 'form');
  const keys = [schedulesKey(applicationId)];
  return useMutation({
    mutationFn: ({ scheduleId, code }: CheckIn) =>
      api<ScheduleItemResponse>(
        `/api/schedules/${scheduleId}/check-in`,
        postJson(code === undefined || code === '' ? undefined : { code }),
      ),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useDispute(applicationId: number) {
  const result = useActionResult('이의를 제기했습니다.', 'form');
  const keys = [schedulesKey(applicationId)];
  return useMutation({
    mutationFn: ({ scheduleId, reason }: Dispute) =>
      api<ScheduleItemResponse>(`/api/schedules/${scheduleId}/dispute`, postJson({ reason })),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
