import type { ReactNode } from 'react';
import { Navigate, Outlet, useLocation, useSearchParams } from 'react-router-dom';
import type { Me, MemberType } from '../auth/AuthContext';
import { useAuth } from '../auth/useAuth';
import { AreaError } from '../components/AreaError';
import { Forbidden } from '../components/Forbidden';
import { SkeletonRows } from '../components/Skeleton';
import { LandingPage } from '../pages/home/LandingPage';
import { homePath, OTP_SETUP_PATH, PASSWORD_CHANGE_PATH, safeNext } from './safeNext';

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

function setupPathOf(me: Me): string | null {
  if (me.passwordChangeRequired === true) {
    return PASSWORD_CHANGE_PATH;
  }
  return me.otpSetupRequired === true ? OTP_SETUP_PATH : null;
}

export function AccountSetupGate({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const { pathname } = useLocation();
  const setupPath = auth.status === 'member' ? setupPathOf(auth.me) : null;
  if (setupPath !== null && pathname !== setupPath) {
    return <Navigate replace to={setupPath} />;
  }
  return children;
}

export function Home() {
  return <LandingPage />;
}
