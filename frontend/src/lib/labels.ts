export type Tone = 'success' | 'warning' | 'danger' | 'neutral';
export type BadgeLabel = { label: string; tone: Tone };

export const JOB_STATUS = {
  OPEN: { label: '모집중', tone: 'success' },
  CLOSED: { label: '마감', tone: 'neutral' },
  COMPLETED: { label: '완료', tone: 'neutral' },
  CANCELED: { label: '취소', tone: 'neutral' },
  HIDDEN: { label: '내림', tone: 'danger' },
} as const satisfies Record<string, BadgeLabel>;

export const BLINDED = { label: '검토 중', tone: 'warning' } as const satisfies BadgeLabel;

export const BLINDED_NOTICE_TITLE = '신고가 접수되어 관리자가 검토하고 있어요.';

export function isBlinded(post: { status: string; blindedAt?: string | null }): boolean {
  return post.blindedAt != null && post.status !== 'HIDDEN';
}

export const SEEKER_POST_STATUS = {
  OPEN: { label: '게시중', tone: 'success' },
  CLOSED: { label: '마감', tone: 'neutral' },
  HIDDEN: { label: '내림', tone: 'danger' },
} as const satisfies Record<string, BadgeLabel>;

export const APPLICATION_STATUS = {
  APPLIED: { label: '신청', tone: 'warning' },
  ACCEPTED: { label: '수락', tone: 'success' },
  REJECTED: { label: '거절', tone: 'danger' },
  CANCELED: { label: '취소', tone: 'neutral' },
  COMPLETED: { label: '근무완료', tone: 'neutral' },
  NO_SHOW: { label: '노쇼', tone: 'danger' },
} as const satisfies Record<string, BadgeLabel>;

export const OFFER_STATUS = {
  OFFERED: { label: '응답 대기', tone: 'warning' },
  ACCEPTED: { label: '수락', tone: 'success' },
  DECLINED: { label: '거절', tone: 'danger' },
  CANCELED: { label: '취소', tone: 'neutral' },
} as const satisfies Record<string, BadgeLabel>;

export const ATTENDANCE = {
  ATTENDED: { label: '출근', tone: 'success' },
  NO_SHOW: { label: '노쇼', tone: 'danger' },
  PENDING: { label: '미처리', tone: 'neutral' },
  DISPUTED: { label: '이의 제기', tone: 'warning' },
} as const satisfies Record<string, BadgeLabel>;

export const DISPUTE_STATUS = {
  RECEIVED: { label: '접수', tone: 'warning' },
  ACCEPTED: { label: '인정', tone: 'success' },
  DISMISSED: { label: '기각', tone: 'neutral' },
} as const satisfies Record<string, BadgeLabel>;

export const REPORT_STATUS = {
  RECEIVED: { label: '접수', tone: 'warning' },
  ACCEPTED: { label: '승인', tone: 'success' },
  DISMISSED: { label: '기각', tone: 'neutral' },
} as const satisfies Record<string, BadgeLabel>;

export const MEMBER_STATUS = {
  ACTIVE: { label: '정상', tone: 'success' },
  SUSPENDED: { label: '정지', tone: 'danger' },
  WITHDRAWN: { label: '탈퇴', tone: 'neutral' },
} as const satisfies Record<string, BadgeLabel>;

export const SETTLEMENT_STATUS = {
  UNPAID: { label: '미지급', tone: 'warning' },
  PAID: { label: '지급 완료', tone: 'success' },
} as const satisfies Record<string, BadgeLabel>;

export const BATCH_STATUS = {
  STARTED: { label: '실행 중', tone: 'warning' },
  COMPLETED: { label: '완료', tone: 'success' },
  FAILED: { label: '실패', tone: 'danger' },
} as const satisfies Record<string, BadgeLabel>;

export const PUSH_STATUS = {
  PENDING: { label: '대기', tone: 'neutral' },
  SENT: { label: '완료', tone: 'success' },
  SKIPPED: { label: '건너뜀', tone: 'neutral' },
  FAILED: { label: '실패', tone: 'danger' },
} as const satisfies Record<string, BadgeLabel>;

export type GradeColor = 'default' | 'green' | 'yellow';
export type GradeLabel = { label: string; color: GradeColor };

export const GRADE = {
  SPROUT: { label: '새싹', color: 'default' },
  NORMAL: { label: '일반', color: 'default' },
  GOOD: { label: '우수', color: 'green' },
  BEST: { label: '최우수', color: 'yellow' },
} as const satisfies Record<string, GradeLabel>;

function isGradeCode(code: string): code is keyof typeof GRADE {
  return Object.hasOwn(GRADE, code);
}

export function gradeLabel(code: string | null | undefined): string {
  if (code === undefined || code === null) {
    return '-';
  }
  return isGradeCode(code) ? GRADE[code].label : code;
}

export function gradeColor(code: string | null | undefined): GradeColor {
  if (code === undefined || code === null) {
    return 'default';
  }
  return isGradeCode(code) ? GRADE[code].color : 'default';
}

export const CANCELED_BY = {
  APPLICANT: '본인',
  POSTER: '구인자',
  SYSTEM: '자동',
} as const;

export const CHECKED_BY = {
  SYSTEM: '자동 처리',
  ADMIN: '관리자 판정',
} as const;

export const CHECKIN_TYPE = {
  SELF: '코드 없음',
  CODE: '현장 확인',
} as const;

export const REPORT_DIRECTION = {
  REPORTER_TO_TARGET: '신고자→피신고자',
  TARGET_TO_REPORTER: '피신고자→신고자',
} as const;

export const GRADE_CHANGE_TYPE = {
  AUTO: '자동',
  MANUAL: '관리자 지정',
} as const;

export const ADMIN_ACTION = {
  CREATE: '등록',
  UPDATE: '수정',
  SUSPEND: '정지',
  RESUME: '해제',
  WITHDRAW: '탈퇴 처리',
  GRADE: '등급 지정',
  PASSWORD_RESET: '임시 비밀번호 발급',
  RESET_DISMISS: '재설정 요청 무시',
} as const;

export const ACCESS_ACTION = {
  MEMBER_VIEW: '회원 상세 열람',
  MEMBER_EXCEL: '회원 엑셀',
  SETTLEMENT_EXCEL: '정산 엑셀',
} as const;

export const MEMBER_TYPE = {
  USER: '일반회원',
  ADMIN: '관리자',
} as const;

export const BLOCK_ACTIVE = {
  true: { label: '차단 중', tone: 'danger' },
  false: { label: '해제됨', tone: 'neutral' },
} as const satisfies Record<string, BadgeLabel>;

export const REPORTER_ROLE = {
  POSTER: '구인자',
  WORKER: '작업자',
} as const;

export const WEATHER_PRECIPITATION = {
  NONE: '강수 없음',
  RAIN: '비',
  RAIN_SNOW: '비·눈',
  SNOW: '눈',
  SHOWER: '소나기',
} as const;

export const WEATHER_ALERT_REASON = {
  RAIN_SNOW: { label: '비·눈', tone: 'warning' },
  WIND: { label: '강풍', tone: 'warning' },
  HEAT: { label: '폭염', tone: 'warning' },
  COLD: { label: '한파', tone: 'warning' },
} as const satisfies Record<string, BadgeLabel>;
