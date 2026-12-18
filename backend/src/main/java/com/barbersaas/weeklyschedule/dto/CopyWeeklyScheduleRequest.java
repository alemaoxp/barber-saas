package com.barbersaas.weeklyschedule.dto;

import java.time.DayOfWeek;
import java.util.List;

public record CopyWeeklyScheduleRequest(DayOfWeek sourceDay, List<DayOfWeek> targetDays) {}
