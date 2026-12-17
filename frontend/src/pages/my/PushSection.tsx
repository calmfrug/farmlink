import { VStack } from '@astryxdesign/core/Layout';
import { Switch } from '@astryxdesign/core/Switch';
import { Text } from '@astryxdesign/core/Text';
import {
  useDisablePush,
  useEnablePush,
  useNotificationSetting,
  usePushDeviceState,
  usePushPublicKey,
} from '../../api/hooks/usePushSettings';
import { AreaError } from '../../components/AreaError';
import { SkeletonRows } from '../../components/Skeleton';
import { pushSupport } from '../../lib/pushSupport';

const DESCRIPTION = '수락, 취소, 작업 전날, 날씨 경보 같은 중요한 알림을 휴대폰으로 받아요.';
const UNSUPPORTED = '홈 화면에 추가하면 푸시 알림을 받을 수 있어요.';
const IPHONE_HINT = 'iPhone은 공유 버튼에서 홈 화면에 추가를 누른 뒤 앱을 열어 주세요.';
const DENIED = '브라우저 설정에서 알림을 허용해 주세요.';
const NO_KEY = '푸시 알림을 지금은 쓸 수 없어요.';

function PushSetting() {
  const setting = useNotificationSetting();
  const publicKey = usePushPublicKey();
  const device = usePushDeviceState();
  const enable = useEnablePush();
  const disable = useDisablePush();
  const busy = enable.isPending || disable.isPending;

  if (setting.isError || publicKey.isError) {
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
  const enabled =
    setting.data.pushEnabled === true && subscriptionCount >= 1 && device.data?.subscribed === true;
  const disabled = denied || noKey || busy;

  function handleToggle(checked: boolean): void {
    if (busy) {
      return;
    }
    if (checked) {
      enable.mutate({ permission: Notification.requestPermission(), publicKey: key });
      return;
    }
    disable.mutate();
  }

  return (
    <VStack gap={3}>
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
