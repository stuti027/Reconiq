package com.reconiq.reconciliation.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Started with --audit.checkpoint.initialize=true, the service creates the first checkpoint and stops.
 * It is a separate step, not something the service does when the file is missing: otherwise deleting the file and the
 * database together would look like a new installation.
 */
@Component
@ConditionalOnProperty("audit.checkpoint.initialize")
class AuditCheckpointInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuditCheckpointInitializer.class);

    private final AuditService auditService;
    private final ConfigurableApplicationContext context;

    AuditCheckpointInitializer(AuditService auditService, ConfigurableApplicationContext context) {
        this.auditService = auditService;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        AuditRecord first = auditService.initializeCheckpoint();
        log.info("Audit checkpoint created at audit record {}. Start the service normally now.",
                first.getSequenceNumber());
        System.exit(SpringApplication.exit(context, () -> 0));
    }
}
