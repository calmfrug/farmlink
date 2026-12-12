export type CodeGroup = 'REGION' | 'CROP' | 'WORK_TYPE' | 'REPORT_REASON';

export function isEditableGroup(_group: CodeGroup): boolean {
  return true;
}
