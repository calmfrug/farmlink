declare namespace kakao.maps {
  class LatLng {
    constructor(latitude: number, longitude: number);
    getLat(): number;
    getLng(): number;
  }

  class Map {
    constructor(container: HTMLElement, options: { center: LatLng; level: number });
    setCenter(center: LatLng): void;
    setLevel(level: number): void;
  }

  class Marker {
    constructor(options: { position: LatLng; draggable?: boolean; map?: Map });
    setPosition(position: LatLng): void;
    getPosition(): LatLng;
    setMap(map: Map | null): void;
    setDraggable(draggable: boolean): void;
  }

  namespace event {
    function addListener(
      target: Map | Marker,
      type: 'click' | 'dragend',
      handler: (event?: { latLng: LatLng }) => void,
    ): void;
  }

  function load(callback: () => void): void;

  namespace services {
    type Status = 'OK' | 'ZERO_RESULT' | 'ERROR';

    const Status: {
      readonly OK: 'OK';
      readonly ZERO_RESULT: 'ZERO_RESULT';
      readonly ERROR: 'ERROR';
    };

    type AddressResult = {
      address_name: string;
      x: string;
      y: string;
      road_address: { address_name: string } | null;
      address: { address_name: string } | null;
    };

    type PlaceResult = {
      place_name: string;
      address_name: string;
      road_address_name: string;
      x: string;
      y: string;
    };

    class Geocoder {
      addressSearch(
        query: string,
        callback: (result: AddressResult[], status: Status) => void,
      ): void;
    }

    class Places {
      keywordSearch(query: string, callback: (result: PlaceResult[], status: Status) => void): void;
    }
  }
}
