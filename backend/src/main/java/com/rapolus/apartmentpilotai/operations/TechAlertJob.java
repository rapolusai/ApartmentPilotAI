package com.rapolus.apartmentpilotai.operations;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.*;
/** Sends queued technician WhatsApp alerts every 20 seconds. Exists only when APP_WHATSAPP_ENABLED=true. */
@Component @ConditionalOnProperty(name="app.whatsapp.enabled",havingValue="true") public class TechAlertJob {
    private static final Logger LOG=LoggerFactory.getLogger(TechAlertJob.class);
    private final TechAlertService alerts;
    public TechAlertJob(TechAlertService alerts) {
        this.alerts=alerts;
    }
    @Scheduled(initialDelay=20000,fixedDelay=20000) public void tick() {
        try {
            alerts.sendPending();
        } catch(RuntimeException e) {
            LOG.error("Technician alert run failed ({})",e.getClass().getSimpleName());
        }
    }
}
