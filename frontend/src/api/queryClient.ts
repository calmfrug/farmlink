import { MutationCache, QueryClient } from '@tanstack/react-query';
import { ApiError } from './apiError';

export const meQueryKey = ['me'] as const;
export const gradeProgressQueryKey = ['gradeProgress'] as const;
export const csrfQueryKey = ['csrf'] as const;

const CODES_KEY = 'codes';
const KEPT_ON_SESSION_CHANGE = new Set<unknown>([meQueryKey[0], csrfQueryKey[0]]);

export function isRetryable(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 0 || error.status >= 500);
}

const SEARCH_KEYS = [
  ['jobs', 'search'],
  ['seekerPosts', 'search'],
] as const;

function markSearchesOld(client: QueryClient): void {
  for (const queryKey of SEARCH_KEYS) {
    client
      .getQueryCache()
      .findAll({ queryKey })
      .forEach((query) => query.invalidate());
  }
}

export function createQueryClient(): QueryClient {
  const client: QueryClient = new QueryClient({
    mutationCache: new MutationCache({
      onSettled: () => markSearchesOld(client),
    }),
    defaultOptions: {
      queries: {
        staleTime: 0,
        retry: (failureCount, error) => failureCount < 1 && isRetryable(error),
      },
      mutations: { retry: 0, networkMode: 'always' },
    },
  });
  return client;
}

export const queryClient = createQueryClient();

export function clearSession(client: QueryClient = queryClient): void {
  client.setQueryData(meQueryKey, null);
  client.clear();
}

export function resetGuestCache(client: QueryClient): void {
  void client.resetQueries({
    predicate: ({ queryKey }) =>
      !KEPT_ON_SESSION_CHANGE.has(queryKey[0]) && queryKey[0] !== CODES_KEY,
  });
}

export function clearCacheExceptMe(client: QueryClient): void {
  client.removeQueries({ predicate: (query) => !KEPT_ON_SESSION_CHANGE.has(query.queryKey[0]) });
  client.getMutationCache().clear();
}
