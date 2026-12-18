package com.barbersaas.fixedappointments.service;

import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "fixed-appointments.materializer",
        name = "enabled",
        matchIfMissing = true)
public class FixedAppointmentMaterializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(FixedAppointmentMaterializer.class);
    private final FixedAppointmentSeriesRepository series;
    private final FixedAppointmentSeriesService service;

    public FixedAppointmentMaterializer(FixedAppointmentSeriesRepository series,
                                        FixedAppointmentSeriesService service) {
        this.series = series;
        this.service = service;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void afterStartup() {
        materializeDueOccurrences();
    }

    @Scheduled(fixedDelay = 3_600_000L)
    public void materializeDueOccurrences() {
        for (FixedAppointmentSeriesEntity item : series.findAll()) {
            if (item.getStatus() != FixedAppointmentSeriesStatus.ACTIVE) continue;
            try {
                service.materializeSeries(item.getId());
            } catch (RuntimeException exception) {
                LOGGER.warn("Não foi possível materializar uma série fixa {}: {}.", item.getId(),
                        exception.getClass().getSimpleName());
            }
        }
    }
}
