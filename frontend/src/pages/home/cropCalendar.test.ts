import { describe, expect, it } from 'vitest';
import { CROPS, harvestCropsIn } from './cropCalendarData';

describe('cropCalendar', () => {
  it('(ID 없음) Given 1~12월, When harvestCropsIn, Then 모든 달에 수확 작물이 하나 이상이다', () => {
    for (let month = 1; month <= 12; month += 1) {
      expect(harvestCropsIn(month).length).toBeGreaterThan(0);
    }
  });

  it('(ID 없음) Given 12월·7월·1월, When harvestCropsIn, Then 수확 작물이 순서대로다', () => {
    expect(harvestCropsIn(12).map((crop) => crop.name)).toEqual(['감귤', '딸기']);
    expect(harvestCropsIn(7).map((crop) => crop.name)).toEqual(['고추']);
    expect(harvestCropsIn(1).map((crop) => crop.name)).toEqual(['딸기']);
  });

  it('(ID 없음) Given 딸기, When CROPS, Then 12월과 1~5월 막대로 나뉜다', () => {
    const strawberry = CROPS.find((crop) => crop.name === '딸기');
    expect(strawberry?.bars).toEqual([
      { work: '수확', start: 1, end: 5 },
      { work: '수확', start: 12, end: 12 },
    ]);
  });
});
