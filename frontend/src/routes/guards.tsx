import { Navigate, Outlet, useLocation, useSearchParams } from 'react-router-dom';
import type { MemberType } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { AreaError } from '../components/AreaError';
import { Forbidden } from '../components/Forbidden';
import { SkeletonRows } from '../components/Skeleton';
import { LandingPage } from '../pages/home/LandingPage';
import { homePath, safeNext } from './safeNext';

function MemberGate({ allow }: { allow: MemberType | 'any' }) {
  const auth = useAuth();
  const location = useLocation();
  switch (auth.status) {
    case 'loading':
      return <SkeletonRows />;
    case 'error':
      return <AreaError error={auth.error} onRetry={auth.retry} />;
    case 'guest': {
      const next = encodeURIComponent(location.pathname + location.search);
      return <Navigate replace to={`/login?next=${next}`} />;
    }
    case 'member':
      if (allow === 'any' || auth.me.memberType === allow) {
        return <Outlet />;
      }
      return <Forbidden home={auth.me.memberType === 'ADMIN' ? 'admin' : 'user'} />;
  }
}

export function RequireUser() {
  return <MemberGate allow="USER" />;
}

export function RequireAuth() {
  return <MemberGate allow="any" />;
}

export function RequireAdmin() {
  return <MemberGate allow="ADMIN" />;
}

export function GuestOnly() {
  const auth = useAuth();
  const [params] = useSearchParams();
  switch (auth.status) {
    case 'loading':
      return <SkeletonRows />;
    case 'error':
      return <AreaError error={auth.error} onRetry={auth.retry} />;
    case 'guest':
      return <Outlet />;
    case 'member':
      return <Navigate replace to={safeNext(params.get('next'), homePath(auth.me))} />;
  }
}

export function HomeRedirect() {
  const auth = useAuth();
  switch (auth.status) {
    case 'loading':
      return (
        <main className="mx-auto max-w-5xl px-4 pt-10 sm:px-6">
          <SkeletonRows />
        </main>
      );
    case 'error':
    case 'guest':
      return <LandingPage />;
    case 'member':
      return <Navigate replace to={homePath(auth.me)} />;
  }
}
