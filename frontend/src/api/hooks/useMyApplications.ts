import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ScheduleItemResponse = components['schemas']['ScheduleItem'];
export type ApplicationView = components['schemas']['ApplicationItem'];

export type Attendance = ScheduleItemResponse['attendance'];
export type ScheduleView = ScheduleItemResponse;
export type MarkAttendance = { scheduleId: number; attendance: 'ATTENDED' | 'NO_SHOW' };

export function useMyApplications(params: QueryValues<'/api/applications/mine'>) {
  return useListQuery({
    queryKey: ['applications', 'mine', params],
    queryFn: ({ signal }) => api('GET', '/api/applications/mine', { query: params, signal }),
  });
}

const TODAY_WORK_KEY: QueryKey = ['applications', 'today'];

export function useTodayWork() {
  return useQuery({
    queryKey: TODAY_WORK_KEY,
    queryFn: ({ signal }) => api('GET', '/api/applications/mine/today', { signal }),
  });
}

export function useApplication(id: number) {
  return useQuery({
    queryKey: ['applications', 'detail', id],
    queryFn: ({ signal }) => api('GET', '/api/applications/{id}', { path: { id }, signal }),
  });
}

function schedulesKey(applicationId: number): QueryKey {
  return ['schedules', applicationId];
}

export function useSchedules(applicationId: number, enabled: boolean) {
  return useQuery({
    queryKey: schedulesKey(applicationId),
    queryFn: async ({ signal }) =>
      await api('GET', '/api/applications/{id}/schedules', { path: { id: applicationId }, signal }),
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
      api('PATCH', '/api/schedules/{id}/attendance', {
        path: { id: scheduleId },
        body: { attendance },
      }),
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
  const keys = [schedulesKey(applicationId), TODAY_WORK_KEY];
  return useMutation({
    mutationFn: ({ scheduleId, code }: CheckIn) =>
      api('POST', '/api/schedules/{id}/check-in', {
        path: { id: scheduleId },
        body: code === undefined || code === '' ? {} : { code },
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useDispute(applicationId: number) {
  const result = useActionResult('이의를 제기했어요', 'form');
  const keys = [schedulesKey(applicationId), TODAY_WORK_KEY];
  return useMutation({
    mutationFn: ({ scheduleId, reason }: Dispute) =>
      api('POST', '/api/schedules/{id}/dispute', { path: { id: scheduleId }, body: { reason } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
