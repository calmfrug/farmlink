import { describe, expect, it } from 'vitest';
import manifestSource from '../../public/manifest.webmanifest?raw';

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}

describe('manifest.webmanifest', () => {
  it('[NOT-07] Given 빌드 전 manifest.webmanifest, When 읽음, Then display는 standalone이고 start_url은 /이며 192·512 아이콘 파일이 있다', () => {
    const manifest: unknown = JSON.parse(manifestSource);
    const icons = isRecord(manifest) && Array.isArray(manifest.icons) ? manifest.icons : [];
    const sources = icons.filter(isRecord).map((icon) => icon.src);
    const builtIcons = Object.keys(import.meta.glob('../../public/icons/*.png')).map((path) =>
      path.replace('../../public', ''),
    );

    expect(isRecord(manifest) ? manifest.display : undefined).toBe('standalone');
    expect(isRecord(manifest) ? manifest.start_url : undefined).toBe('/');
    expect(sources).toContain('/icons/icon-192.png');
    expect(sources).toContain('/icons/icon-512.png');
    for (const source of sources) {
      expect(builtIcons).toContain(source);
    }
  });
});
