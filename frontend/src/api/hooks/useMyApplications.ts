import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import type { ApplicationStatus } from './useJobs';
import { useListQuery } from '../listQuery';

type ApplicationItemResponse = components['schemas']['ApplicationItem'];
type ApplicationPageResponse = components['schemas']['PageResponseApplicationItem'];
type ScheduleItemResponse = components['schemas']['ScheduleItem'];
type AttendanceResultResponse = components['schemas']['AttendanceResult'];

export type ApplicationView = Omit<ApplicationItemResponse, 'poster' | 'applicant'> & {
  poster: components['schemas']['ApplicationPosterSummary'] | null;
  applicant: components['schemas']['ApplicationApplicantSummary'] | null;
};
export type ApplicationViewPage = {
  content: ApplicationView[];
  totalElements: number;
  totalPages: number;
};
export type MyApplicationsParams = Readonly<Record<string, string>>;

export type Attendance = ScheduleItemResponse['attendance'];
export type ScheduleView = ScheduleItemResponse;
export type AttendanceOutcome = {
  schedule: ScheduleView;
  applicationStatus: ApplicationStatus;
  settlementId: number | null;
};
export type MarkAttendance = { scheduleId: number; attendance: 'ATTENDED' | 'NO_SHOW' };

function parseApplication(item: ApplicationItemResponse): ApplicationView {
  return { ...item, poster: item.poster ?? null, applicant: item.applicant ?? null };
}

function parseOutcome(body: AttendanceResultResponse): AttendanceOutcome {
  return {
    schedule: body.schedule,
    applicationStatus: body.applicationStatus,
    settlementId: body.settlementId ?? null,
  };
}

export function useMyApplications(params: MyApplicationsParams) {
  return useListQuery({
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
      await api<ScheduleItemResponse[]>(`/api/applications/${applicationId}/schedules`),
    enabled,
  });
}

export function useMarkAttendance(applicationId: number) {
  const client = useQueryClient();
  const attended = useActionResult('출근 처리했어요');
  const noShow = useActionResult('노쇼 처리했어요');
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
  const result = useActionResult('출근을 신고했어요', 'form');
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
  const result = useActionResult('이의를 제기했어요', 'form');
  const keys = [schedulesKey(applicationId)];
  return useMutation({
    mutationFn: ({ scheduleId, reason }: Dispute) =>
      api<ScheduleItemResponse>(`/api/schedules/${scheduleId}/dispute`, postJson({ reason })),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
