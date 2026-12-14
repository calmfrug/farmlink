import { json, type ApiHandler } from './session';

export type SentReport = { method: string; url: string; body: unknown };

export const REPORT_REASONS = [
  { code: 'NO_SHOW', codeName: '노쇼' },
  { code: 'ABUSE', codeName: '폭언' },
  { code: 'BAD_POST', codeName: '부적절한 글' },
  { code: 'ETC', codeName: '기타' },
];

export const REPORT_CONTENT = '약속한 시간에 나타나지 않았습니다.';

export function withReportApi(
  handle: ApiHandler,
  sent: SentReport[],
  create: () => Response = () => json(201, {}),
  reasons: () => Response = () => json(200, REPORT_REASONS),
): ApiHandler {
  return (request) => {
    if (request.method === 'GET' && request.url === '/api/codes/REPORT_REASON') {
      return Promise.resolve(reasons());
    }
    if (request.method === 'POST' && request.url === '/api/reports') {
      sent.push(request);
      return Promise.resolve(create());
    }
    return handle(request);
  };
}
