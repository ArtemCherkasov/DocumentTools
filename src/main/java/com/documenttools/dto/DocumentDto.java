package com.documenttools.dto;

import java.util.List;

/**
 * DTO representing the full document — mirrors the frontend toJSON() output.
 * Received by the REST controller for PDF generation.
 */
public class DocumentDto {

    private String      version;
    private PageDto     page;
    private List<BlockDto> blocks;

    public String getVersion()          { return version; }
    public void setVersion(String v)    { version = v; }

    public PageDto getPage()            { return page; }
    public void setPage(PageDto v)      { page = v; }

    public List<BlockDto> getBlocks()   { return blocks; }
    public void setBlocks(List<BlockDto> v) { blocks = v; }
}
