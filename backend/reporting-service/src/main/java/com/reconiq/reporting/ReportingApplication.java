package com.reconiq.reporting;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;

@SpringBootApplication(exclude = OAuth2ResourceServerAutoConfiguration.class)
public class ReportingApplication {

    public static void main(String[] args) {
        useUtc();
        SpringApplication.run(ReportingApplication.class, args);
    }

    /**
     * The service always runs in UTC, whatever the machine's zone. The Postgres driver sends the JVM's zone when it
     * connects; on an IST Windows machine Java names it "Asia/Calcutta", an old alias that the pgvector (Debian
     * trixie) Postgres image rejects, so every connection failed. All times here are UTC anyway; IST is applied
     * explicitly (SQL "AT TIME ZONE 'Asia/Kolkata'", and in the UI).
     */
    static void useUtc() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }
}
