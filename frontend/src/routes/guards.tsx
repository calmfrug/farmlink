import type { ReactNode } from 'react';
import { Navigate, Outlet, useLocation, useSearchParams } from 'react-router-dom';
import type { MemberType } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { AreaError } from '../components/AreaError';
import { Forbidden } from '../components/Forbidden';
import { SkeletonRows } from '../components/Skeleton';
import { LandingPage } from '../pages/home/LandingPage';
import { homePath, PASSWORD_CHANGE_PATH, safeNext } from './safeNext';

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

export function PasswordChangeGate({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const { pathname } = useLocation();
  if (
    auth.status === 'member' &&
    auth.me.passwordChangeRequired === true &&
    pathname !== PASSWORD_CHANGE_PATH
  ) {
    return <Navigate replace to={PASSWORD_CHANGE_PATH} />;
  }
  return children;
}

export function Home() {
  return <LandingPage />;
}
