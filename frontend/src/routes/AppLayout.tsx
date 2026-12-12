import { Outlet } from 'react-router-dom';
import { TopBar } from './TopBar';

export function AppLayout() {
  return (
    <>
      <TopBar />
      <main className="mx-auto max-w-5xl px-4 sm:px-6">
        <Outlet />
      </main>
    </>
  );
}
