export type CropWork = { work: '수확' | '심기'; start: number; end: number };
export type CropBar = { work: CropWork['work']; start: number; end: number };
export type Crop = { name: string; works: readonly CropWork[]; bars: readonly CropBar[] };

export function includesMonth(start: number, end: number, month: number): boolean {
  if (start <= end) {
    return month >= start && month <= end;
  }
  return month >= start || month <= end;
}

function barsOf(works: readonly CropWork[]): readonly CropBar[] {
  return works
    .flatMap((work) => {
      if (work.start <= work.end) {
        return [{ work: work.work, start: work.start, end: work.end }];
      }
      return [
        { work: work.work, start: work.start, end: 12 },
        { work: work.work, start: 1, end: work.end },
      ];
    })
    .sort((a, b) => a.start - b.start);
}

function crop(name: string, works: readonly CropWork[]): Crop {
  return { name, works, bars: barsOf(works) };
}

export const CROPS: readonly Crop[] = [
  crop('감귤', [{ work: '수확', start: 10, end: 12 }]),
  crop('딸기', [{ work: '수확', start: 12, end: 5 }]),
  crop('마늘', [
    { work: '수확', start: 5, end: 6 },
    { work: '심기', start: 9, end: 10 },
  ]),
  crop('양파', [
    { work: '수확', start: 4, end: 6 },
    { work: '심기', start: 10, end: 11 },
  ]),
  crop('고추', [
    { work: '심기', start: 4, end: 5 },
    { work: '수확', start: 7, end: 10 },
  ]),
  crop('배', [{ work: '수확', start: 8, end: 11 }]),
];

export function harvestCropsIn(month: number): readonly Crop[] {
  return CROPS.filter((item) =>
    item.works.some((work) => work.work === '수확' && includesMonth(work.start, work.end, month)),
  );
}

export function barSpan(bar: CropBar): number {
  return bar.end - bar.start + 1;
}

export function workIsActive(crop: Crop, work: CropBar['work'], month: number): boolean {
  return crop.works.some(
    (item) => item.work === work && includesMonth(item.start, item.end, month),
  );
}

const HANGUL_START = 0xac00;
const FINAL_COUNT = 28;

function hasFinalConsonant(word: string): boolean {
  return (word.charCodeAt(word.length - 1) - HANGUL_START) % FINAL_COUNT !== 0;
}

export function joinNames(names: readonly string[]): string {
  const [first, ...rest] = names;
  if (first === undefined || rest.length === 0) {
    return first ?? '';
  }
  return `${first}${hasFinalConsonant(first) ? '과' : '와'} ${rest.join(', ')}`;
}
