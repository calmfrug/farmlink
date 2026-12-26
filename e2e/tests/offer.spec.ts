import { expect, test, toast } from './support';

test('[SEK-04] 구직 글 제안과 수락 흐름', async ({ openAs }) => {
  const poster = await openAs('e2e-seed-offer-poster@example.com');
  const seeker = await openAs('e2e-seed-offer-seeker@example.com');

  await test.step('구인자가 구직 글에 일을 제안한다', async () => {
    await poster.goto('/seekers');
    await poster.getByRole('link', { name: '제안받을 구직 글' }).click();
    await poster.getByRole('button', { name: '일 제안 보내기' }).click();
    const dialog = poster.getByRole('dialog', { name: '제안구직자님께 일 제안' });
    await dialog.getByRole('radio', { name: /제안용 모집 공고/ }).check();
    await dialog.getByRole('button', { name: '제안 보내기' }).click();
    await expect(toast(poster, '일을 제안했어요. 작업자가 응답하면 알림이 와요.')).toBeVisible();
  });

  await test.step('구직자가 받은 제안을 수락한다', async () => {
    await seeker.goto('/my/offers');
    const row = seeker.getByRole('list', { name: '받은 제안' }).getByRole('listitem').filter({ hasText: '제안용 모집 공고' });
    await row.getByRole('button', { name: '수락' }).click();
    await seeker
      .getByRole('alertdialog', { name: '이 제안을 수락할까요?' })
      .getByRole('button', { name: '수락' })
      .click();
    await expect(toast(seeker, '제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
    await row.getByRole('link', { name: '내 지원에서 보기' }).click();
  });

  await test.step('내 지원에서 수락을 확인한다', async () => {
    const row = seeker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: '제안용 모집 공고' });
    await expect(row.getByText('수락', { exact: true })).toBeVisible();
  });
});
