import { QueryClientProvider } from '@tanstack/react-query';
import { useState } from 'react';
import { RouterProvider, createBrowserRouter } from 'react-router-dom';
import { queryClient } from './api/queryClient';
import { AuthProvider } from './auth/AuthContext';
import { ToastProvider } from './components/Toast';
import { AppRoutes } from './routes/AppRoutes';
import { AstryxLocale } from './routes/AstryxProviders';
import { LoadError } from './routes/LoadError';

export default function App() {
  const [router] = useState(() =>
    createBrowserRouter([{ path: '*', element: <AppRoutes />, errorElement: <LoadError /> }]),
  );
  return (
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <AstryxLocale>
          <ToastProvider>
            <RouterProvider router={router} useTransitions={false} />
          </ToastProvider>
        </AstryxLocale>
      </AuthProvider>
    </QueryClientProvider>
  );
}
