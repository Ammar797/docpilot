package com.docpilot.generator.controller;

import com.docpilot.generator.model.GeneratedDoc;
import com.docpilot.generator.service.DocStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/docs")
@RequiredArgsConstructor
public class DocController {

    private final DocStorageService docStorageService;

    @GetMapping(value = "/{scanId}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> getDoc(
            @PathVariable Long scanId,
            @RequestParam(defaultValue = "QA") String type) {

        GeneratedDoc.DocType docType = GeneratedDoc.DocType.valueOf(type.toUpperCase());

        return docStorageService.getCached(scanId, docType)
                .map(html -> ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html))
                .orElse(ResponseEntity.notFound().build());
    }
}
