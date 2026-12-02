package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.graphics.state.PDGraphicsState;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * StyledTextExtractor — Extends PDFTextStripper to capture font name, size,
 * bold/italic, and X/Y coordinates for each text fragment. Produces a list
 * of StyledLine objects per page, grouping fragments into lines by Y-coordinate.
 */
public class StyledTextExtractor extends PDFTextStripper {

    /** Raw fragment collected during writeString, grouped into lines later */
    private record RawFragment(
            String text, String fontName, float fontSize,
            boolean bold, boolean italic, String color,
            float x, float y, float width
    ) {}

    private final List<RawFragment> rawFragments = new ArrayList<>();
    private float pageLeftMargin = 0;
    private float pageRightMargin = 0;
    private String currentColor = "000000";

    public StyledTextExtractor() throws IOException {
        super();
        setSortByPosition(true);
    }

    /**
     * Extract styled lines from a single page (1-based index).
     */
    public List<StyledLine> extractPage(PDDocument pdf, int pageNum) throws IOException {
        rawFragments.clear();
        PDRectangle mediaBox = pdf.getPage(pageNum - 1).getMediaBox();
        pageLeftMargin = mediaBox.getLowerLeftX();
        pageRightMargin = mediaBox.getUpperRightX();

        setStartPage(pageNum);
        setEndPage(pageNum);
        getText(pdf);

        return groupIntoLines(rawFragments);
    }

    @Override
    protected void processTextPosition(TextPosition text) {
        // Capture current text color from graphics state
        try {
            PDGraphicsState gs = getGraphicsState();
            if (gs != null) {
                PDColor color = gs.getNonStrokingColor();
                String hex = colorToHex(color);
                if (hex.equals("000000")) {
                    // Try stroking color as fallback
                    PDColor strokeColor = gs.getStrokingColor();
                    String strokeHex = colorToHex(strokeColor);
                    if (!strokeHex.equals("000000")) {
                        hex = strokeHex;
                    }
                }
                currentColor = hex;
            }
        } catch (Exception e) {
            currentColor = "000000";
        }
        super.processTextPosition(text);
    }

    /**
     * Convert a PDColor to a hex RGB string.
     */
    private String colorToHex(PDColor color) {
        if (color == null) return "000000";
        try {
            float[] components = color.getComponents();
            if (components == null || components.length == 0) return "000000";

            if (components.length >= 4) {
                // CMYK to RGB conversion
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

    private int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    @Override
    protected void writeString(String text, List<TextPosition> textPositions) {
        if (textPositions == null || textPositions.isEmpty()) return;

        StringBuilder currentText = new StringBuilder();
        String currentFontName = null;
        float currentFontSize = -1;
        boolean currentBold = false;
        boolean currentItalic = false;
        float fragX = Float.MAX_VALUE;
        float fragY = 0;
        float fragWidth = 0;

        // Compute one stable font size for this entire writeString call
        float stableFontSize = computeStableFontSize(textPositions);
        String fragColor = currentColor;

        for (TextPosition tp : textPositions) {
            try {
                String ch = tp.getUnicode();
                if (ch == null || ch.isEmpty()) continue;

                String fontName = resolveFontName(tp.getFont());
                float fontSize = stableFontSize;
                boolean bold = isBold(tp.getFont());
                boolean italic = isItalic(tp.getFont());

                // Flush fragment if font properties change
                if (currentFontName != null &&
                        (!fontName.equals(currentFontName) ||
                         Math.abs(fontSize - currentFontSize) > 2f ||
                         bold != currentBold ||
                         italic != currentItalic)) {
                    if (currentText.length() > 0) {
                        rawFragments.add(new RawFragment(
                                currentText.toString(), currentFontName,
                                currentFontSize, currentBold, currentItalic, fragColor,
                                fragX, fragY, fragWidth));
                    }
                    currentText.setLength(0);
                    fragX = Float.MAX_VALUE;
                    fragWidth = 0;
                }

                float x = tp.getXDirAdj();
                if (x < fragX) fragX = x;
                fragY = tp.getYDirAdj();
                fragWidth = (x + tp.getWidthDirAdj()) - fragX;

                currentText.append(ch);
                currentFontName = fontName;
                currentFontSize = fontSize;
                currentBold = bold;
                currentItalic = italic;
            } catch (Exception e) {
                // Skip problematic character
            }
        }

        if (currentText.length() > 0 && currentFontName != null) {
            rawFragments.add(new RawFragment(
                    currentText.toString(), currentFontName,
                    currentFontSize, currentBold, currentItalic, fragColor,
                    fragX, fragY, fragWidth));
        }
    }

    /**
     * Group raw fragments into lines by Y-coordinate, then sort by X within each line.
     */
    private List<StyledLine> groupIntoLines(List<RawFragment> fragments) {
        if (fragments.isEmpty()) return Collections.emptyList();

        // Sort by Y, then X
        List<RawFragment> sorted = new ArrayList<>(fragments);
        sorted.sort((a, b) -> {
            int cmp = Float.compare(a.y(), b.y());
            return cmp != 0 ? cmp : Float.compare(a.x(), b.x());
        });

        List<StyledLine> lines = new ArrayList<>();
        List<RawFragment> currentLineFrags = new ArrayList<>();
        float currentY = sorted.get(0).y();
        float tolerance = 3.0f; // 3pt tolerance for same line

        for (RawFragment rf : sorted) {
            if (Math.abs(rf.y() - currentY) > tolerance) {
                if (!currentLineFrags.isEmpty()) {
                    lines.add(buildLine(currentLineFrags));
                    currentLineFrags.clear();
                }
                currentY = rf.y();
            }
            currentLineFrags.add(rf);
        }
        if (!currentLineFrags.isEmpty()) {
            lines.add(buildLine(currentLineFrags));
        }

        return lines;
    }

    private StyledLine buildLine(List<RawFragment> lineFrags) {
        // Sort by X within the line
        lineFrags.sort((a, b) -> Float.compare(a.x(), b.x()));

        // Create one StyledFragment per RawFragment, preserving position.
        // Merge only truly adjacent fragments (gap < 1pt) with identical style
        // to avoid excessive run count while keeping position granularity.
        List<StyledFragment> fragments = new ArrayList<>();
        float startX = Float.MAX_VALUE;
        float endX = Float.MIN_VALUE;
        float y = 0;

        for (RawFragment rf : lineFrags) {
            if (rf.x() < startX) startX = rf.x();
            if (rf.x() + rf.width() > endX) endX = rf.x() + rf.width();
            y = rf.y();

            // Try to merge with the previous fragment if same style and adjacent
            if (!fragments.isEmpty()) {
                StyledFragment prev = fragments.get(fragments.size() - 1);
                float prevEndX = prev.x() + prev.width();
                float gap = rf.x() - prevEndX;
                boolean sameStyle =
                        prev.fontName().equals(rf.fontName()) &&
                        Math.abs(prev.fontSize() - rf.fontSize()) <= 2f &&
                        prev.bold() == rf.bold() &&
                        prev.italic() == rf.italic() &&
                        prev.color().equals(rf.color());
                if (sameStyle && gap >= -1f && gap <= 3f) {
                    // Merge: combine text (add space if gap > 0.5pt) and extend width
                    String mergedText = prev.text();
                    if (gap > 0.5f) mergedText += " ";
                    mergedText += rf.text();
                    float mergedWidth = (rf.x() + rf.width()) - prev.x();
                    fragments.set(fragments.size() - 1, new StyledFragment(
                            mergedText, prev.fontName(), prev.fontSize(),
                            prev.bold(), prev.italic(), prev.color(),
                            prev.x(), mergedWidth));
                    continue;
                }
            }

            fragments.add(new StyledFragment(
                    rf.text(), rf.fontName(), rf.fontSize(),
                    rf.bold(), rf.italic(), rf.color(),
                    rf.x(), rf.width()));
        }

        // Normalize font sizes within the line — the charWidth*2 heuristic
        // can produce slightly different sizes for different writeString calls.
        // Use the text-length-weighted median as the base size, and snap
        // all fragments to it unless they differ by more than 4pt.
        fragments = normalizeFontSizes(fragments);

        return new StyledLine(fragments, startX, endX, y);
    }

    /**
     * Normalize font sizes within a line to reduce per-fragment variation.
     * Fragments within 4pt of the dominant size are snapped to it.
     */
    private List<StyledFragment> normalizeFontSizes(List<StyledFragment> fragments) {
        if (fragments.size() <= 1) return fragments;

        // Find the dominant font size (weighted by text length)
        Map<Integer, Integer> sizeWeights = new HashMap<>();
        for (StyledFragment f : fragments) {
            int size = Math.round(f.fontSize());
            int weight = f.text() != null ? f.text().length() : 1;
            sizeWeights.merge(size, weight, Integer::sum);
        }
        int dominantSize = 12;
        int maxWeight = 0;
        for (var entry : sizeWeights.entrySet()) {
            if (entry.getValue() > maxWeight) {
                maxWeight = entry.getValue();
                dominantSize = entry.getKey();
            }
        }

        // Snap fragments to dominant size if within 4pt
        List<StyledFragment> normalized = new ArrayList<>(fragments.size());
        for (StyledFragment f : fragments) {
            float size = f.fontSize();
            if (Math.abs(size - dominantSize) <= 4f) {
                size = dominantSize;
            }
            normalized.add(new StyledFragment(
                    f.text(), f.fontName(), size,
                    f.bold(), f.italic(), f.color(),
                    f.x(), f.width()));
        }
        return normalized;
    }

    /**
     * Compute a single stable font size for all characters in a writeString call.
     * Uses the formula: actualSize = userSpaceWidth * fontSizeInPt / individualWidth
     * which accounts for CTM scaling. Falls back to getStringWidth approach,
     * then to a page-width-based heuristic.
     */
    private float computeStableFontSize(List<TextPosition> textPositions) {
        // Method 1: charWidth * 2 heuristic (averaged for stability).
        // For most fonts, average glyph width ≈ 0.5 * fontSize.
        // This works reliably even for CID/subset fonts where getStringWidth fails.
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
            // Average glyph width ≈ 0.55 * fontSize for most proportional fonts
            float estimated = (totalWidth / charCount) * 1.8f;
            if (estimated >= 4 && estimated <= 72) {
                return Math.round(estimated);
            }
        }

        // Method 2: getStringWidth approach (only if result is in body-text range)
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

        // Method 3: raw Tf size as last resort
        for (TextPosition tp : textPositions) {
            float tf = tp.getFontSize();
            if (tf >= 4 && tf <= 72) return Math.round(tf);
            break;
        }
        return 12f;
    }

    /**
     * Resolve the effective font size for a single character.
     * Kept for compatibility but now delegated to computeStableFontSize.
     */
    private float resolveFontSize(TextPosition tp) {
        // Best approach: compute from glyph width in user space via getStringWidth
        try {
            String ch = tp.getUnicode();
            if (ch != null && !ch.isEmpty()) {
                float emWidth = tp.getFont().getStringWidth(ch);
                if (emWidth > 0) {
                    float effective = tp.getWidthDirAdj() * 1000f / emWidth;
                    if (effective >= 4 && effective <= 72) {
                        return effective;
                    }
                }
            }
        } catch (Exception e) {
            // fall through
        }

        // Fallback: estimate from character width in user space.
        // For typical fonts, average char width ~ 0.5 * fontSize,
        // so fontSize ~ userSpaceCharWidth * 2.
        float userWidth = tp.getWidthDirAdj();
        if (userWidth > 0) {
            float estimated = userWidth * 2f;
            if (estimated >= 4 && estimated <= 72) {
                return estimated;
            }
        }

        // Last resort
        return 12f;
    }

    /**
     * Resolve a clean font name from a PDFont, stripping subset prefixes
     * and normalizing common names.
     */
    private String resolveFontName(PDFont font) {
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

        // Strip subset prefix (e.g., "ABCDEF+TimesNewRoman" → "TimesNewRoman")
        int plus = name.indexOf('+');
        if (plus >= 0 && plus < name.length() - 1) {
            name = name.substring(plus + 1);
        }

        // Strip weight/style suffixes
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

        // Normalize common font names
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

    private boolean isBold(PDFont font) {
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

    private boolean isItalic(PDFont font) {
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

    public float getPageLeftMargin() { return pageLeftMargin; }
    public float getPageRightMargin() { return pageRightMargin; }
}
