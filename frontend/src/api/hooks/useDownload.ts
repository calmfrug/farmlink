import { useMutation } from '@tanstack/react-query';
import { saveFile } from '../../lib/saveFile';
import { download, type ExcelPath } from '../client';
import type { QueryValues } from '../paths';
import { useActionResult } from './useApplications';

export type DownloadRequest = {
  [P in ExcelPath]: { path: P; params: QueryValues<P> };
}[ExcelPath];

export function useDownload() {
  const result = useActionResult(null);
  return useMutation({
    mutationFn: async ({ path, params }: DownloadRequest) => {
      saveFile(await download(path, params));
    },
    onError: (error) => result.failed(error, []),
  });
}
