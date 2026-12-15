import { useToast } from '../components/Toast';
import { errorView } from '../lib/errors';
import { useAuth } from './useAuth';

export function useLogout() {
  const auth = useAuth();
  const toast = useToast();

  function logout(): void {
    auth.logout.mutate(undefined, {
      onError: (error) => toast.show(errorView(error, 'action').message, 'error'),
    });
  }

  return { logout, pending: auth.logout.isPending };
}
