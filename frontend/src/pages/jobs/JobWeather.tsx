import { HStack, VStack } from '@astryxdesign/core/Layout';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import type { components } from '../../api/schema';
import { Badge } from '../../components/Badge';
import { PagePanel } from '../../components/Page';
import { formatMonthDay } from '../../lib/date';
import { WEATHER_ALERT_REASON, WEATHER_PRECIPITATION } from '../../lib/labels';

type WeatherDay = components['schemas']['WeatherDay'];

function forecastText(day: WeatherDay): string {
  return [
    formatMonthDay(day.workDate),
    day.tempMin != null ? `최저 ${day.tempMin}℃` : null,
    day.tempMax != null ? `최고 ${day.tempMax}℃` : null,
    day.popMax != null ? `강수확률 ${day.popMax}%` : null,
    WEATHER_PRECIPITATION[day.precipitation],
    day.windMax != null ? `바람 ${day.windMax.toFixed(1)}m/s` : null,
  ]
    .filter((part) => part !== null)
    .join(' ');
}

export function JobWeather({ weather }: { weather: readonly WeatherDay[] }) {
  if (weather.length === 0) {
    return null;
  }
  return (
    <PagePanel title="작업일 예보">
      <VStack gap={2}>
        <List hasDividers>
          {weather.map((day) => (
            <ListItem
              key={day.workDate}
              label={<Text>{forecastText(day)}</Text>}
              endContent={
                day.alerts.length === 0 ? undefined : (
                  <HStack gap={2} wrap="wrap">
                    {day.alerts.map((alert) => (
                      <Badge key={alert} {...WEATHER_ALERT_REASON[alert]} />
                    ))}
                  </HStack>
                )
              }
            />
          ))}
        </List>
        <Text color="secondary" size="sm">
          기상청 단기예보예요. 하루 한 번 갱신돼요.
        </Text>
      </VStack>
    </PagePanel>
  );
}
