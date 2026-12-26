import type { CodeGroup } from '../api/hooks/useCodes';
import type { components } from '../api/schema';
import { json, type ApiHandler } from './session';

export function withFailingCodes(failing: Set<string>, handle: ApiHandler): ApiHandler {
  return (request) => {
    const code = /^\/api\/codes\/(\w+)$/.exec(request.url)?.[1];
    return code !== undefined && failing.has(code)
      ? Promise.resolve(json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] }))
      : handle(request);
  };
}

export function codeItem(groupCode: CodeGroup, code: string, codeName: string) {
  return {
    groupCode,
    code,
    codeName,
    sortOrder: 1,
    useYn: 'Y',
  } satisfies components['schemas']['CodeItem'];
}
