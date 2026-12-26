import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api, jsonRequest } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ScheduleItemResponse = components['schemas']['ScheduleItem'];
export type ApplicationView = components['schemas']['ApplicationItem'];
export type ApplicationViewPage = components['schemas']['PageResponseApplicationItem'];
export type MyApplicationsParams = Readonly<Record<string, string>>;

export type Attendance = ScheduleItemResponse['attendance'];
export type ScheduleView = ScheduleItemResponse;
export type AttendanceOutcome = components['schemas']['AttendanceResult'];
export type MarkAttendance = { scheduleId: number; attendance: 'ATTENDED' | 'NO_SHOW' };

export function useMyApplications(params: MyApplicationsParams) {
  return useListQuery({
    queryKey: ['applications', 'mine', params],
    queryFn: () =>
      api<ApplicationViewPage>(`/api/applications/mine?${new URLSearchParams(params).toString()}`),
  });
}

export function useApplication(id: number) {
  return useQuery({
    queryKey: ['applications', 'detail', id],
    queryFn: () => api<ApplicationView>(`/api/applications/${id}`),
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
    mutationFn: ({ scheduleId, attendance }: MarkAttendance) =>
      api<AttendanceOutcome>(
        `/api/schedules/${scheduleId}/attendance`,
        jsonRequest('PATCH', { attendance }),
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

export function useCheckIn(applicationId: number) {
  const result = useActionResult('출근을 신고했어요', 'form');
  const keys = [schedulesKey(applicationId)];
  return useMutation({
    mutationFn: ({ scheduleId, code }: CheckIn) =>
      api<ScheduleItemResponse>(
        `/api/schedules/${scheduleId}/check-in`,
        jsonRequest('POST', code === undefined || code === '' ? {} : { code }),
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
      api<ScheduleItemResponse>(
        `/api/schedules/${scheduleId}/dispute`,
        jsonRequest('POST', { reason }),
      ),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
