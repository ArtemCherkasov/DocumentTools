package com.documenttools.service.pdf;

/**
 * FontMapper — maps raw EX_CFF_* font names to real font names.
 * Detects bold/italic from name suffixes.
 */
public class FontMapper {

    public record FontMappingResult(String fontName, boolean forceBold, boolean forceItalic) {}

    public FontMappingResult map(String rawFontName) {
        if (rawFontName == null || rawFontName.isEmpty()) {
            return new FontMappingResult("Arial", false, false);
        }

        String name = rawFontName;
        boolean bold = false;
        boolean italic = false;

        // Detect bold/italic from suffix
        String lower = name.toLowerCase();
        if (lower.contains("bold") || lower.contains("black") || lower.contains("heavy")) {
            bold = true;
        }
        if (lower.contains("italic") || lower.contains("oblique") || lower.contains("ita")) {
            italic = true;
        }

        // Map EX_CFF_* names
        if (name.contains("Arial_Narrow") || name.contains("ArialNarrow")) {
            return new FontMappingResult("Arial Narrow", bold, italic);
        }
        if (name.contains("Times") || name.contains("Times_New_Roman")) {
            return new FontMappingResult("Times New Roman", bold, italic);
        }
        if (name.contains("AktivGrotesk") || name.contains("Aktiv_Grotesk")) {
            return new FontMappingResult("Arial", bold, italic);
        }
        if (name.contains("Webdings")) {
            return new FontMappingResult("Wingdings", false, false);
        }
        if (name.contains("ZapfDingbats") || name.contains("Zapf_Dingbats")) {
            return new FontMappingResult("Wingdings", false, false);
        }
        if (name.contains("Symbol")) {
            return new FontMappingResult("Wingdings", false, false);
        }
        if (name.contains("Courier")) {
            return new FontMappingResult("Courier New", bold, italic);
        }

        // Already a clean name — return as-is
        return new FontMappingResult(name, bold, italic);
    }
}
