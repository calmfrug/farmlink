import { Route, Routes } from 'react-router-dom';
import { NotFound } from '../components/NotFound';
import { AdminBatchPage } from '../pages/admin/AdminBatchPage';
import { AdminBlocksPage } from '../pages/admin/AdminBlocksPage';
import { AdminCodesPage } from '../pages/admin/AdminCodesPage';
import { AdminDashboardPage } from '../pages/admin/AdminDashboardPage';
import { AdminJobDetailPage } from '../pages/admin/AdminJobDetailPage';
import { AdminJobsPage } from '../pages/admin/AdminJobsPage';
import { AdminSeekerPostsPage } from '../pages/admin/AdminSeekerPostsPage';
import { DisputeDetailPage } from '../pages/admin/DisputeDetailPage';
import { DisputesPage } from '../pages/admin/DisputesPage';
import { AdminReportDetailPage } from '../pages/admin/AdminReportDetailPage';
import { AdminReportsPage } from '../pages/admin/AdminReportsPage';
import { AdminMemberDetailPage } from '../pages/admin/AdminMemberDetailPage';
import { AdminMembersPage } from '../pages/admin/AdminMembersPage';
import { LoginPage } from '../pages/auth/LoginPage';
import { PasswordResetPage } from '../pages/auth/PasswordResetPage';
import { SignupPage } from '../pages/auth/SignupPage';
import { JobDetailPage } from '../pages/jobs/JobDetailPage';
import { JobEditPage } from '../pages/jobs/JobEditPage';
import { JobNewPage } from '../pages/jobs/JobNewPage';
import { JobSearchPage } from '../pages/jobs/JobSearchPage';
import { ApplicantsPage } from '../pages/my/ApplicantsPage';
import { AttendancePage } from '../pages/my/AttendancePage';
import { MyApplicationsPage } from '../pages/my/MyApplicationsPage';
import { MyJobsPage } from '../pages/my/MyJobsPage';
import { MyPage } from '../pages/my/MyPage';
import { ReceivedOffersPage } from '../pages/my/ReceivedOffersPage';
import { MySeekerPostsPage } from '../pages/my/MySeekerPostsPage';
import { NotificationsPage } from '../pages/my/NotificationsPage';
import { MyReportsPage } from '../pages/my/MyReportsPage';
import { SettlementsPage } from '../pages/my/SettlementsPage';
import { MemberProfilePage } from '../pages/members/MemberProfilePage';
import { SeekerPostDetailPage } from '../pages/seekers/SeekerPostDetailPage';
import { SeekerPostFormPage } from '../pages/seekers/SeekerPostFormPage';
import { SeekerSearchPage } from '../pages/seekers/SeekerSearchPage';
import { ReviewPage } from '../pages/review/ReviewPage';
import { AdminLayout, AdminShell } from './AdminLayout';
import { AppLayout } from './AppLayout';
import { GuestOnly, Home, RequireAdmin, RequireAuth, RequireUser } from './guards';
import { AstryxProviders } from './AstryxProviders';

export function AppRoutes() {
  return (
    <AstryxProviders>
      <AppRouteTable />
    </AstryxProviders>
  );
}

function AppRouteTable() {
  return (
    <Routes>
      <Route path="admin" element={<AdminShell />}>
        <Route element={<RequireAdmin />}>
          <Route element={<AdminLayout />}>
            <Route index element={<AdminDashboardPage />} />
            <Route path="batch" element={<AdminBatchPage />} />
            <Route path="members" element={<AdminMembersPage />} />
            <Route path="members/:id" element={<AdminMemberDetailPage />} />
            <Route path="jobs" element={<AdminJobsPage />} />
            <Route path="jobs/:id" element={<AdminJobDetailPage />} />
            <Route path="seeker-posts" element={<AdminSeekerPostsPage />} />
            <Route path="blocks" element={<AdminBlocksPage />} />
            <Route path="reports" element={<AdminReportsPage />} />
            <Route path="reports/:id" element={<AdminReportDetailPage />} />
            <Route path="disputes" element={<DisputesPage />} />
            <Route path="disputes/:id" element={<DisputeDetailPage />} />
            <Route path="codes" element={<AdminCodesPage />} />
            <Route path="*" element={<NotFound />} />
          </Route>
        </Route>
      </Route>
      <Route index element={<Home />} />
      <Route element={<AppLayout />}>
        <Route element={<GuestOnly />}>
          <Route path="login" element={<LoginPage />} />
          <Route path="signup" element={<SignupPage />} />
          <Route path="password-reset" element={<PasswordResetPage />} />
        </Route>
        <Route path="jobs" element={<JobSearchPage />} />
        <Route path="jobs/:id" element={<JobDetailPage />} />
        <Route element={<RequireUser />}>
          <Route path="jobs/new" element={<JobNewPage />} />
          <Route path="jobs/:id/edit" element={<JobEditPage />} />
          <Route path="my/jobs" element={<MyJobsPage />} />
          <Route path="my/jobs/:id/applicants" element={<ApplicantsPage />} />
          <Route path="seekers/new" element={<SeekerPostFormPage />} />
          <Route path="seekers/:id/edit" element={<SeekerPostFormPage />} />
          <Route path="my/seeker-posts" element={<MySeekerPostsPage />} />
          <Route path="my/offers" element={<ReceivedOffersPage />} />
          <Route path="my/applications" element={<MyApplicationsPage />} />
          <Route path="my/applications/:id/attendance" element={<AttendancePage />} />
          <Route path="my/notifications" element={<NotificationsPage />} />
          <Route path="my/reports" element={<MyReportsPage />} />
          <Route path="my/settlements" element={<SettlementsPage />} />
          <Route path="applications/:id/review" element={<ReviewPage />} />
          <Route path="members/:id" element={<MemberProfilePage />} />
        </Route>
        <Route element={<RequireAuth />}>
          <Route path="seekers" element={<SeekerSearchPage />} />
          <Route path="seekers/:id" element={<SeekerPostDetailPage />} />
          <Route path="my" element={<MyPage />} />
        </Route>
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}
