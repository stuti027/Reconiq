package com.reconiq.resolution;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.TimeZone;

import org.junit.jupiter.api.Test;

class UtcTimeZoneTest {

    @Test
    void serviceRunsInUtcOnAnIndianMachine() {
        TimeZone before = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Calcutta"));
            ResolutionServiceApplication.useUtc();
            assertEquals("UTC", TimeZone.getDefault().getID());
        } finally {
            TimeZone.setDefault(before);
        }
    }
}
