import { afterEach, describe, expect, it } from 'vitest';
import { cleanupPushFake, installPushFake } from '../testing/pushFake';
import { releaseOtherMemberSubscription } from './push';

describe('다른 회원 구독 해지', () => {
  afterEach(() => {
    cleanupPushFake();
  });

  it('[NOT-03] Given 구독 조회를 기다리는 동안 현재가 아니게 되면, When 해지, Then unsubscribe를 부르지 않고 push.memberId를 그대로 둔다', async () => {
    const fake = installPushFake({ subscribed: true, ownerId: 5 });
    let finishLookup: () => void = () => undefined;
    fake.getSubscriptionGate = new Promise<void>((resolve) => {
      finishLookup = resolve;
    });
    let current = true;
    const released = releaseOtherMemberSubscription(1, () => current);

    current = false;
    finishLookup();

    await expect(released).resolves.toBe(false);
    expect(fake.calls.unsubscribe).toBe(0);
    expect(fake.subscription).not.toBeNull();
    expect(localStorage.getItem('push.memberId')).toBe('5');
  });
});
