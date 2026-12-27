export function startFirstScreen(pathname: string): void {
  if (pathname === '/jobs') {
    import('./pages/jobs').catch(() => undefined);
  }
}

startFirstScreen(window.location.pathname);
