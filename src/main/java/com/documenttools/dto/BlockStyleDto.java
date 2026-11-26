package com.documenttools.dto;

/**
 * DTO representing a block style — mirrors the frontend DEFAULT_STYLE object.
 */
public class BlockStyleDto {

    private String  fontFamily;
    private int     fontSize;
    private boolean bold;
    private boolean italic;
    private boolean underline;
    private boolean strikethrough;
    private String  align;       // 'left' | 'center' | 'right'
    private double  lineSpacing;
    private String  bgColor;
    private String  textColor;

    public String getFontFamily()      { return fontFamily; }
    public void setFontFamily(String v){ fontFamily = v; }

    public int getFontSize()           { return fontSize; }
    public void setFontSize(int v)     { fontSize = v; }

    public boolean isBold()            { return bold; }
    public void setBold(boolean v)     { bold = v; }

    public boolean isItalic()          { return italic; }
    public void setItalic(boolean v)   { italic = v; }

    public boolean isUnderline()       { return underline; }
    public void setUnderline(boolean v){ underline = v; }

    public boolean isStrikethrough()   { return strikethrough; }
    public void setStrikethrough(boolean v) { strikethrough = v; }

    public String getAlign()           { return align; }
    public void setAlign(String v)     { align = v; }

    public double getLineSpacing()     { return lineSpacing; }
    public void setLineSpacing(double v) { lineSpacing = v; }

    public String getBgColor()         { return bgColor; }
    public void setBgColor(String v)   { bgColor = v; }

    public String getTextColor()       { return textColor; }
    public void setTextColor(String v) { textColor = v; }
}
