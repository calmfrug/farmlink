export type ToastTone = 'info' | 'error';

type GlassToastProps = { message: string; tone: ToastTone; onClose: () => void };

const TONE: Record<ToastTone, string> = { info: '', error: 'ring-1 ring-danger' };

export function GlassToast({ message, tone, onClose }: GlassToastProps) {
  return (
    <div
      role={tone === 'error' ? 'alert' : 'status'}
      className={`glass-strong flex items-center gap-4 rounded-3xl px-5 py-4 text-sm font-medium text-text ${TONE[tone]}`.trim()}
    >
      <p className="flex-1">{message}</p>
      <button
        type="button"
        onClick={onClose}
        className="rounded-xl px-2 text-text-sub hover:bg-tint focus-visible:ring-2 focus-visible:ring-accent"
      >
        닫기
      </button>
    </div>
  );
}
