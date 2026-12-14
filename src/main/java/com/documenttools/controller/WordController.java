package com.documenttools.controller;

import com.documenttools.service.WordService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * WordController — REST endpoint for PDF-to-Word conversion.
 *
 * POST /api/documents/pdf-to-word  →  accepts a PDF file, returns a DOCX file.
 */
@RestController
@RequestMapping("/api/documents")
public class WordController {

    private final WordService wordService;

    public WordController(WordService wordService) {
        this.wordService = wordService;
    }

    /**
     * Convert an uploaded PDF to a Word (.docx) document.
     *
     * @param file the uploaded PDF
     * @return DOCX file as binary download
     */
    @PostMapping("/pdf-to-word")
    public ResponseEntity<byte[]> pdfToWord(@RequestParam("file") MultipartFile file) {
        try {
            byte[] docxBytes = wordService.convertPdfToWord(file.getBytes());

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
            headers.setContentDisposition(ContentDisposition.attachment()
                    .filename("converted.docx")
                    .build());
            headers.setContentLength(docxBytes.length);

            return ResponseEntity.ok().headers(headers).body(docxBytes);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }
}
