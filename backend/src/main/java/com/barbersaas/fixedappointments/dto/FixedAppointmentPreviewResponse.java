package com.barbersaas.fixedappointments.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record FixedAppointmentPreviewResponse(
        String previewToken,
        long revision,
        LocalDate effectiveFrom,
        List<AppointmentChange> appointments,
        List<LocalDateTime> proposedOccurrences,
        List<LocalDate> skippedOccurrences) {
    public record AppointmentChange(UUID appointmentId, LocalDateTime currentDateTime,
                                    LocalDateTime proposedDateTime, String status) { }
}
