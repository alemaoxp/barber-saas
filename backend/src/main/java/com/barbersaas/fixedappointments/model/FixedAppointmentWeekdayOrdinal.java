package com.barbersaas.fixedappointments.model;

public enum FixedAppointmentWeekdayOrdinal {
    FIRST(1),
    SECOND(2),
    THIRD(3),
    FOURTH(4),
    LAST(null);

    private final Integer weekNumber;

    FixedAppointmentWeekdayOrdinal(Integer weekNumber) {
        this.weekNumber = weekNumber;
    }

    public Integer weekNumber() {
        return weekNumber;
    }
}
