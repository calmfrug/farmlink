import { render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { components } from '../../api/schema';
import { AstryxProviders } from '../../routes/AstryxProviders';
import { WeatherList } from './JobWeather';

type WeatherDay = components['schemas']['WeatherDay'];

const BASE: WeatherDay = {
  workDate: '2099-12-10',
  tempMin: 3,
  tempMax: 14,
  popMax: 20,
  precipitation: 'NONE',
  windMax: 3.2,
  alerts: [],
};

function renderWeather(weather: readonly WeatherDay[]) {
  return render(
    <AstryxProviders>
      <WeatherList weather={weather} />
    </AstryxProviders>,
  );
}

function rowOf(date: string): HTMLElement {
  const row = screen.getByText(new RegExp(`^${date} `)).closest('li');
  if (row === null) {
    throw new Error(`${date} 줄이 없어요.`);
  }
  return row;
}

describe('작업일 예보', () => {
  it.each([
    ['NONE', '강수 없음'],
    ['RAIN', '비'],
    ['RAIN_SNOW', '비·눈'],
    ['SNOW', '눈'],
    ['SHOWER', '소나기'],
  ] as const)(
    '[WTH-03] Given precipitation이 %s인 날짜, When 렌더, Then 라벨이 "%s"다',
    (precipitation, label) => {
      renderWeather([{ ...BASE, precipitation }]);

      expect(
        screen.getByText(`12/10 최저 3℃ 최고 14℃ 강수확률 20% ${label} 바람 3.2m/s`),
      ).toBeVisible();
    },
  );

  it('[WTH-03] Given 일부 값이 null인 날짜, When 렌더, Then 그 값의 글자만 없고 나머지는 보인다', () => {
    renderWeather([
      {
        ...BASE,
        tempMin: 0,
        tempMax: null,
        popMax: null,
        precipitation: 'RAIN',
        windMax: 5,
      },
      {
        ...BASE,
        workDate: '2099-12-11',
        tempMin: null,
        tempMax: 0,
        popMax: 0,
        precipitation: 'NONE',
        windMax: null,
      },
    ]);

    expect(screen.getByText('12/10 최저 0℃ 비 바람 5.0m/s')).toBeVisible();
    expect(screen.getByText('12/11 최고 0℃ 강수확률 0% 강수 없음')).toBeVisible();
  });

  it('[WTH-03] Given alerts에 RAIN_SNOW와 WIND, When 렌더, Then 그 줄 끝에 배지 "비·눈", "강풍"이 보이고 alerts가 빈 날짜에는 배지가 없다', () => {
    renderWeather([
      { ...BASE, alerts: ['RAIN_SNOW', 'WIND'] },
      { ...BASE, workDate: '2099-12-11', alerts: [] },
    ]);

    const withAlerts = within(rowOf('12/10'));
    expect(withAlerts.getByText('비·눈')).toBeVisible();
    expect(withAlerts.getByText('강풍')).toBeVisible();

    const withoutAlerts = within(rowOf('12/11'));
    expect(withoutAlerts.queryByText('비·눈')).not.toBeInTheDocument();
    expect(withoutAlerts.queryByText('강풍')).not.toBeInTheDocument();
    expect(withoutAlerts.queryByText('폭염')).not.toBeInTheDocument();
    expect(withoutAlerts.queryByText('한파')).not.toBeInTheDocument();
  });

  it('[WTH-03] Given 예보가 있는 공고, When 렌더, Then 보조 글자 "기상청 단기예보예요. 하루 한 번 갱신돼요."가 보인다', () => {
    renderWeather([BASE]);

    expect(screen.getByText('기상청 단기예보예요. 하루 한 번 갱신돼요.')).toBeVisible();
  });
});
