export const TRANSITION = 'transition duration-200 ease-out motion-reduce:transition-none';
export const PRESS = 'active:scale-[0.98] motion-reduce:active:scale-100';
export const LINK =
  'rounded-xl font-medium text-accent underline-offset-2 hover:underline focus-visible:ring-2 focus-visible:ring-accent';
export const LABEL = 'mb-2 block text-sm font-medium text-text-sub';
export const SURFACE_PANEL = 'rounded-3xl bg-surface px-6 py-12 text-base text-text-sub';

export function fieldClass(invalid: boolean): string {
  return [
    'block w-full rounded-xl border bg-bg px-4 text-base text-text placeholder:text-text-muted hover:bg-tint-strong focus:border-accent focus:bg-surface focus:outline-none focus:ring-2 focus:ring-accent disabled:text-text-muted disabled:hover:bg-bg',
    invalid ? 'border-danger' : 'border-transparent',
    TRANSITION,
  ].join(' ');
}
