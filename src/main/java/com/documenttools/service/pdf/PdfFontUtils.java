package com.documenttools.service.pdf;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.state.PDGraphicsState;
import org.apache.pdfbox.text.TextPosition;

import java.util.List;

/**
 * PdfFontUtils — shared font/color/size utility methods extracted from
 * StyledTextExtractor for reuse by WordExtractor and other components.
 */
public final class PdfFontUtils {

    private PdfFontUtils() {}

    /**
     * Resolve a clean font name from a PDFont, stripping subset prefixes
     * and normalizing common names.
     */
    public static String resolveFontName(PDFont font) {
        String name = null;
        PDFontDescriptor desc = font.getFontDescriptor();
        if (desc != null) {
            name = desc.getFontName();
        }
        if (name == null || name.isEmpty()) {
            name = font.getName();
        }
        if (name == null || name.isEmpty()) {
            return "Times New Roman";
        }

        int plus = name.indexOf('+');
        if (plus >= 0 && plus < name.length() - 1) {
            name = name.substring(plus + 1);
        }

        name = name.replaceAll("-BoldItalic", "")
                   .replaceAll("-BoldOblique", "")
                   .replaceAll("-Bold", "")
                   .replaceAll("-Italic", "")
                   .replaceAll("-Oblique", "")
                   .replaceAll("-Regular", "")
                   .replaceAll(",Bold", "")
                   .replaceAll(",Italic", "")
                   .replaceAll("Bold", "")
                   .replaceAll("Italic", "")
                   .replaceAll("Oblique", "")
                   .trim();

        if (name.contains("TimesNewRoman") || name.contains("Times")) {
            return "Times New Roman";
        }
        if (name.contains("Arial") || name.contains("Helvetica")) {
            return "Arial";
        }
        if (name.contains("Courier") || name.contains("CourierNew")) {
            return "Courier New";
        }
        if (name.contains("Calibri")) {
            return "Calibri";
        }
        if (name.contains("Cambria")) {
            return "Cambria";
        }
        if (name.isEmpty()) {
            return "Times New Roman";
        }
        return name;
    }

    public static boolean isBold(PDFont font) {
        PDFontDescriptor desc = font.getFontDescriptor();
        if (desc != null) {
            if (desc.isForceBold()) return true;
            float weight = desc.getFontWeight();
            if (weight >= 700) return true;
            int flags = desc.getFlags();
            if ((flags & 16) != 0) return true;
        }
        String name = font.getName();
        if (name != null) {
            String lower = name.toLowerCase();
            return lower.contains("bold") || lower.contains("black") || lower.contains("heavy");
        }
        return false;
    }

    public static boolean isItalic(PDFont font) {
        PDFontDescriptor desc = font.getFontDescriptor();
        if (desc != null) {
            if (desc.isItalic()) return true;
            int flags = desc.getFlags();
            if ((flags & 64) != 0) return true;
        }
        String name = font.getName();
        if (name != null) {
            String lower = name.toLowerCase();
            return lower.contains("italic") || lower.contains("oblique");
        }
        return false;
    }

    public static String colorToHex(PDColor color) {
        if (color == null) return "000000";
        try {
            float[] components = color.getComponents();
            if (components == null || components.length == 0) return "000000";

            if (components.length >= 4) {
                float c = components[0];
                float m = components[1];
                float y = components[2];
                float k = components[3];
                int r = (int) ((1 - c * (1 - k) - k) * 255);
                int g = (int) ((1 - m * (1 - k) - k) * 255);
                int b = (int) ((1 - y * (1 - k) - k) * 255);
                return String.format("%02X%02X%02X", clamp(r), clamp(g), clamp(b));
            } else if (components.length >= 3) {
                int r = (int) (components[0] * 255);
                int g = (int) (components[1] * 255);
                int b = (int) (components[2] * 255);
                return String.format("%02X%02X%02X", clamp(r), clamp(g), clamp(b));
            } else if (components.length >= 1) {
                int v = (int) (components[0] * 255);
                return String.format("%02X%02X%02X", v, v, v);
            }
        } catch (Exception e) {
            // fall through
        }
        return "000000";
    }

    public static String resolveColor(PDGraphicsState gs) {
        if (gs == null) return "000000";
        try {
            PDColor color = gs.getNonStrokingColor();
            String hex = colorToHex(color);
            if (hex.equals("000000")) {
                PDColor strokeColor = gs.getStrokingColor();
                String strokeHex = colorToHex(strokeColor);
                if (!strokeHex.equals("000000")) {
                    hex = strokeHex;
                }
            }
            return hex;
        } catch (Exception e) {
            return "000000";
        }
    }

    public static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /**
     * Compute a stable font size for a group of TextPositions.
     * Uses char-width heuristic as primary, getStringWidth as secondary.
     */
    public static float computeStableFontSize(List<TextPosition> textPositions) {
        float totalWidth = 0;
        int charCount = 0;
        for (TextPosition tp : textPositions) {
            String ch = tp.getUnicode();
            if (ch != null && !ch.isEmpty() && !ch.equals(" ")) {
                totalWidth += tp.getWidthDirAdj();
                charCount++;
            }
        }
        if (charCount > 0 && totalWidth > 0) {
            float estimated = (totalWidth / charCount) * 1.8f;
            if (estimated >= 4 && estimated <= 72) {
                return Math.round(estimated);
            }
        }

        for (TextPosition tp : textPositions) {
            try {
                String ch = tp.getUnicode();
                if (ch == null || ch.isEmpty()) continue;
                float emWidth = tp.getFont().getStringWidth(ch);
                if (emWidth > 0) {
                    float effective = tp.getWidthDirAdj() * 1000f / emWidth;
                    if (effective >= 4 && effective <= 20) {
                        return Math.round(effective);
                    }
                }
                break;
            } catch (Exception e) {
                break;
            }
        }

        for (TextPosition tp : textPositions) {
            float tf = tp.getFontSize();
            if (tf >= 4 && tf <= 72) return Math.round(tf);
            break;
        }
        return 12f;
    }
}
