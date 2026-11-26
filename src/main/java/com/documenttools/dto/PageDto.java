package com.documenttools.dto;

/**
 * DTO representing page dimensions and orientation.
 */
public class PageDto {

    private int     id;
    private double  width;
    private double  height;
    private String  unit;
    private String  orientation; // 'portrait' | 'landscape'

    public int getId()             { return id; }
    public void setId(int v)       { id = v; }

    public double getWidth()       { return width; }
    public void setWidth(double v) { width = v; }

    public double getHeight()      { return height; }
    public void setHeight(double v){ height = v; }

    public String getUnit()        { return unit; }
    public void setUnit(String v)  { unit = v; }

    public String getOrientation()         { return orientation; }
    public void setOrientation(String v)   { orientation = v; }
}
