import { describe, expect, it } from 'vitest';
import { isEditableGroup } from './codeGroups';

describe('공통코드 그룹 편집 가능 판정', () => {
  it.each(['REGION', 'CROP', 'WORK_TYPE'] as const)(
    '[ADM-01] Given group %s, When 렌더, Then [추가] 입력 줄과 행 [수정]이 보인다',
    (group) => {
      expect(isEditableGroup(group)).toBe(true);
    },
  );

  it('[ADM-01] Given group REPORT_REASON, When 렌더, Then [추가]와 [수정]이 없다', () => {
    expect(isEditableGroup('REPORT_REASON')).toBe(false);
  });
});
