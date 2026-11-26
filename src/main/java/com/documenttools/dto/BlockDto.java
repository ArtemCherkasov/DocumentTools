package com.documenttools.dto;

import java.util.List;

/**
 * DTO representing a single block on the page.
 * Mirrors the frontend block object.
 */
public class BlockDto {

    private int           id;
    private String        type;     // 'text' | 'image' | 'table'
    private int           pageId;
    private double        x;
    private double        y;
    private double        width;
    private double        height;
    private String        text;
    private String        src;      // base64 data URL for image blocks
    private int           zIndex;
    private boolean       editable;
    private int           opacity;
    private boolean       repeatInDocument;
    private BlockStyleDto style;

    // Table-specific fields
    private int             rows;
    private int             cols;
    private int             borderWidth;
    private List<Double>    columnRatios;
    private List<Double>    rowRatios;
    private List<CellDto>   cells;

    public int getId()              { return id; }
    public void setId(int v)        { id = v; }

    public String getType()         { return type; }
    public void setType(String v)   { type = v; }

    public int getPageId()          { return pageId; }
    public void setPageId(int v)    { pageId = v; }

    public double getX()            { return x; }
    public void setX(double v)      { x = v; }

    public double getY()            { return y; }
    public void setY(double v)      { y = v; }

    public double getWidth()        { return width; }
    public void setWidth(double v)  { width = v; }

    public double getHeight()       { return height; }
    public void setHeight(double v) { height = v; }

    public String getText()         { return text; }
    public void setText(String v)   { text = v; }

    public String getSrc()          { return src; }
    public void setSrc(String v)    { src = v; }

    public int getZIndex()          { return zIndex; }
    public void setZIndex(int v)    { zIndex = v; }

    public boolean isEditable()             { return editable; }
    public void setEditable(boolean v)      { editable = v; }

    public int getOpacity()                 { return opacity; }
    public void setOpacity(int v)           { opacity = v; }

    public boolean isRepeatInDocument()     { return repeatInDocument; }
    public void setRepeatInDocument(boolean v) { repeatInDocument = v; }

    public BlockStyleDto getStyle()         { return style; }
    public void setStyle(BlockStyleDto v)   { style = v; }

    public int getRows()                    { return rows; }
    public void setRows(int v)              { rows = v; }

    public int getCols()                    { return cols; }
    public void setCols(int v)              { cols = v; }

    public int getBorderWidth()             { return borderWidth; }
    public void setBorderWidth(int v)       { borderWidth = v; }

    public List<Double> getColumnRatios()   { return columnRatios; }
    public void setColumnRatios(List<Double> v) { columnRatios = v; }

    public List<Double> getRowRatios()      { return rowRatios; }
    public void setRowRatios(List<Double> v){ rowRatios = v; }

    public List<CellDto> getCells()         { return cells; }
    public void setCells(List<CellDto> v)   { cells = v; }
}
