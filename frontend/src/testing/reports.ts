import { json, type ApiHandler } from './session';
import type { components } from '../api/schema';
import { codeItem } from './codes';

export type SentReport = { method: string; url: string; body: unknown };

export const REPORT_REASONS = [
  codeItem('REPORT_REASON', 'NO_SHOW', '노쇼'),
  codeItem('REPORT_REASON', 'ABUSE', '폭언'),
  codeItem('REPORT_REASON', 'BAD_POST', '부적절한 글'),
  codeItem('REPORT_REASON', 'ETC', '기타'),
] satisfies components['schemas']['CodeItem'][];

export const REPORT_CONTENT = '약속한 시간에 나타나지 않았습니다.';

const REPORT = {
  id: 1,
  reasonType: 'NO_SHOW',
  reasonName: '노쇼',
  content: REPORT_CONTENT,
  status: 'RECEIVED',
  createdAt: '2026-12-01T09:00:00+09:00',
  target: { id: 12, name: '김농부' },
} satisfies components['schemas']['ReportItem'];

export function withReportApi(
  handle: ApiHandler,
  sent: SentReport[],
  create: () => Response = () => json(201, REPORT),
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
