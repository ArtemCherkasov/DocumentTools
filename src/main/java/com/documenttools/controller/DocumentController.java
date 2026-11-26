package com.documenttools.controller;

import com.documenttools.dto.DocumentDto;
import com.documenttools.service.PdfService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * DocumentController — REST endpoint for document operations.
 *
 * POST /api/documents/pdf  →  accepts the editor JSON, returns a PDF file.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final PdfService pdfService;

    public DocumentController(PdfService pdfService) {
        this.pdfService = pdfService;
    }

    /**
     * Generate a PDF from the document model.
     *
     * @param document the full document DTO (page + blocks)
     * @return PDF file as binary download
     */
    @PostMapping("/pdf")
    public ResponseEntity<byte[]> generatePdf(@RequestBody DocumentDto document) {
        try {
            byte[] pdfBytes = pdfService.generatePdf(document);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentDispositionFormData("attachment", "document.pdf");
            headers.setContentLength(pdfBytes.length);

            return ResponseEntity.ok().headers(headers).body(pdfBytes);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }
}
