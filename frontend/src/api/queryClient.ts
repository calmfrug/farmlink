import { QueryClient } from '@tanstack/react-query';

export const meQueryKey = ['me'] as const;

export function createQueryClient(): QueryClient {
  return new QueryClient();
}

export const queryClient = createQueryClient();

export function clearSession(client: QueryClient = queryClient): void {
  client.clear();
}
