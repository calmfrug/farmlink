import { Text } from '@astryxdesign/core/Text';
import { VStack } from '@astryxdesign/core/VStack';
import { useState } from 'react';
import { Button } from '../Button';
import { Modal } from '../Modal';
import { COUNTRY_LEVEL, DEFAULT_CENTER, NEIGHBORHOOD_LEVEL, round6 } from './LocationPicker';
import { KakaoMap, type MapPoint } from './KakaoMap';

type BasePointModalProps = {
  current: MapPoint | null;
  onApply: (point: MapPoint) => void;
  onClose: () => void;
};

export function BasePointModal({ current, onApply, onClose }: BasePointModalProps) {
  const [picked, setPicked] = useState<MapPoint | null>(null);
  const [view] = useState(
    current === null
      ? { center: DEFAULT_CENTER, level: COUNTRY_LEVEL }
      : { center: current, level: NEIGHBORHOOD_LEVEL },
  );

  return (
    <Modal
      title="기준 위치 고르기"
      cancelLabel="닫기"
      onClose={onClose}
      actions={
        <Button disabled={picked === null} onClick={() => picked !== null && onApply(picked)}>
          이 위치로 찾기
        </Button>
      }
    >
      <VStack gap={3}>
        <KakaoMap
          center={view.center}
          level={view.level}
          marker={picked ?? current}
          onPick={(lat, lng) => setPicked({ lat: round6(lat), lng: round6(lng) })}
          readOnly={false}
        />
        <Text color="secondary">지도를 눌러 기준 위치를 정하세요.</Text>
      </VStack>
    </Modal>
  );
}
