import { ADMIN_EMAIL, ADMIN_PASSWORD, expect, test, toast } from './support';

const TITLE = '노쇼 이의 공고';

test('[APP-04] 노쇼 처리에서 이의와 관리자 판정까지', async ({ openAs }) => {
  const worker = await openAs('e2e-seed-no-show-worker@example.com');
  const poster = await openAs('e2e-seed-no-show-poster@example.com');
  const admin = await openAs(ADMIN_EMAIL, ADMIN_PASSWORD);
  const workDays = worker.getByRole('list', { name: '근무일' });

  await test.step('작업자가 코드 없이 출근을 신고한다', async () => {
    await worker.goto('/my/applications');
    await worker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: TITLE }).getByRole('button', { name: '근무일' }).click();
    await workDays.getByRole('button', { name: '출근 신고' }).click();
    await worker
      .getByRole('dialog', { name: '출근을 신고할까요?' })
      .getByRole('button', { name: '출근 신고' })
      .click();
    await expect(toast(worker, '출근을 신고했어요')).toBeVisible();
  });

  await test.step('구인자가 노쇼로 처리한다', async () => {
    await poster.goto('/my/jobs');
    await poster.getByRole('listitem').filter({ hasText: TITLE }).getByRole('link', { name: '지원자 관리' }).click();
    await poster.getByRole('link', { name: '출근 체크' }).click();
    await poster.getByRole('button', { name: '노쇼', exact: true }).click();
    await poster
      .getByRole('alertdialog', { name: '노쇼로 처리할까요?' })
      .getByRole('button', { name: '노쇼로 처리' })
      .click();
    await expect(toast(poster, '노쇼 처리했어요')).toBeVisible();
  });

  await test.step('작업자가 이의를 제기한다', async () => {
    await worker.goto('/my/applications');
    await worker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: TITLE }).getByRole('button', { name: '근무일' }).click();
    await workDays.getByRole('button', { name: '이의 제기' }).click();
    const dialog = worker.getByRole('dialog', { name: '노쇼 처리에 이의를 제기할까요?' });
    await dialog.getByLabel('이의 사유').fill('E2E 이의 사유');
    await dialog.getByRole('button', { name: '이의 제기' }).click();
    await expect(toast(worker, '이의를 제기했어요')).toBeVisible();
  });

  await test.step('관리자가 이의를 인정한다', async () => {
    await admin.goto('/admin/disputes');
    await admin.getByRole('row').filter({ hasText: TITLE }).getByRole('link').click();
    await expect(admin.getByRole('region', { name: '이의 내용' })).toContainText('E2E 이의 사유');
    await admin.getByLabel('처리 사유').fill('E2E 인정 사유');
    await admin.getByRole('button', { name: '인정', exact: true }).click();
    await admin
      .getByRole('alertdialog', { name: '이의를 인정할까요?' })
      .getByRole('button', { name: '인정' })
      .click();
    await expect(toast(admin, '처리했어요')).toBeVisible();
  });

  await test.step('작업자의 근무가 출근으로 바뀌고 지원이 근무완료가 된다', async () => {
    await worker.reload();
    const row = worker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: TITLE });
    await expect(row.getByText('근무완료', { exact: true })).toBeVisible();
    await row.getByRole('button', { name: '근무일' }).click();
    await expect(workDays.getByText('출근', { exact: true })).toBeVisible();
    await expect(workDays.getByText('인정', { exact: true })).toBeVisible();
  });
});
