package com.reconiq.resolution.api;

import com.reconiq.resolution.api.dto.CaseResponse;
import com.reconiq.resolution.api.dto.CreateCaseRequest;
import com.reconiq.resolution.api.dto.UpdateCaseRequest;
import com.reconiq.resolution.port.CaseSnapshot;
import com.reconiq.resolution.service.CaseService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cases")
public class CaseController {

    private final CaseService caseService;

    public CaseController(CaseService caseService) {
        this.caseService = caseService;
    }

    @PostMapping
    public ResponseEntity<CaseResponse> createCase(
            @Valid @RequestBody CreateCaseRequest request) {

        CaseSnapshot snapshot = caseService.createCase(request);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(CaseResponse.from(snapshot));
    }

    @GetMapping
    public ResponseEntity<List<CaseResponse>> getAllCases() {

        List<CaseResponse> cases = caseService.getAllCases()
                .stream()
                .map(CaseResponse::from)
                .toList();

        return ResponseEntity.ok(cases);
    }

    @GetMapping("/{caseId}")
    public ResponseEntity<CaseResponse> getCase(
            @PathVariable String caseId) {

        return ResponseEntity.ok(
                CaseResponse.from(caseService.getCase(caseId))
        );
    }

    @PutMapping("/{caseId}")
    public ResponseEntity<CaseResponse> updateCase(
            @PathVariable String caseId,
            @Valid @RequestBody UpdateCaseRequest request) {

        CaseSnapshot snapshot = caseService.updateCase(caseId, request);

        return ResponseEntity.ok(CaseResponse.from(snapshot));
    }

    @DeleteMapping("/{caseId}")
    public ResponseEntity<Void> deleteCase(
            @PathVariable String caseId) {

        caseService.deleteCase(caseId);

        return ResponseEntity.noContent().build();
    }
}
