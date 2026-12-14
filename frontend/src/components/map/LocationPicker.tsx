import { useId, useState } from 'react';
import { loadKakaoMaps } from '../../lib/kakao';
import { Button } from '../Button';
import { FieldAction } from '../Field';
import { Input } from '../Input';
import { LABEL } from '../styles';
import { KakaoMap, type MapPoint } from './KakaoMap';

type LocationPickerProps = {
  latitude: number | null;
  longitude: number | null;
  address: string;
  disabled: boolean;
  error?: string;
  name: string;
  onLocate: (latitude: number, longitude: number) => void;
  onAddress: (address: string) => void;
};

type SearchItem = { key: string; address: string; place: string | null; point: MapPoint };
type SearchOutcome = SearchItem[] | 'failed';

export const DEFAULT_CENTER: MapPoint = { lat: 36.5, lng: 127.8 };
export const COUNTRY_LEVEL = 13;
export const NEIGHBORHOOD_LEVEL = 4;
const COORDINATE_SCALE = 1e6;
const NO_RESULT =
  '검색 결과가 없어요. 다른 주소나 장소 이름으로 찾거나 지도를 눌러 위치를 정하세요.';
const SEARCH_FAILED =
  '주소를 검색하지 못했어요. 잠시 뒤 다시 시도하거나 지도를 눌러 위치를 정하세요.';

export function round6(value: number): number {
  return Math.round(value * COORDINATE_SCALE) / COORDINATE_SCALE;
}

function fromAddress(result: kakao.maps.services.AddressResult, index: number): SearchItem {
  return {
    key: `address-${index}`,
    address:
      result.road_address?.address_name ?? result.address?.address_name ?? result.address_name,
    place: null,
    point: { lat: Number(result.y), lng: Number(result.x) },
  };
}

function fromPlace(result: kakao.maps.services.PlaceResult, index: number): SearchItem {
  return {
    key: `place-${index}`,
    address: result.road_address_name === '' ? result.address_name : result.road_address_name,
    place: result.place_name,
    point: { lat: Number(result.y), lng: Number(result.x) },
  };
}

function search(query: string, show: (outcome: SearchOutcome) => void): void {
  loadKakaoMaps()
    .then((sdk) => {
      const { Geocoder, Places, Status } = sdk.maps.services;
      new Geocoder().addressSearch(query, (found, status) => {
        if (status === Status.ERROR) {
          show('failed');
          return;
        }
        if (status === Status.OK && found.length > 0) {
          show(found.map(fromAddress));
          return;
        }
        new Places().keywordSearch(query, (places, placeStatus) => {
          if (placeStatus === Status.ERROR) {
            show('failed');
            return;
          }
          show(placeStatus === Status.OK ? places.map(fromPlace) : []);
        });
      });
    })
    .catch(() => show('failed'));
}

export function LocationPicker({
  latitude,
  longitude,
  address,
  disabled,
  error,
  name,
  onLocate,
  onAddress,
}: LocationPickerProps) {
  const id = useId();
  const marker = latitude === null || longitude === null ? null : { lat: latitude, lng: longitude };
  const [query, setQuery] = useState('');
  const [outcome, setOutcome] = useState<SearchOutcome | null>(null);
  const [view, setView] = useState(
    marker === null
      ? { center: DEFAULT_CENTER, level: COUNTRY_LEVEL }
      : { center: marker, level: NEIGHBORHOOD_LEVEL },
  );
  const invalid = error !== undefined && error !== '';

  function locate(point: MapPoint): void {
    onLocate(round6(point.lat), round6(point.lng));
  }

  function choose(item: SearchItem): void {
    locate(item.point);
    setView({ center: item.point, level: NEIGHBORHOOD_LEVEL });
    if (address.trim() === '') {
      onAddress(item.address);
    }
  }

  function pick(lat: number, lng: number): void {
    if (marker === null) {
      setView({ center: { lat, lng }, level: NEIGHBORHOOD_LEVEL });
    }
    locate({ lat, lng });
  }

  function runSearch(): void {
    const trimmed = query.trim();
    if (trimmed !== '') {
      search(trimmed, setOutcome);
    }
  }

  return (
    <fieldset
      name={name}
      tabIndex={-1}
      aria-describedby={invalid ? `${id}-error` : undefined}
      aria-invalid={invalid || undefined}
    >
      <legend className={LABEL}>작업 장소 위치</legend>
      <div className="flex flex-col gap-4">
        <div className="flex items-end gap-2">
          <Input
            label="주소 검색"
            className="flex-1"
            value={query}
            disabled={disabled}
            onChange={(event) => setQuery(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                event.preventDefault();
                runSearch();
              }
            }}
          />
          <FieldAction>
            <Button variant="outline" size="lg" disabled={disabled} onClick={runSearch}>
              검색
            </Button>
          </FieldAction>
        </div>
        {outcome === 'failed' && <p className="text-sm text-fg-critical">{SEARCH_FAILED}</p>}
        {outcome !== null &&
          outcome !== 'failed' &&
          (outcome.length === 0 ? (
            <p className="text-sm text-fg-neutral-subtle">{NO_RESULT}</p>
          ) : (
            <ul aria-label="검색 결과" className="flex flex-col gap-2">
              {outcome.map((item) => (
                <li key={item.key}>
                  <Button
                    variant="secondary"
                    className="w-full justify-start"
                    disabled={disabled}
                    onClick={() => choose(item)}
                  >
                    {item.place === null ? item.address : `${item.address} (${item.place})`}
                  </Button>
                </li>
              ))}
            </ul>
          ))}
        <KakaoMap
          center={view.center}
          level={view.level}
          marker={marker}
          onPick={pick}
          readOnly={disabled}
        />
        <p className="text-sm text-fg-neutral-subtle">
          핀을 끌거나 지도를 눌러 정확한 위치를 맞추세요.
        </p>
      </div>
      {invalid && (
        <p id={`${id}-error`} className="mt-2 text-sm text-fg-critical">
          {error}
        </p>
      )}
    </fieldset>
  );
}
