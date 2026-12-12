import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { REVOKE_DELAY_MS, saveFile } from './saveFile';

describe('saveFile', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:x');
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('[ADM-03] Given Blob과 파일 이름, When saveFile, Then click 직후에는 object URL을 해제하지 않고 지연 뒤에 해제한다', () => {
    const revoke = vi.spyOn(URL, 'revokeObjectURL');

    saveFile({ blob: new Blob(['x']), filename: 'a.xlsx' });

    expect(revoke).not.toHaveBeenCalled();
    vi.advanceTimersByTime(REVOKE_DELAY_MS);
    expect(revoke).toHaveBeenCalledExactlyOnceWith('blob:x');
  });
});
