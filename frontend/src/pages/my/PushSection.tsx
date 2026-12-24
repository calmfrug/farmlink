import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Switch } from '@astryxdesign/core/Switch';
import { Text } from '@astryxdesign/core/Text';
import {
  useDisablePushEverywhere,
  useDisablePushHere,
  useEnablePush,
  useNotificationSetting,
  usePushDeviceState,
  usePushPublicKey,
} from '../../api/hooks/usePushSettings';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { RefetchNotice } from '../../components/QueryArea';
import { SkeletonRows } from '../../components/Skeleton';
import { pushSupport } from '../../lib/pushSupport';

const DESCRIPTION = '지원 결과와 날씨 경보 등을 휴대폰으로 알려요.';
const UNSUPPORTED = '홈 화면에 추가하면 푸시 알림을 받을 수 있어요.';
const IPHONE_HINT = 'iPhone은 공유 버튼에서 홈 화면에 추가를 누른 뒤 앱을 열어 주세요.';
const DENIED = '브라우저 설정에서 알림을 허용해 주세요.';
const HERE_ONLY = '스위치를 끄면 이 기기에서만 꺼져요.';
const ALL_OFF = '모든 기기에서 꺼져 있어요. 스위치를 켜면 전에 켠 기기에도 다시 보내요.';
const NO_KEY = '푸시 알림을 지금은 쓸 수 없어요.';

function PushSetting() {
  const setting = useNotificationSetting();
  const publicKey = usePushPublicKey();
  const device = usePushDeviceState();
  const enable = useEnablePush();
  const disableHere = useDisablePushHere();
  const disableEverywhere = useDisablePushEverywhere();
  const busy = enable.isPending || disableHere.isPending || disableEverywhere.isPending;

  if (setting.isLoadingError || publicKey.isLoadingError) {
    return (
      <AreaError
        error={setting.error ?? publicKey.error}
        onRetry={() => {
          void setting.refetch();
          void publicKey.refetch();
        }}
      />
    );
  }
  if (setting.isPending || publicKey.isPending || device.isPending) {
    return <SkeletonRows />;
  }

  const subscriptionCount = setting.data.subscriptionCount ?? 0;
  const key = publicKey.data.publicKey ?? '';
  const denied = device.data?.permission === 'denied';
  const noKey = key === '';
  const sending = setting.data.pushEnabled === true && subscriptionCount >= 1;
  const enabled = sending && device.data?.subscribed === true;
  const allOff = setting.data.pushEnabled === false && subscriptionCount >= 1;
  const disabled = denied || noKey || busy;

  function handleToggle(checked: boolean): void {
    if (busy) {
      return;
    }
    if (checked) {
      enable.mutate({ permission: Notification.requestPermission(), publicKey: key });
      return;
    }
    disableHere.mutate();
  }

  return (
    <VStack gap={3}>
      <RefetchNotice query={setting} />
      <Switch
        label="푸시 알림"
        value={enabled}
        onChange={handleToggle}
        description={DESCRIPTION}
        isDisabled={disabled}
        isLoading={busy}
      />
      <Text type="body" size="sm" color="secondary">
        {`이 계정으로 켠 기기 ${subscriptionCount}대`}
      </Text>
      {(enabled || allOff) && (
        <Text type="body" size="sm" color="secondary">
          {allOff ? ALL_OFF : HERE_ONLY}
        </Text>
      )}
      {sending && (
        <HStack>
          <Button
            variant="secondary"
            size="sm"
            pending={disableEverywhere.isPending}
            disabled={busy}
            onClick={() => disableEverywhere.mutate()}
          >
            모든 기기에서 끄기
          </Button>
        </HStack>
      )}
      {noKey ? (
        <Text type="body" size="sm" color="secondary">
          {NO_KEY}
        </Text>
      ) : denied ? (
        <Text type="body" size="sm" color="secondary">
          {DENIED}
        </Text>
      ) : null}
    </VStack>
  );
}

export function PushSection() {
  if (!pushSupport()) {
    return (
      <VStack gap={2}>
        <Text type="body" size="sm" color="secondary">
          {UNSUPPORTED}
        </Text>
        <Text type="body" size="sm" color="secondary">
          {IPHONE_HINT}
        </Text>
      </VStack>
    );
  }
  return <PushSetting />;
}
