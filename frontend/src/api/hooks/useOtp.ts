import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, api } from '../client';
import { meQueryKey } from '../queryClient';
import type { components } from '../schema';

export type OtpSetup = components['schemas']['OtpSetup'];
export type OtpConfirmRequest = components['schemas']['OtpConfirmRequest'];

export const otpSetupQueryKey = ['otpSetup'] as const;

export function useOtpSetup(enabled: boolean) {
  return useQuery({
    queryKey: otpSetupQueryKey,
    enabled,
    queryFn: () => api<OtpSetup>('/api/admin/otp', { method: 'POST' }),
    staleTime: Infinity,
    gcTime: 0,
  });
}

export function useConfirmOtp() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (body: OtpConfirmRequest) =>
      api<null>('/api/admin/otp/confirm', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }),
    onSuccess: () => client.invalidateQueries({ queryKey: meQueryKey }),
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'INVALID_STATE') {
        void client.invalidateQueries({ queryKey: meQueryKey });
      }
    },
  });
}
