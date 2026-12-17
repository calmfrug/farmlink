import { describe, expect, it } from 'vitest';
import {
  ADMIN_ACTION,
  APPLICATION_STATUS,
  ATTENDANCE,
  BATCH_STATUS,
  CANCELED_BY,
  CHECKED_BY,
  CHECKIN_TYPE,
  DISPUTE_STATUS,
  GRADE,
  gradeLabel,
  GRADE_CHANGE_TYPE,
  JOB_STATUS,
  MEMBER_STATUS,
  MEMBER_TYPE,
  REPORT_DIRECTION,
  REPORT_STATUS,
  SETTLEMENT_STATUS,
} from './labels';

describe('labels', () => {
  it.each([
    ['공고', 'OPEN', '모집중', 'success', JOB_STATUS],
    ['공고', 'CLOSED', '마감', 'neutral', JOB_STATUS],
    ['공고', 'COMPLETED', '완료', 'neutral', JOB_STATUS],
    ['공고', 'CANCELED', '취소', 'neutral', JOB_STATUS],
    ['공고', 'HIDDEN', '내림', 'danger', JOB_STATUS],
    ['지원', 'APPLIED', '신청', 'warning', APPLICATION_STATUS],
    ['지원', 'ACCEPTED', '수락', 'success', APPLICATION_STATUS],
    ['지원', 'REJECTED', '거절', 'danger', APPLICATION_STATUS],
    ['지원', 'CANCELED', '취소', 'neutral', APPLICATION_STATUS],
    ['지원', 'COMPLETED', '근무완료', 'neutral', APPLICATION_STATUS],
    ['지원', 'NO_SHOW', '노쇼', 'danger', APPLICATION_STATUS],
    ['출근', 'ATTENDED', '출근', 'success', ATTENDANCE],
    ['출근', 'NO_SHOW', '노쇼', 'danger', ATTENDANCE],
    ['출근', 'PENDING', '미처리', 'neutral', ATTENDANCE],
    ['출근', 'DISPUTED', '이의 제기', 'warning', ATTENDANCE],
    ['신고', 'RECEIVED', '접수', 'warning', REPORT_STATUS],
    ['신고', 'ACCEPTED', '승인', 'success', REPORT_STATUS],
    ['신고', 'DISMISSED', '기각', 'neutral', REPORT_STATUS],
    ['회원', 'ACTIVE', '정상', 'success', MEMBER_STATUS],
    ['회원', 'SUSPENDED', '정지', 'danger', MEMBER_STATUS],
    ['회원', 'WITHDRAWN', '탈퇴', 'neutral', MEMBER_STATUS],
    ['정산', 'UNPAID', '미지급', 'warning', SETTLEMENT_STATUS],
    ['정산', 'PAID', '지급 완료', 'success', SETTLEMENT_STATUS],
    ['배치 실행·단계', 'STARTED', '실행 중', 'warning', BATCH_STATUS],
    ['배치 실행·단계', 'COMPLETED', '완료', 'success', BATCH_STATUS],
    ['배치 실행·단계', 'FAILED', '실패', 'danger', BATCH_STATUS],
    ['출근 이의', 'RECEIVED', '접수', 'warning', DISPUTE_STATUS],
    ['출근 이의', 'ACCEPTED', '인정', 'success', DISPUTE_STATUS],
    ['출근 이의', 'DISMISSED', '기각', 'neutral', DISPUTE_STATUS],
  ])(
    '(ID 없음) Given %s 배지 표, When %s 조회, Then 라벨 "%s"와 톤 %s다',
    (_target, value, label, tone, map: Readonly<Record<string, unknown>>) => {
      expect(map[value]).toEqual({ label, tone });
    },
  );

  it.each([
    ['SPROUT', '새싹', 'default'],
    ['NORMAL', '일반', 'default'],
    ['GOOD', '우수', 'green'],
    ['BEST', '최우수', 'yellow'],
  ])(
    '(ID 없음) Given 등급 표, When %s 조회, Then 라벨 "%s"와 Token 색 %s다',
    (value, label, color) => {
      expect(Object.entries(GRADE)).toContainEqual([value, { label, color }]);
    },
  );

  it.each([
    ['GOOD', '우수'],
    [null, '-'],
    [undefined, '-'],
    ['UNKNOWN', 'UNKNOWN'],
  ])('(ID 없음) Given 등급 코드 %s, When 라벨 조회, Then "%s"다', (code, label) => {
    expect(gradeLabel(code)).toBe(label);
  });

  it('[JOB-03] Given 공고 상태 배지 목록, When 라벨 표를 확인, Then PENDING·REJECTED 공고 라벨은 없다', () => {
    expect(Object.keys(JOB_STATUS)).toEqual(['OPEN', 'CLOSED', 'COMPLETED', 'CANCELED', 'HIDDEN']);
  });

  it.each([
    ['지원 취소 주체', 'APPLICANT', '본인', CANCELED_BY],
    ['지원 취소 주체', 'POSTER', '구인자', CANCELED_BY],
    ['지원 취소 주체', 'SYSTEM', '자동', CANCELED_BY],
    ['신고 방향', 'REPORTER_TO_TARGET', '신고자→피신고자', REPORT_DIRECTION],
    ['신고 방향', 'TARGET_TO_REPORTER', '피신고자→신고자', REPORT_DIRECTION],
    ['등급 변경', 'AUTO', '자동', GRADE_CHANGE_TYPE],
    ['등급 변경', 'MANUAL', '관리자 지정', GRADE_CHANGE_TYPE],
    ['관리자 처리', 'CREATE', '등록', ADMIN_ACTION],
    ['관리자 처리', 'UPDATE', '수정', ADMIN_ACTION],
    ['관리자 처리', 'SUSPEND', '정지', ADMIN_ACTION],
    ['관리자 처리', 'RESUME', '해제', ADMIN_ACTION],
    ['관리자 처리', 'WITHDRAW', '탈퇴 처리', ADMIN_ACTION],
    ['관리자 처리', 'GRADE', '등급 지정', ADMIN_ACTION],
    ['관리자 처리', 'PASSWORD_RESET', '임시 비밀번호 발급', ADMIN_ACTION],
    ['관리자 처리', 'RESET_DISMISS', '재설정 요청 무시', ADMIN_ACTION],
    ['출근 처리 주체', 'SYSTEM', '자동 처리', CHECKED_BY],
    ['출근 처리 주체', 'ADMIN', '관리자 판정', CHECKED_BY],
    ['출근 신고 방식', 'SELF', '코드 없음', CHECKIN_TYPE],
    ['출근 신고 방식', 'CODE', '현장 확인', CHECKIN_TYPE],
    ['회원 유형', 'USER', '일반회원', MEMBER_TYPE],
    ['회원 유형', 'ADMIN', '관리자', MEMBER_TYPE],
  ])(
    '(ID 없음) Given %s 글자 표, When %s 조회, Then 배지 없이 글자 "%s"다',
    (_target, value, label, map: Readonly<Record<string, unknown>>) => {
      expect(map[value]).toBe(label);
    },
  );
});
