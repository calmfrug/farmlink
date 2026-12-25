import { afterEach, expect, test, vi } from 'vitest';
import { shrinkPhoto } from './shrinkPhoto';

const photo = (type = 'image/jpeg') => new File([new Uint8Array(1000)], '밭.jpg', { type });

function browserDraws(width: number, height: number, result: Blob | null) {
  const close = vi.fn();
  const drawImage = vi.fn();
  vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue({ width, height, close }));
  Object.defineProperty(HTMLCanvasElement.prototype, 'getContext', {
    configurable: true,
    value: () => ({ drawImage }),
  });
  vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation((callback) =>
    callback(result),
  );
  return { close, drawImage };
}

const jpeg = (size: number, type = 'image/jpeg') => new Blob([new Uint8Array(size)], { type });

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

test('[JOB-02] 긴 변이 1,600px을 넘는 사진은 비율을 지켜 1,600px로 줄이고 이름과 형식을 유지한다', async () => {
  const { close, drawImage } = browserDraws(3000, 4000, jpeg(300));

  const file = photo();

  const result = await shrinkPhoto(file);

  expect(createImageBitmap).toHaveBeenCalledWith(file, { imageOrientation: 'from-image' });

  expect(drawImage).toHaveBeenCalledWith(expect.anything(), 0, 0, 1200, 1600);
  expect(result.size).toBe(300);
  expect(result.name).toBe('밭.jpg');
  expect(result.type).toBe('image/jpeg');
  expect(close).toHaveBeenCalledOnce();
});

test('[JOB-02] 긴 변이 1,600px 이하인 사진은 그대로 올린다', async () => {
  const { drawImage } = browserDraws(1600, 1200, jpeg(300));
  const file = photo();

  expect(await shrinkPhoto(file)).toBe(file);
  expect(drawImage).not.toHaveBeenCalled();
});

test.each([
  ['줄인 결과가 원본보다 작지 않으면', jpeg(1000)],
  ['브라우저가 다른 형식으로 만들면', jpeg(300, 'image/png')],
  ['브라우저가 결과를 만들지 못하면', null],
])('[JOB-02] %s 원본을 올린다', async (_name, result) => {
  browserDraws(4000, 3000, result);
  const file = photo();

  expect(await shrinkPhoto(file)).toBe(file);
});

test('[JOB-02] 브라우저가 읽지 못한 사진은 원본을 올린다', async () => {
  vi.stubGlobal('createImageBitmap', vi.fn().mockRejectedValue(new Error('decode')));
  const file = photo();

  expect(await shrinkPhoto(file)).toBe(file);
});

test('[JOB-02] 사진 형식이 아닌 파일은 읽지 않고 그대로 올린다', async () => {
  const { drawImage } = browserDraws(4000, 3000, jpeg(300));
  const file = photo('image/gif');

  expect(await shrinkPhoto(file)).toBe(file);
  expect(drawImage).not.toHaveBeenCalled();
});
