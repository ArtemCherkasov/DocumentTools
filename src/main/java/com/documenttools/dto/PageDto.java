package com.documenttools.dto;

/**
 * DTO representing page dimensions.
 */
public class PageDto {

    private double  width;
    private double  height;
    private String  unit;

    public double getWidth()         { return width; }
    public void setWidth(double v)   { width = v; }

    public double getHeight()        { return height; }
    public void setHeight(double v)  { height = v; }

    public String getUnit()          { return unit; }
    public void setUnit(String v)    { unit = v; }
}
