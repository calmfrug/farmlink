import { describe, expect, it } from 'vitest';
import indexHtml from '../../index.html?raw';
import favicon from '../../public/favicon.svg?raw';
import manifestSource from '../../public/manifest.webmanifest?raw';
import theme from '../theme?raw';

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

  it('(ID 없음) Given 테마의 강조색, When 매니페스트, index.html, favicon을 읽음, Then 모두 같은 색이다', () => {
    const green = /'--color-accent': \['(#[0-9a-f]{6})'/.exec(theme)?.[1];
    const manifest: unknown = JSON.parse(manifestSource);

    expect(green).toBeDefined();
    expect(isRecord(manifest) ? manifest.theme_color : undefined).toBe(green);
    expect(indexHtml).toContain(`<meta name="theme-color" content="${green}" />`);
    expect(favicon).toContain(`fill="${green}"`);
  });

  it('(ID 없음) Given 화면 바탕색, When 매니페스트를 읽음, Then 앱을 여는 동안의 바탕이 같은 색이다', () => {
    const page = /'--color-background-body': \['(#[0-9a-f]{6})'/.exec(theme)?.[1];
    const manifest: unknown = JSON.parse(manifestSource);

    expect(page).toBeDefined();
    expect(isRecord(manifest) ? manifest.background_color : undefined).toBe(page);
  });
});
