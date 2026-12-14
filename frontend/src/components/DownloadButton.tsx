import { useDownload, type DownloadRequest } from '../api/hooks/useDownload';
import { Button } from './Button';

type DownloadButtonProps = {
  label: string;
  request: DownloadRequest;
  disabled?: boolean;
  size?: 'sm' | 'md';
  onStart?: () => void;
  onError?: (error: unknown) => void;
};

export function DownloadButton({
  label,
  request,
  disabled = false,
  size = 'md',
  onStart,
  onError,
}: DownloadButtonProps) {
  const download = useDownload();
  return (
    <Button
      pending={download.isPending}
      variant="secondary"
      size={size}
      disabled={disabled || download.isPending}
      onClick={() => {
        onStart?.();
        download.mutate(request, onError === undefined ? {} : { onError });
      }}
    >
      {label}
    </Button>
  );
}
