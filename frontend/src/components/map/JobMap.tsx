import type { components } from '../../api/schema';
import { KakaoMap } from './KakaoMap';

type JobPosition = Pick<components['schemas']['JobDetail'], 'latitude' | 'longitude'>;

export function JobMap({ job: { latitude, longitude } }: { job: JobPosition }) {
  if (latitude == null || longitude == null) {
    return null;
  }
  const position = { lat: latitude, lng: longitude };
  return <KakaoMap center={position} level={4} marker={position} readOnly />;
}
