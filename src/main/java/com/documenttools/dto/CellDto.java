package com.documenttools.dto;

/**
 * DTO representing a single table cell.
 */
public class CellDto {

    private String        text;
    private BlockStyleDto style;

    public String getText()          { return text; }
    public void setText(String v)    { text = v; }

    public BlockStyleDto getStyle()  { return style; }
    public void setStyle(BlockStyleDto v) { style = v; }
}
