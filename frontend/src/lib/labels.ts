export type Tone = 'accent' | 'success' | 'warning' | 'danger' | 'neutral';
export type BadgeLabel = { label: string; tone: Tone };

export const JOB_STATUS: Readonly<Record<string, BadgeLabel>> = {};
export const APPLICATION_STATUS: Readonly<Record<string, BadgeLabel>> = {};
export const ATTENDANCE: Readonly<Record<string, BadgeLabel>> = {};
export const REPORT_STATUS: Readonly<Record<string, BadgeLabel>> = {};
export const MEMBER_STATUS: Readonly<Record<string, BadgeLabel>> = {};
export const SETTLEMENT_STATUS: Readonly<Record<string, BadgeLabel>> = {};
export const BATCH_STATUS: Readonly<Record<string, BadgeLabel>> = {};
export const GRADE: Readonly<Record<string, BadgeLabel>> = {};
export const CANCELED_BY: Readonly<Record<string, string>> = {};
export const REPORT_DIRECTION: Readonly<Record<string, string>> = {};
export const GRADE_CHANGE_TYPE: Readonly<Record<string, string>> = {};
export const ADMIN_ACTION: Readonly<Record<string, string>> = {};
export const MEMBER_TYPE: Readonly<Record<string, string>> = {};
