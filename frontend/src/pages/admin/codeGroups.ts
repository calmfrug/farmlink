import type { CodeGroup } from '../../api/hooks/useCodes';

export const CODE_GROUPS: Readonly<Record<CodeGroup, string>> = {
  REGION: '지역',
  CROP: '작물',
  WORK_TYPE: '작업 종류',
  REPORT_REASON: '신고 사유',
};

export function isEditableGroup(group: CodeGroup): boolean {
  return group !== 'REPORT_REASON';
}
