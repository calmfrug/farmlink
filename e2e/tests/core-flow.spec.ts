import {
  dayName,
  expect,
  isoDate,
  pickDate,
  pickOption,
  signup,
  STUB_LATITUDE,
  STUB_LONGITUDE,
  stubKakao,
  test,
  toast,
  uniqueSuffix,
} from './support';

test('[APP-02][APP-06][JOB-08][SEK-07] 구인·구직 전체 흐름', async ({ page, openAs }) => {
  test.setTimeout(60_000);
  const suffix = uniqueSuffix();
  const posterEmail = `e2e-poster-${suffix}@example.com`;
  const workerEmail = `e2e-worker-${suffix}@example.com`;
  const posterPhone = '010-5555-0001';
  const workerPhone = '010-5555-0002';
  const title = `E2E 사과 수확 ${suffix}`;
  const workDate = isoDate(7);

  await signup(page, posterEmail, '흐름구인자', posterPhone);
  await signup(page, workerEmail, '흐름작업자', workerPhone);
  const poster = await openAs(posterEmail);
  const worker = await openAs(workerEmail);
  await stubKakao(poster);
  await stubKakao(worker);

  await test.step('구인자가 공고를 등록한다', async () => {
    await poster.goto('/jobs/new');
    await poster.getByLabel('제목').fill(title);
    await pickOption(poster, '지역', '경북');
    await pickOption(poster, '품목', '과수');
    await pickOption(poster, '작업 종류', '수확');
    await poster.getByLabel('세부 작업').fill('사과 수확');
    await poster.getByLabel('주소', { exact: true }).fill('경북 영주시 테스트로 1');
    await poster.getByLabel('주소 검색').fill('영주 테스트로');
    await poster.getByRole('button', { name: '검색', exact: true }).click();
    await poster.getByRole('list', { name: '검색 결과' }).getByRole('button').first().click();
    await pickDate(poster, workDate);
    await poster.getByLabel('시작 시간').pressSequentially('08:00');
    await poster.getByLabel('끝나는 시간').pressSequentially('17:00');
    await poster.getByLabel('날짜별 모집 인원(명)').fill('1');
    await poster.getByLabel('일당(원)').fill('100000');
    await poster.getByRole('button', { name: '등록', exact: true }).click();
    await expect(toast(poster, '공고를 올렸어요')).toBeVisible();
    await expect(poster).toHaveURL(/\/my\/jobs/);
  });

  await test.step('작업자가 검색에서 공고를 찾아 지원한다', async () => {
    await worker.goto('/jobs');
    await worker.getByRole('button', { name: dayName(7) }).click();
    await expect(worker.getByRole('heading', { level: 1, name: dayName(7) })).toBeVisible();
    await worker.getByRole('link', { name: title }).click();
    const content = worker.getByRole('region', { name: '공고 내용' });
    await expect(content.getByText('과수, 수확, 사과 수확', { exact: true })).toBeVisible();
    const map = worker.getByTestId('kakao-map-stub');
    await expect(map).toHaveAttribute('data-lat', String(STUB_LATITUDE));
    await expect(map).toHaveAttribute('data-lng', String(STUB_LONGITUDE));
    await worker.getByRole('button', { name: '지원하기' }).click();
    await expect(toast(worker, '지원했어요')).toBeVisible();
    await worker.goto('/my/applications');
    await expect(worker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: title })).toBeVisible();
  });

  await test.step('구인자가 지원을 수락하고 작업자 연락처를 본다', async () => {
    await poster.goto('/my/jobs');
    await poster.getByRole('listitem').filter({ hasText: title }).getByRole('link', { name: '지원자 관리' }).click();
    await poster.getByRole('button', { name: '수락', exact: true }).click();
    await poster
      .getByRole('alertdialog', { name: '지원을 수락할까요?' })
      .getByRole('button', { name: '수락' })
      .click();
    await expect(toast(poster, '수락했어요')).toBeVisible();
    await expect(poster.getByRole('link', { name: workerPhone })).toBeVisible();
  });

  await test.step('작업자의 내 지원에서 수락과 구인자 연락처를 확인한다', async () => {
    await worker.goto('/my/applications');
    const row = worker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: title });
    await expect(row.getByText('수락', { exact: true })).toBeVisible();
    await expect(row.getByRole('link', { name: posterPhone })).toBeVisible();
  });

  const seedPoster = await openAs('e2e-seed-flow-poster@example.com');
  const seedWorker = await openAs('e2e-seed-flow-worker@example.com');

  await test.step('시드 구인자가 지급 완료로 표시한다', async () => {
    await seedPoster.goto('/my/settlements?as=POSTER');
    const row = seedPoster.getByRole('list', { name: '정산' }).getByRole('listitem').filter({ hasText: '시드 완료 공고' });
    await row.getByRole('button', { name: '지급 완료' }).click();
    await seedPoster
      .getByRole('alertdialog', { name: '지급 완료로 표시할까요?' })
      .getByRole('button', { name: '표시' })
      .click();
    await expect(toast(seedPoster, '지급 완료로 표시했어요')).toBeVisible();
    await expect(row.getByRole('button', { name: '지급 완료' })).toHaveCount(0);
    await expect(row.getByText('지급 완료', { exact: true })).toBeVisible();
  });

  await test.step('시드 구인자가 평가를 저장한다', async () => {
    await seedPoster.goto('/my/jobs');
    await seedPoster.getByRole('listitem').filter({ hasText: '시드 완료 공고' }).getByRole('link', { name: '지원자 관리' }).click();
    await seedPoster.getByRole('link', { name: '평가' }).click();
    await seedPoster.getByRole('radio', { name: '5점' }).click();
    await seedPoster.getByRole('button', { name: '저장' }).click();
    await expect(toast(seedPoster, '평가를 저장했어요')).toBeVisible();
    await expect(seedPoster).toHaveURL(/\/my\/jobs\/\d+\/applicants/);
  });

  await test.step('구인자가 시드작업자를 다시 부르기에 담고 공고와 날짜를 골라 제안한다', async () => {
    await seedPoster.getByRole('link', { name: '시드작업자' }).click();
    await seedPoster.getByRole('button', { name: '다시 부르기에 담기' }).click();
    await expect(toast(seedPoster, '다시 부르기에 담았어요')).toBeVisible();

    await seedPoster.goto('/my/favorites');
    const row = seedPoster.getByRole('list', { name: '다시 부르기' }).getByRole('listitem').filter({ hasText: '시드작업자' });
    await row.getByRole('button', { name: '일 제안 보내기' }).click();
    const dialog = seedPoster.getByRole('dialog', { name: '시드작업자님께 일 제안' });
    await dialog.getByRole('radio', { name: /다시 부르기 모집 공고/ }).check();
    await expect(dialog.getByRole('checkbox', { name: /1자리 남음$/ }).first()).toBeChecked();
    await dialog.getByRole('button', { name: '제안 보내기' }).click();
    await expect(toast(seedPoster, '일을 제안했어요. 작업자가 응답하면 알림이 와요.')).toBeVisible();
  });

  await test.step('시드작업자가 제안을 수락하고 내 지원에서 근무를 확인한다', async () => {
    await seedWorker.goto('/my/offers');
    const row = seedWorker.getByRole('list', { name: '받은 제안' }).getByRole('listitem').filter({ hasText: '다시 부르기 모집 공고' });
    await row.getByRole('button', { name: '수락' }).click();
    await seedWorker
      .getByRole('alertdialog', { name: '이 제안을 수락할까요?' })
      .getByRole('button', { name: '수락' })
      .click();
    await expect(toast(seedWorker, '제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
    await row.getByRole('link', { name: '내 지원에서 보기' }).click();
    const application = seedWorker.getByRole('list', { name: '내 지원' }).getByRole('listitem').filter({ hasText: '다시 부르기 모집 공고' });
    await expect(application.getByText('수락', { exact: true })).toBeVisible();
  });
});
