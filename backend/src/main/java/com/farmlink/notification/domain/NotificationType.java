package com.farmlink.notification.domain;

import java.util.Map;

public enum NotificationType {
  APPLICATION_RECEIVED("\"{title}\" 공고에 새 지원이 들어왔어요."),
  APPLICATION_ACCEPTED("\"{title}\" 공고 지원이 수락됐어요. 내 지원에서 구인자 연락처를 확인해 주세요."),
  APPLICATION_REJECTED("\"{title}\" 공고 지원이 거절됐어요."),
  APPLICATION_CANCELED_BY_WORKER("\"{title}\" 공고의 지원을 작업자가 취소했어요."),
  APPLICATION_CANCELED_BY_POSTER("\"{title}\" 공고 지원을 구인자가 취소했어요."),
  JOB_CANCELED("\"{title}\" 공고가 취소돼서 지원도 함께 취소됐어요."),
  JOB_APPROVED("\"{title}\" 공고가 승인돼서 모집을 시작했어요."),
  JOB_REJECTED("\"{title}\" 공고가 반려됐어요. 사유를 확인하고 수정해 주세요."),
  QUESTION_RECEIVED("\"{title}\" 공고에 새 문의가 들어왔어요."),
  QUESTION_ANSWERED("\"{title}\" 공고 문의에 답변이 달렸어요."),
  SETTLEMENT_PAID("\"{title}\" 공고의 정산이 지급 완료로 표시됐어요."),
  ATTENDANCE_NO_SHOW("\"{title}\" 공고 {workDate} 근무가 노쇼로 처리됐어요. 출근을 신고했다면 내 지원에서 이의를 제기할 수 있어요."),
  ATTENDANCE_DISPUTED("\"{title}\" 공고 {workDate} 근무의 노쇼 처리에 작업자가 이의를 제기했어요. 관리자가 판정해요."),
  DISPUTE_RESULT_TO_POSTER("\"{title}\" 공고 {workDate} 근무의 이의를 관리자가 {result}."),
  DISPUTE_RESULT_TO_WORKER("\"{title}\" 공고 {workDate} 근무의 이의를 관리자가 {result}."),
  AUTO_ATTENDANCE_SOON("\"{title}\" 공고에 처리하지 않은 근무가 있어요. 하루 뒤 자동으로 출근 처리되니 출근 체크에서 확인해 주세요.");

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
    return message.replace("{title}", jobTitle);
  }
}
