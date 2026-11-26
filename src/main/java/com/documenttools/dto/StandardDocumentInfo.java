package com.documenttools.dto;

/**
 * DTO representing a standard document's metadata for listing.
 */
public class StandardDocumentInfo {

    private String name;
    private String filename;

    public String getName()             { return name; }
    public void setName(String v)       { name = v; }

    public String getFilename()         { return filename; }
    public void setFilename(String v)   { filename = v; }
}
