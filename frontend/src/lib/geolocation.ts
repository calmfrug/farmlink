export type GeolocationFailure = 'denied' | 'unavailable';

export class GeolocationError extends Error {
  constructor(readonly reason: GeolocationFailure) {
    super(reason);
  }
}

export type CurrentPosition = { lat: number; lng: number };

const PERMISSION_DENIED = 1;
const TIMEOUT_MS = 10_000;

export function getCurrentPosition(): Promise<CurrentPosition> {
  return new Promise((resolve, reject) => {
    if (!('geolocation' in navigator)) {
      reject(new GeolocationError('unavailable'));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (position) => resolve({ lat: position.coords.latitude, lng: position.coords.longitude }),
      (error) =>
        reject(new GeolocationError(error.code === PERMISSION_DENIED ? 'denied' : 'unavailable')),
      { timeout: TIMEOUT_MS },
    );
  });
}
