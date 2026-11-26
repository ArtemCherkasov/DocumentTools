package com.documenttools.dto;

/**
 * DTO representing a single block on the page.
 * Mirrors the frontend block object: {id, type, x, y, width, height, text, src, zIndex, style}.
 */
public class BlockDto {

    private int           id;
    private String        type;     // 'text' | 'image'
    private double        x;
    private double        y;
    private double        width;
    private double        height;
    private String        text;
    private String        src;      // base64 data URL for image blocks
    private int           zIndex;
    private BlockStyleDto style;

    public int getId()              { return id; }
    public void setId(int v)        { id = v; }

    public String getType()         { return type; }
    public void setType(String v)   { type = v; }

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

    public BlockStyleDto getStyle() { return style; }
    public void setStyle(BlockStyleDto v) { style = v; }
}
