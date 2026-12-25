import { lazy, Suspense, useContext, useState, type ComponentType } from 'react';
import { Route, Routes } from 'react-router-dom';
import { AuthContext } from '../auth/AuthContext';
import { NotFound } from '../components/NotFound';
import { SkeletonRows } from '../components/Skeleton';
import { useScreenMove } from '../lib/screenMove';
import { useNotificationOpen } from '../lib/useNotificationOpen';
import { usePushSubscriptionOwnerCleanup, useServiceWorker } from '../lib/useServiceWorker';
import { AdminLayout, AdminShell } from './AdminLayout';
import { AppLayout } from './AppLayout';
import {
  GuestOnly,
  Home,
  AccountSetupGate,
  RequireAdmin,
  RequireAuth,
  RequireUser,
} from './guards';
import { AstryxProviders } from './AstryxProviders';

function page<Name extends string>(load: () => Promise<Record<Name, ComponentType>>, name: Name) {
  const Page = lazy<ComponentType>(() => load().then((module) => ({ default: module[name] })));
  return (
    <Suspense fallback={<SkeletonRows />}>
      <Page />
    </Suspense>
  );
}

const adminAccessLogsPage = page(() => import('../pages/admin'), 'AdminAccessLogsPage');
const adminBatchPage = page(() => import('../pages/admin'), 'AdminBatchPage');
const adminBlocksPage = page(() => import('../pages/admin'), 'AdminBlocksPage');
const adminCodesPage = page(() => import('../pages/admin'), 'AdminCodesPage');
const adminDashboardPage = page(() => import('../pages/admin'), 'AdminDashboardPage');
const adminJobDetailPage = page(() => import('../pages/admin'), 'AdminJobDetailPage');
const adminJobsPage = page(() => import('../pages/admin'), 'AdminJobsPage');
const adminSeekerPostsPage = page(() => import('../pages/admin'), 'AdminSeekerPostsPage');
const disputeDetailPage = page(() => import('../pages/admin'), 'DisputeDetailPage');
const disputesPage = page(() => import('../pages/admin'), 'DisputesPage');
const adminReportDetailPage = page(() => import('../pages/admin'), 'AdminReportDetailPage');
const adminReportsPage = page(() => import('../pages/admin'), 'AdminReportsPage');
const adminMemberDetailPage = page(() => import('../pages/admin'), 'AdminMemberDetailPage');
const adminMembersPage = page(() => import('../pages/admin'), 'AdminMembersPage');
const adminPushPage = page(() => import('../pages/admin'), 'AdminPushPage');
const loginPage = page(() => import('../pages/auth'), 'LoginPage');
const passwordChangePage = page(() => import('../pages/auth'), 'PasswordChangePage');
const otpSetupPage = page(() => import('../pages/auth'), 'OtpSetupPage');
const passwordResetPage = page(() => import('../pages/auth'), 'PasswordResetPage');
const signupPage = page(() => import('../pages/auth'), 'SignupPage');
const jobDetailPage = page(() => import('../pages/jobs'), 'JobDetailPage');
const jobEditPage = page(() => import('../pages/jobs'), 'JobEditPage');
const jobNewPage = page(() => import('../pages/jobs'), 'JobNewPage');
const jobSearchPage = page(() => import('../pages/jobs'), 'JobSearchPage');
const applicantsPage = page(() => import('../pages/my'), 'ApplicantsPage');
const attendancePage = page(() => import('../pages/my'), 'AttendancePage');
const favoriteWorkersPage = page(() => import('../pages/my'), 'FavoriteWorkersPage');
const myApplicationsPage = page(() => import('../pages/my'), 'MyApplicationsPage');
const myJobsPage = page(() => import('../pages/my'), 'MyJobsPage');
const myPage = page(() => import('../pages/my'), 'MyPage');
const receivedOffersPage = page(() => import('../pages/my'), 'ReceivedOffersPage');
const mySeekerPostsPage = page(() => import('../pages/my'), 'MySeekerPostsPage');
const notificationsPage = page(() => import('../pages/my'), 'NotificationsPage');
const myReportsPage = page(() => import('../pages/my'), 'MyReportsPage');
const settlementsPage = page(() => import('../pages/my'), 'SettlementsPage');
const memberProfilePage = page(() => import('../pages/members'), 'MemberProfilePage');
const seekerPostDetailPage = page(() => import('../pages/seekers'), 'SeekerPostDetailPage');
const seekerPostFormPage = page(() => import('../pages/seekers'), 'SeekerPostFormPage');
const seekerSearchPage = page(() => import('../pages/seekers'), 'SeekerSearchPage');
const reviewPage = page(() => import('../pages/review'), 'ReviewPage');

function useMemberTurn(): number {
  const auth = useContext(AuthContext);
  const memberId = auth?.status === 'member' ? (auth.me.id ?? null) : null;
  const [shown, setShown] = useState({ memberId, turn: 0 });
  if (memberId !== shown.memberId) {
    const switched = memberId !== null && shown.memberId !== null;
    setShown({ memberId, turn: switched ? shown.turn + 1 : shown.turn });
  }
  return shown.turn;
}

export function AppRoutes() {
  const memberTurn = useMemberTurn();
  useScreenMove();
  useServiceWorker();
  usePushSubscriptionOwnerCleanup();
  useNotificationOpen();
  return (
    <AstryxProviders>
      <AccountSetupGate>
        <AppRouteTable key={memberTurn} />
      </AccountSetupGate>
    </AstryxProviders>
  );
}

function AppRouteTable() {
  return (
    <Routes>
      <Route path="admin" element={<AdminShell />}>
        <Route element={<RequireAdmin />}>
          <Route element={<AdminLayout />}>
            <Route index element={adminDashboardPage} />
            <Route path="batch" element={adminBatchPage} />
            <Route path="push" element={adminPushPage} />
            <Route path="members" element={adminMembersPage} />
            <Route path="members/:id" element={adminMemberDetailPage} />
            <Route path="access-logs" element={adminAccessLogsPage} />
            <Route path="jobs" element={adminJobsPage} />
            <Route path="jobs/:id" element={adminJobDetailPage} />
            <Route path="seeker-posts" element={adminSeekerPostsPage} />
            <Route path="blocks" element={adminBlocksPage} />
            <Route path="reports" element={adminReportsPage} />
            <Route path="reports/:id" element={adminReportDetailPage} />
            <Route path="disputes" element={disputesPage} />
            <Route path="disputes/:id" element={disputeDetailPage} />
            <Route path="codes" element={adminCodesPage} />
            <Route path="*" element={<NotFound />} />
          </Route>
        </Route>
      </Route>
      <Route index element={<Home />} />
      <Route element={<AppLayout />}>
        <Route element={<GuestOnly />}>
          <Route path="login" element={loginPage} />
          <Route path="signup" element={signupPage} />
          <Route path="password-reset" element={passwordResetPage} />
        </Route>
        <Route path="jobs" element={jobSearchPage} />
        <Route path="jobs/:id" element={jobDetailPage} />
        <Route element={<RequireUser />}>
          <Route path="jobs/new" element={jobNewPage} />
          <Route path="jobs/:id/edit" element={jobEditPage} />
          <Route path="my/jobs" element={myJobsPage} />
          <Route path="my/jobs/:id/applicants" element={applicantsPage} />
          <Route path="seekers/new" element={seekerPostFormPage} />
          <Route path="seekers/:id/edit" element={seekerPostFormPage} />
          <Route path="my/seeker-posts" element={mySeekerPostsPage} />
          <Route path="my/favorites" element={favoriteWorkersPage} />
          <Route path="my/offers" element={receivedOffersPage} />
          <Route path="my/applications" element={myApplicationsPage} />
          <Route path="my/applications/:id/attendance" element={attendancePage} />
          <Route path="my/notifications" element={notificationsPage} />
          <Route path="my/reports" element={myReportsPage} />
          <Route path="my/settlements" element={settlementsPage} />
          <Route path="applications/:id/review" element={reviewPage} />
          <Route path="members/:id" element={memberProfilePage} />
        </Route>
        <Route element={<RequireAuth />}>
          <Route path="seekers" element={seekerSearchPage} />
          <Route path="seekers/:id" element={seekerPostDetailPage} />
          <Route path="my" element={myPage} />
          <Route path="password-change" element={passwordChangePage} />
        </Route>
        <Route element={<RequireAdmin />}>
          <Route path="otp-setup" element={otpSetupPage} />
        </Route>
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}
