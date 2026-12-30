package com.reconiq.reconciliation;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ReconciliationServiceApplication {

    public static void main(String[] args) {
        useUtc();
        SpringApplication.run(ReconciliationServiceApplication.class, args);
    }

    /**
     * Always run in UTC, like the other services. The Postgres driver sends the JVM's zone when it connects. On an
     * IST Windows machine that is "Asia/Calcutta", an old name the pgvector Postgres image rejects, so the service
     * could not start. Stored times are absolute (timestamptz), so this changes no data.
     */
    static void useUtc() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }
}
