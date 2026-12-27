import { VStack } from '@astryxdesign/core/VStack';
import { useEffect, useRef, useState } from 'react';
import { loadKakaoMaps } from '../../lib/kakao';
import { AreaError } from '../AreaError';
import { SkeletonRows } from '../Skeleton';

export type MapPoint = { lat: number; lng: number };

type KakaoMapProps = {
  center: MapPoint;
  level: number;
  marker?: MapPoint | null;
  onPick?: (lat: number, lng: number) => void;
  readOnly: boolean;
};

type Loaded = { sdk: typeof kakao; map: kakao.maps.Map };

export const MAP_LOAD_FAILED = '지도를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.';

export function KakaoMap({ center, level, marker = null, onPick, readOnly }: KakaoMapProps) {
  const container = useRef<HTMLElement>(null);
  const initial = useRef({ center, level });
  const pin = useRef<kakao.maps.Marker | null>(null);
  const latest = useRef({ onPick, readOnly });
  const [attempt, setAttempt] = useState(0);
  const [failed, setFailed] = useState(false);
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const markerLat = marker?.lat ?? null;
  const markerLng = marker?.lng ?? null;

  useEffect(() => {
    latest.current = { onPick, readOnly };
  }, [onPick, readOnly]);

  useEffect(() => {
    let canceled = false;
    loadKakaoMaps()
      .then((sdk) => {
        if (canceled || container.current === null) {
          return;
        }
        const start = initial.current;
        const map = new sdk.maps.Map(container.current, {
          center: new sdk.maps.LatLng(start.center.lat, start.center.lng),
          level: start.level,
        });
        sdk.maps.event.addListener(map, 'click', (event) => {
          if (!latest.current.readOnly && event !== undefined) {
            latest.current.onPick?.(event.latLng.getLat(), event.latLng.getLng());
          }
        });
        setLoaded({ sdk, map });
      })
      .catch(() => {
        if (!canceled) {
          setFailed(true);
        }
      });
    return () => {
      canceled = true;
    };
  }, [attempt]);

  useEffect(() => {
    if (loaded !== null) {
      loaded.map.setLevel(level);
      loaded.map.setCenter(new loaded.sdk.maps.LatLng(center.lat, center.lng));
    }
  }, [loaded, center.lat, center.lng, level]);

  useEffect(() => {
    if (loaded === null) {
      return;
    }
    const { sdk, map } = loaded;
    if (markerLat === null || markerLng === null) {
      pin.current?.setMap(null);
      pin.current = null;
      return;
    }
    const position = new sdk.maps.LatLng(markerLat, markerLng);
    if (pin.current === null) {
      const created = new sdk.maps.Marker({ position, map });
      sdk.maps.event.addListener(created, 'dragend', () => {
        const dropped = created.getPosition();
        if (!latest.current.readOnly) {
          latest.current.onPick?.(dropped.getLat(), dropped.getLng());
        }
      });
      pin.current = created;
    } else {
      pin.current.setPosition(position);
    }
    pin.current.setDraggable(!readOnly);
  }, [loaded, markerLat, markerLng, readOnly]);

  function retry(): void {
    setFailed(false);
    setAttempt((count) => count + 1);
  }

  return (
    <VStack gap={3} className="map-area">
      {failed && <AreaError error={null} message={MAP_LOAD_FAILED} onRetry={retry} />}
      {!failed && loaded === null && <SkeletonRows rows={4} />}
      <VStack
        ref={container}
        className="map"
        data-testid="kakao-map"
        width="100%"
        height={failed ? 0 : '18rem'}
      />
    </VStack>
  );
}
