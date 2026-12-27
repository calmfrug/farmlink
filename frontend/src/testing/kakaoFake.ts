import { vi } from 'vitest';
import { loadKakaoMaps } from '../lib/kakao';

type Handler = (event?: { latLng: kakao.maps.LatLng }) => void;
type AddressResult = kakao.maps.services.AddressResult;
type PlaceResult = kakao.maps.services.PlaceResult;

export type KakaoFake = {
  kakao: typeof kakao;
  addressResults: AddressResult[];
  placeResults: PlaceResult[];
  addressError: boolean;
  placeError: boolean;
  addressQueries: string[];
  placeQueries: string[];
  mapCount: () => number;
  clickMap: (latitude: number, longitude: number) => void;
  dragPin: (latitude: number, longitude: number) => void;
};

function statusOf(found: boolean, error: boolean): kakao.maps.services.Status {
  if (error) {
    return 'ERROR';
  }
  return found ? 'OK' : 'ZERO_RESULT';
}

export function createKakaoFake(): KakaoFake {
  const listeners = new Map<object, Map<string, Handler[]>>();
  const maps: FakeMap[] = [];
  const markers: FakeMarker[] = [];

  function fire(target: object, type: string, event?: { latLng: FakeLatLng }): void {
    for (const handler of listeners.get(target)?.get(type) ?? []) {
      handler(event);
    }
  }

  class FakeLatLng {
    constructor(
      private readonly latitude: number,
      private readonly longitude: number,
    ) {}
    getLat(): number {
      return this.latitude;
    }
    getLng(): number {
      return this.longitude;
    }
  }

  class FakeMap {
    constructor(
      readonly container: HTMLElement,
      options: { center: FakeLatLng; level: number },
    ) {
      this.setCenter(options.center);
      this.setLevel(options.level);
      maps.push(this);
    }
    setCenter(center: FakeLatLng): void {
      this.container.dataset.centerLat = String(center.getLat());
      this.container.dataset.centerLng = String(center.getLng());
      this.container.dataset.centerSetAtLevel = this.container.dataset.level;
    }
    setLevel(level: number): void {
      this.container.dataset.level = String(level);
    }
  }

  class FakeMarker {
    private position: FakeLatLng;
    private readonly element = document.createElement('div');
    private map: FakeMap | null = null;
    constructor(options: { position: FakeLatLng; draggable?: boolean; map?: FakeMap }) {
      this.position = options.position;
      this.element.dataset.testid = 'kakao-pin';
      this.setDraggable(options.draggable === true);
      this.setPosition(options.position);
      this.setMap(options.map ?? null);
      markers.push(this);
    }
    setPosition(position: FakeLatLng): void {
      this.position = position;
      this.element.dataset.lat = String(position.getLat());
      this.element.dataset.lng = String(position.getLng());
    }
    getPosition(): FakeLatLng {
      return this.position;
    }
    setMap(map: FakeMap | null): void {
      this.element.remove();
      this.map = map;
      map?.container.append(this.element);
    }
    setDraggable(draggable: boolean): void {
      this.element.dataset.draggable = String(draggable);
    }
    get attachedTo(): FakeMap | null {
      return this.map;
    }
  }

  const fake: KakaoFake = {
    addressResults: [],
    placeResults: [],
    addressError: false,
    placeError: false,
    addressQueries: [],
    placeQueries: [],
    mapCount: () => maps.length,
    clickMap(latitude, longitude) {
      const map = maps.at(-1);
      if (map !== undefined) {
        fire(map, 'click', { latLng: new FakeLatLng(latitude, longitude) });
      }
    },
    dragPin(latitude, longitude) {
      const marker = markers.at(-1);
      if (marker !== undefined) {
        marker.setPosition(new FakeLatLng(latitude, longitude));
        fire(marker, 'dragend');
      }
    },
    kakao: {
      maps: {
        load: (callback: () => void) => callback(),
        LatLng: FakeLatLng,
        Map: FakeMap,
        Marker: FakeMarker,
        event: {
          addListener: (target: object, type: string, handler: Handler) => {
            const byType = listeners.get(target) ?? new Map<string, Handler[]>();
            byType.set(type, [...(byType.get(type) ?? []), handler]);
            listeners.set(target, byType);
          },
        },
        services: {
          Status: { OK: 'OK', ZERO_RESULT: 'ZERO_RESULT', ERROR: 'ERROR' },
          Geocoder: class {
            addressSearch(
              query: string,
              callback: (result: AddressResult[], status: kakao.maps.services.Status) => void,
            ): void {
              fake.addressQueries.push(query);
              callback(
                fake.addressResults,
                statusOf(fake.addressResults.length > 0, fake.addressError),
              );
            }
          },
          Places: class {
            keywordSearch(
              query: string,
              callback: (result: PlaceResult[], status: kakao.maps.services.Status) => void,
            ): void {
              fake.placeQueries.push(query);
              callback(fake.placeResults, statusOf(fake.placeResults.length > 0, fake.placeError));
            }
          },
        },
      },
    },
  };
  return fake;
}

export function installKakaoFake(): KakaoFake {
  const fake = createKakaoFake();
  vi.mocked(loadKakaoMaps).mockResolvedValue(fake.kakao);
  return fake;
}

export function addressResult(
  address: string,
  longitude: number,
  latitude: number,
  parcel: string | null = null,
): AddressResult {
  return {
    address_name: parcel ?? address,
    x: String(longitude),
    y: String(latitude),
    road_address: { address_name: address },
    address: parcel === null ? null : { address_name: parcel },
  };
}
