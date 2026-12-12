import { Route, Routes } from 'react-router-dom';
import { NotFound } from '../components/NotFound';
import { LoginPage } from '../pages/auth/LoginPage';
import { SignupPage } from '../pages/auth/SignupPage';
import { AdminLayout } from './AdminLayout';
import { AppLayout } from './AppLayout';
import { GuestOnly, HomeRedirect, RequireAdmin } from './guards';

export function AppRoutes() {
  return (
    <Routes>
      <Route index element={<HomeRedirect />} />
      <Route path="admin" element={<RequireAdmin />}>
        <Route element={<AdminLayout />}>
          <Route index element={<NotFound />} />
          <Route path="*" element={<NotFound />} />
        </Route>
      </Route>
      <Route element={<AppLayout />}>
        <Route element={<GuestOnly />}>
          <Route path="login" element={<LoginPage />} />
          <Route path="signup" element={<SignupPage />} />
        </Route>
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}
