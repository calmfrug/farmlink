package com.farmlink.application.dto;

public sealed interface CheckInResult {

  record CheckedIn(ScheduleItem schedule) implements CheckInResult {}

  record CodeMismatch() implements CheckInResult {}
}
