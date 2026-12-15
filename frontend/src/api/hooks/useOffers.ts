import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type JobOfferItemResponse = components['schemas']['JobOfferItem'];
type JobOfferPageResponse = components['schemas']['PageResponseJobOfferItem'];

export type JobOffer = JobOfferItemResponse;
export type JobOfferPage = { content: JobOffer[]; totalElements: number; totalPages: number };
export type OffersParams = Readonly<Record<string, string>>;

async function fetchOffers(path: string, params: OffersParams): Promise<JobOfferPage> {
  const body = await api<JobOfferPageResponse>(`${path}?${new URLSearchParams(params).toString()}`);
  return {
    content: body.content ?? [],
    totalElements: body.totalElements ?? 0,
    totalPages: body.totalPages ?? 0,
  };
}

export function useReceivedOffers(params: OffersParams) {
  return useListQuery({
    queryKey: ['offers', 'received', params],
    queryFn: () => fetchOffers('/api/offers/received', params),
  });
}

export function useJobOffers(jobId: number, params: OffersParams) {
  return useListQuery({
    queryKey: ['offers', 'byJob', jobId, params],
    queryFn: () => fetchOffers(`/api/jobs/${jobId}/offers`, params),
  });
}

const OFFER_KEYS: readonly QueryKey[] = [['offers']];
const ACCEPT_KEYS: readonly QueryKey[] = [['offers'], ['applications'], ['jobs']];

function postOffer(offerId: number, action: 'accept' | 'decline' | 'cancel') {
  return api<unknown>(`/api/offers/${offerId}/${action}`, { method: 'POST' });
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
