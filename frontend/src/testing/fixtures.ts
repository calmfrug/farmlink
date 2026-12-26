import type { components } from '../api/schema';

type Schemas = components['schemas'];

const CREATED_AT = '2026-12-01T09:00:00+09:00';
const WORK_DATE = '2099-12-10';

export function jobSummaryOf(overrides: Partial<Schemas['JobSummary']> = {}) {
  return {
    id: 101,
    title: '사과 수확 일손 구합니다',
    regionCode: '47',
    regionName: '경북',
    cropCode: 'FRUIT',
    cropName: '과수',
    workTypeCode: 'HARVEST',
    workTypeName: '수확',
    firstWorkDate: WORK_DATE,
    lastWorkDate: WORK_DATE,
    workDayCount: 1,
    dailyWage: 120000,
    startTime: '08:00',
    restMinutes: 0,
    headcount: 3,
    remainingHeadcount: 3,
    status: 'OPEN',
    posterId: 12,
    posterName: '김농부',
    createdAt: CREATED_AT,
    ...overrides,
  } satisfies Schemas['JobSummary'];
}

export function jobDetailOf(overrides: Partial<Schemas['JobDetail']> = {}) {
  return {
    ...jobSummaryOf(),
    address: '경북 안동시 길안면 1',
    workDates: [WORK_DATE],
    dateSlots: [],
    files: [],
    weather: [],
    poster: { id: 12, name: '김농부', completedCount: 12 },
    ...overrides,
  } satisfies Schemas['JobDetail'];
}

export function applicationOf(overrides: Partial<Schemas['ApplicationItem']> = {}) {
  return {
    id: 30,
    status: 'APPLIED',
    appliedAt: CREATED_AT,
    job: {
      id: 101,
      title: '사과 수확 일손 구합니다',
      status: 'OPEN',
      firstWorkDate: WORK_DATE,
      lastWorkDate: WORK_DATE,
      startTime: '08:00',
      restMinutes: 0,
      regionName: '경북',
      dailyWage: 120000,
    },
    workDates: [WORK_DATE],
    reviewable: false,
    myReviewWritten: false,
    ...overrides,
  } satisfies Schemas['ApplicationItem'];
}

export function scheduleOf(overrides: Partial<Schemas['ScheduleItem']> = {}) {
  return {
    id: 501,
    applicationId: 30,
    workDate: WORK_DATE,
    attendance: 'PENDING',
    noShowFrom: `${WORK_DATE}T09:00:00+09:00`,
    checkinAvailable: false,
    codeInputAvailable: false,
    disputable: false,
    ...overrides,
  } satisfies Schemas['ScheduleItem'];
}

export function offerOf(overrides: Partial<Schemas['JobOfferItem']> = {}) {
  return {
    id: 1,
    status: 'OFFERED',
    acceptable: true,
    offeredAt: CREATED_AT,
    workDates: [WORK_DATE],
    job: { ...jobSummaryOf(), workDates: [WORK_DATE] },
    ...overrides,
  } satisfies Schemas['JobOfferItem'];
}

export function jobFileOf(id: number) {
  return {
    id,
    originalName: `${id}.jpg`,
    contentType: 'image/jpeg',
    sizeBytes: 1000,
  } satisfies Schemas['JobFileItem'];
}
