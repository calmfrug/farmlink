package com.farmlink.notification.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum NotificationType {
  APPLICATION_RECEIVED("\"{title}\" 공고에 새 지원이 들어왔습니다."),
  APPLICATION_ACCEPTED("\"{title}\" 공고 지원이 수락되었습니다. 내 지원에서 구인자 연락처를 확인하세요."),
  APPLICATION_REJECTED("\"{title}\" 공고 지원이 거절되었습니다."),
  APPLICATION_CANCELED_BY_WORKER("\"{title}\" 공고의 지원을 작업자가 취소했습니다."),
  REMAINING_DAYS_CANCELED("\"{title}\" 공고의 남은 근무를 작업자가 취소했습니다. 처리하지 않은 지난 근무를 출근 체크에서 처리해 주세요."),
  APPLICATION_CANCELED_BY_POSTER("\"{title}\" 공고 지원을 구인자가 취소했습니다."),
  APPLICATION_EXPIRED("\"{title}\" 공고 지원이 구인자의 답이 없어 자동으로 취소되었습니다."),
  APPLICATION_RECRUITING_CLOSED("\"{title}\" 공고 지원이 첫 작업일까지 수락되지 않아 자동으로 취소되었습니다."),
  JOB_CANCELED("\"{title}\" 공고가 취소되어 지원도 함께 취소되었습니다."),
  JOB_HIDDEN("\"{title}\" 공고를 관리자가 내렸습니다. 사유를 확인해 주세요."),
  JOB_HIDDEN_TO_WORKER(
      "\"{title}\" 공고를 관리자가 내렸습니다. 끝나지 않은 지원과 남은 근무일은 그대로이니 일하러 가기 전에 구인자에게 확인하세요."),
  JOB_BLINDED("\"{title}\" 공고에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다."),
  JOB_UNBLINDED("\"{title}\" 공고가 다시 검색에 나옵니다."),
  SEEKER_POST_BLINDED("\"{title}\" 구직 글에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다."),
  SEEKER_POST_UNBLINDED("\"{title}\" 구직 글이 다시 검색에 나옵니다."),
  SEEKER_POST_HIDDEN("\"{title}\" 구직 글을 관리자가 내렸어요. 내 구직 글에서 사유를 확인해 주세요."),
  QUESTION_RECEIVED("\"{title}\" 공고에 새 문의가 들어왔습니다."),
  QUESTION_ANSWERED("\"{title}\" 공고 문의에 답변이 달렸습니다."),
  SETTLEMENT_PAID("\"{title}\" 공고의 정산이 지급 완료로 표시되었습니다."),
  OFFER_RECEIVED("\"{title}\" 공고로 일 제안이 왔어요."),
  OFFER_CANCELED("\"{title}\" 공고의 일 제안을 구인자가 철회했어요."),
  OFFER_ACCEPTED("\"{title}\" 공고로 보낸 제안을 구직자가 수락했어요. 근무가 확정됐어요."),
  OFFER_DECLINED("\"{title}\" 공고로 보낸 제안을 구직자가 거절했어요."),
  ATTENDANCE_NO_SHOW("\"{title}\" 공고 {workDate} 근무가 노쇼로 처리되었습니다. 출근을 신고했다면 내 지원에서 이의를 제기할 수 있습니다."),
  ATTENDANCE_DISPUTED("\"{title}\" 공고 {workDate} 근무의 노쇼 처리에 작업자가 이의를 제기했습니다. 관리자가 판정합니다."),
  DISPUTE_RESULT_TO_POSTER("\"{title}\" 공고 {workDate} 근무의 이의를 관리자가 {result}."),
  DISPUTE_RESULT_TO_WORKER("\"{title}\" 공고 {workDate} 근무의 이의를 관리자가 {result}."),
  AUTO_ATTENDANCE_SOON("\"{title}\" 공고에 처리하지 않은 근무가 있습니다. 하루 뒤 자동으로 출근 처리되니 출근 체크에서 확인해 주세요."),
  AUTO_ATTENDED("\"{title}\" 공고에 처리하지 않은 근무가 있어 자동으로 출근 처리했습니다. 지원자 관리에서 확인하세요."),
  BACKFILL_ACCEPTED_TO_WORKER("\"{title}\" 공고에 자리가 나서 지원이 자동으로 수락되었습니다. 내 지원에서 구인자 연락처를 확인하세요."),
  GRADE_UP("등급이 올라 {grade} 등급이 되었습니다. 내 정보에서 다음 등급 기준을 확인하세요."),
  GRADE_DOWN("등급이 내려가 {grade} 등급이 되었습니다. 내 정보에서 등급 기준을 확인하세요."),
  BACKFILL_ACCEPTED_TO_POSTER(
      "\"{title}\" 공고에서 취소된 자리에 대기 지원 {count}건이 자동으로 수락되었습니다. 지원자 관리에서 확인하세요."),
  WEATHER_ALERT("\"{title}\" {workDate} 작업일에 {reason} 예보가 있어요. 공고에서 예보를 확인하세요."),
  WORK_REMINDER("내일({workDate}) \"{title}\" 일이 있어요. 시간과 장소를 확인하세요.");

  private static final Set<NotificationType> EXTERNAL =
      EnumSet.of(
          APPLICATION_RECEIVED,
          APPLICATION_ACCEPTED,
          APPLICATION_REJECTED,
          APPLICATION_CANCELED_BY_WORKER,
          REMAINING_DAYS_CANCELED,
          APPLICATION_CANCELED_BY_POSTER,
          JOB_CANCELED,
          JOB_HIDDEN,
          JOB_HIDDEN_TO_WORKER,
          SEEKER_POST_HIDDEN,
          SETTLEMENT_PAID,
          ATTENDANCE_NO_SHOW,
          ATTENDANCE_DISPUTED,
          DISPUTE_RESULT_TO_POSTER,
          DISPUTE_RESULT_TO_WORKER,
          OFFER_RECEIVED,
          OFFER_ACCEPTED,
          BACKFILL_ACCEPTED_TO_WORKER,
          APPLICATION_EXPIRED,
          APPLICATION_RECRUITING_CLOSED,
          AUTO_ATTENDANCE_SOON,
          WORK_REMINDER,
          WEATHER_ALERT);

  private static final Set<NotificationType> BATCH_CREATED =
      EnumSet.of(
          AUTO_ATTENDANCE_SOON,
          APPLICATION_EXPIRED,
          APPLICATION_RECRUITING_CLOSED,
          WORK_REMINDER,
          WEATHER_ALERT);

  private final String template;

  NotificationType(String template) {
    this.template = template;
  }

  public String message(String jobTitle) {
    return template.replace("{title}", jobTitle);
  }

  public String message(String jobTitle, Map<String, String> params) {
    String message = template;
    for (Map.Entry<String, String> param : params.entrySet()) {
      message = message.replace("{" + param.getKey() + "}", param.getValue());
    }
    return jobTitle == null ? message : message.replace("{title}", jobTitle);
  }

  public boolean external() {
    return EXTERNAL.contains(this);
  }

  public boolean batchCreated() {
    return BATCH_CREATED.contains(this);
  }
}
