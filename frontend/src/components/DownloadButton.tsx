import { useDownload, type DownloadRequest } from '../api/hooks/useDownload';
import { Button } from './Button';

type DownloadButtonProps = {
  label: string;
  request: DownloadRequest;
  disabled?: boolean;
  onStart?: () => void;
  onError?: (error: unknown) => void;
};

export function DownloadButton({
  label,
  request,
  disabled = false,
  onStart,
  onError,
}: DownloadButtonProps) {
  const download = useDownload();
  return (
    <Button
      pending={download.isPending}
      variant="secondary"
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
