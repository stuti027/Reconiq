package com.reconiq.resolution.port.memory;

import com.reconiq.resolution.port.CanonicalStatusPort;

import java.util.List;

final class InMemoryCanonicalStatusAdapter implements CanonicalStatusPort {

    @Override
    public boolean haveSameFinalStatus(List<String> transactionIds) {
        return false;
    }
}
