import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type JobOffer = components['schemas']['JobOfferItem'];
export function useReceivedOffers(params: QueryValues<'/api/offers/received'>) {
  return useListQuery({
    queryKey: ['offers', 'received', params],
    queryFn: ({ signal }) => api('GET', '/api/offers/received', { query: params, signal }),
  });
}

export function useJobOffers(jobId: number, params: QueryValues<'/api/jobs/{id}/offers'>) {
  return useListQuery({
    queryKey: ['offers', 'byJob', jobId, params],
    queryFn: ({ signal }) =>
      api('GET', '/api/jobs/{id}/offers', { path: { id: jobId }, query: params, signal }),
  });
}

const OFFER_KEYS: readonly QueryKey[] = [['offers']];
const ACCEPT_KEYS: readonly QueryKey[] = [['offers'], ['applications'], ['jobs']];

function postOffer(offerId: number, action: 'accept' | 'decline' | 'cancel') {
  return api('POST', `/api/offers/{id}/${action}`, { path: { id: offerId } });
}

export function useAcceptOffer() {
  const result = useActionResult('제안을 수락했어요. 근무가 확정됐어요.', 'action', {}, [
    'HEADCOUNT_FULL',
    'SCHEDULE_CONFLICT',
    'DUPLICATE',
    'INVALID_STATE',
  ]);
  return useMutation({
    mutationFn: (offerId: number) => postOffer(offerId, 'accept'),
    onSuccess: () => result.succeeded(ACCEPT_KEYS),
    onError: (error) => result.failed(error, ACCEPT_KEYS),
  });
}

export function useDeclineOffer() {
  const result = useActionResult('제안을 거절했어요');
  return useMutation({
    mutationFn: (offerId: number) => postOffer(offerId, 'decline'),
    onSuccess: () => result.succeeded(OFFER_KEYS),
    onError: (error) => result.failed(error, OFFER_KEYS),
  });
}

export function useCancelOffer() {
  const result = useActionResult('제안을 철회했어요');
  return useMutation({
    mutationFn: (offerId: number) => postOffer(offerId, 'cancel'),
    onSuccess: () => result.succeeded(OFFER_KEYS),
    onError: (error) => result.failed(error, OFFER_KEYS),
  });
}
