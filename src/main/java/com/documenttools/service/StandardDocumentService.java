package com.documenttools.service;

import com.documenttools.dto.StandardDocumentInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * StandardDocumentService — Reads standard document JSON templates from
 * the classpath directory standardDocuments/.
 */
@Service
public class StandardDocumentService {

    private static final String RESOURCE_PATTERN = "classpath:standardDocuments/*.json";
    private final ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * List all available standard documents with their names.
     */
    public List<StandardDocumentInfo> listStandardDocuments() throws IOException {
        List<StandardDocumentInfo> result = new ArrayList<>();
        Resource[] resources = resolver.getResources(RESOURCE_PATTERN);

        for (Resource resource : resources) {
            String filename = resource.getFilename();
            String name = "";
            try (InputStream is = resource.getInputStream()) {
                JsonNode root = objectMapper.readTree(is);
                if (root.has("name")) {
                    name = root.get("name").asText("");
                }
            } catch (IOException e) {
                // skip unreadable files
            }
            StandardDocumentInfo info = new StandardDocumentInfo();
            info.setName(name);
            info.setFilename(filename);
            result.add(info);
        }
        return result;
    }

    /**
     * Get the raw JSON content of a standard document by filename.
     */
    public String getStandardDocument(String filename) throws IOException {
        Resource[] resources = resolver.getResources(RESOURCE_PATTERN);
        for (Resource resource : resources) {
            if (filename.equals(resource.getFilename())) {
                try (InputStream is = resource.getInputStream()) {
                    return new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new IOException("Standard document not found: " + filename);
    }
}
