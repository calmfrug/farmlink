import { describe, expect, it } from 'vitest';
import { canMarkPaid } from './settlementActions';

describe('settlementActions', () => {
  it('[PAY-02] Given as=POSTER이고 status UNPAID, When 판정, Then [지급 완료]가 보인다', () => {
    expect(canMarkPaid('POSTER', 'UNPAID')).toBe(true);
  });

  it('[PAY-02] Given as=POSTER이고 status PAID, When 판정, Then [지급 완료]가 없다', () => {
    expect(canMarkPaid('POSTER', 'PAID')).toBe(false);
  });

  it('[PAY-02] Given as=WORKER, When 판정, Then status와 상관없이 [지급 완료]가 없다', () => {
    expect(canMarkPaid('WORKER', 'UNPAID')).toBe(false);
    expect(canMarkPaid('WORKER', 'PAID')).toBe(false);
  });
});
