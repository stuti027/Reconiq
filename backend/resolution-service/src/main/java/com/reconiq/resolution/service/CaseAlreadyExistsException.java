package com.reconiq.resolution.service;

public class CaseAlreadyExistsException extends RuntimeException {

    public CaseAlreadyExistsException(String caseId) {
        super("Case " + caseId + " already exists");
    }
}
