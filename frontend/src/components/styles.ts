export const TRANSITION = 'transition duration-200 ease-out motion-reduce:transition-none';
export const LINK =
  'rounded-xl font-medium text-accent underline-offset-2 hover:underline focus-visible:ring-2 focus-visible:ring-accent';
export const LABEL = 'mb-2 block p-0 text-base text-fg-neutral';
export const SURFACE_PANEL = 'rounded-3xl bg-surface px-6 py-12 text-base text-text-sub';

export function fieldClass(invalid: boolean): string {
  return [
    'block w-full rounded-xl border bg-bg px-4 text-base text-text placeholder:text-text-muted hover:bg-tint-strong focus:border-accent focus:bg-surface focus:outline-none focus:ring-2 focus:ring-accent disabled:text-text-muted disabled:hover:bg-bg',
    invalid ? 'border-danger' : 'border-transparent',
    TRANSITION,
  ].join(' ');
}

export const CARD_BASE = 'flex flex-col rounded-2xl bg-bg-layer-default p-5';
export const CARD = `${CARD_BASE} gap-3`;
export const PAGE = 'mx-auto flex w-full flex-col gap-6 pb-12 pt-6 md:pb-16 md:pt-10';
export const FORM_PAGE = `${PAGE} max-w-[560px]`;
export const SECTIONS = 'flex flex-col gap-10';
