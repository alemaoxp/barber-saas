package com.barbersaas.weeklyschedule.mapper;

import com.barbersaas.weeklyschedule.dto.WeeklyScheduleDayDto;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleResponse;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleEntity;
import com.barbersaas.weeklyschedule.enums.WeeklyScheduleMode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class WeeklyScheduleMapper {

    public WeeklyScheduleResponse toResponse(List<WeeklyScheduleEntity> entities) {
        List<WeeklyScheduleDayDto> weeklySchedule = new ArrayList<>();

        for (WeeklyScheduleEntity entity : entities) {
            WeeklyScheduleDayDto dto = toDayDto(entity);

            weeklySchedule.add(dto);
        }

        return new WeeklyScheduleResponse(weeklySchedule);
    }

    public WeeklyScheduleDayDto toDayDto(WeeklyScheduleEntity entity) {
        WeeklyScheduleDayDto dto = new WeeklyScheduleDayDto(entity.getDayOfWeek(), entity.isWorkingDay(),
                entity.getStartTime(), entity.getEndTime(), entity.getBreakStartTime(), entity.getBreakEndTime());
        dto.setConfigurationMode(entity.getConfigurationMode() == null ? WeeklyScheduleMode.AUTO : entity.getConfigurationMode());
        dto.setDefaultDurationMinutes(entity.getDefaultDurationMinutes() > 0 ? entity.getDefaultDurationMinutes() : 30);
        return dto;
    }

    public void updateEntity(
            WeeklyScheduleEntity entity,
            WeeklyScheduleDayDto dto) {

        entity.setWorkingDay(dto.isWorkingDay());
        entity.setStartTime(dto.getStartTime());
        entity.setEndTime(dto.getEndTime());
        entity.setBreakStartTime(dto.getBreakStartTime());
        entity.setBreakEndTime(dto.getBreakEndTime());
        if (dto.getConfigurationMode() != null) entity.setConfigurationMode(dto.getConfigurationMode());
        if (dto.getDefaultDurationMinutes() > 0) entity.setDefaultDurationMinutes(dto.getDefaultDurationMinutes());
    }
}
