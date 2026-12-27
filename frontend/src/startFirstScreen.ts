import { LANDING_PHOTO } from './pages/home/landingPhotoSource';

export function startFirstScreen(pathname: string): void {
  if (pathname === '/') {
    const link = document.createElement('link');
    link.rel = 'preload';
    link.as = 'image';
    link.type = LANDING_PHOTO.type;
    link.imageSrcset = LANDING_PHOTO.srcSet;
    link.imageSizes = LANDING_PHOTO.sizes;
    link.fetchPriority = 'high';
    document.head.append(link);
  }
  if (pathname === '/jobs') {
    import('./pages/jobs').catch(() => undefined);
  }
}

startFirstScreen(window.location.pathname);
