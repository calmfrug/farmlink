import { Outlet } from 'react-router-dom';
import { useAuth } from '../auth/useAuth';
import { AdminFrame } from './AdminFrame';
import { AppFrame } from './AppFrame';

export function AdminShell() {
  const auth = useAuth();
  const isDenied =
    auth.status === 'guest' || (auth.status === 'member' && auth.me.memberType !== 'ADMIN');
  if (isDenied) {
    return (
      <AppFrame>
        <Outlet />
      </AppFrame>
    );
  }
  return (
    <AdminFrame me={auth.status === 'member' ? auth.me : null}>
      <Outlet />
    </AdminFrame>
  );
}

export function AdminLayout() {
  return <Outlet />;
}
