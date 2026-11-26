package com.documenttools.controller;

import com.documenttools.dto.StandardDocumentInfo;
import com.documenttools.service.StandardDocumentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;

/**
 * StandardDocumentController — REST endpoints for standard document templates.
 *
 * GET /api/standard-documents          → list of available templates
 * GET /api/standard-documents/{filename} → specific template JSON
 */
@RestController
@RequestMapping("/api/standard-documents")
public class StandardDocumentController {

    private final StandardDocumentService service;

    public StandardDocumentController(StandardDocumentService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<StandardDocumentInfo>> list() {
        try {
            return ResponseEntity.ok(service.listStandardDocuments());
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/{filename}")
    public ResponseEntity<String> getDocument(@PathVariable String filename) {
        try {
            String json = service.getStandardDocument(filename);
            return ResponseEntity.ok()
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .body(json);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
