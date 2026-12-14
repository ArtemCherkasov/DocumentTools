package converter.adapters.pdfbox;

import org.apache.fontbox.ttf.OTFParser;
import org.apache.fontbox.ttf.OpenTypeFont;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * Идентичность шрифта PDF для DOCX: имя, понятное Word, жирность и курсив.
 * У подмножеств вида {@code CIDFont+F1} настоящее имя читается из встроенного
 * файла шрифта (name-таблица TrueType/OpenType).
 */
record PdfFontIdentity(String name, boolean bold, boolean italic) {

    static PdfFontIdentity of(PDFont font) {
        PDFontDescriptor descriptor = font.getFontDescriptor();
        String rawName = font.getName();
        String descriptorName = descriptor == null ? null : descriptor.getFontName();
        String embeddedName = embeddedName(descriptor);
        String candidate = firstUsable(embeddedName, descriptorName, rawName);

        String lower = (safe(rawName) + " " + safe(descriptorName) + " " + safe(embeddedName))
                .toLowerCase(Locale.ROOT);
        boolean bold = lower.contains("bold") || lower.contains("black")
                || (descriptor != null && descriptor.getFontWeight() >= 600);
        boolean italic = lower.contains("italic") || lower.contains("oblique")
                || (descriptor != null && descriptor.isItalic());
        return new PdfFontIdentity(FontNames.clean(candidate), bold, italic);
    }

    /** Имя из встроенного TrueType/OpenType-файла или null. */
    private static String embeddedName(PDFontDescriptor descriptor) {
        if (descriptor == null) {
            return null;
        }
        try {
            if (descriptor.getFontFile2() != null) {
                try (InputStream in = descriptor.getFontFile2().createInputStream()) {
                    return preferredName(new TTFParser().parseEmbedded(in));
                }
            }
            if (descriptor.getFontFile3() != null) {
                try (InputStream in = descriptor.getFontFile3().createInputStream();
                     RandomAccessReadBuffer buffer = new RandomAccessReadBuffer(in)) {
                    OpenTypeFont font = new OTFParser().parse(buffer);
                    return preferredName(font);
                }
            }
        } catch (IOException | RuntimeException exception) {
            // экзотические или битые встроенные шрифты — используем имена из PDF
        }
        return null;
    }

    private static String preferredName(TrueTypeFont font) throws IOException {
        if (font.getNaming() != null) {
            String postScript = font.getNaming().getPostScriptName();
            if (postScript != null && !postScript.isBlank()) {
                return postScript;
            }
            String family = font.getNaming().getFontFamily();
            if (family != null && !family.isBlank()) {
                return family;
            }
        }
        return font.getName();
    }

    private static String firstUsable(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank() && !isGeneric(candidate)) {
                return candidate;
            }
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return null;
    }

    /** Служебные имена подмножеств вроде F1, C2_0, CIDFont+F1. */
    private static boolean isGeneric(String name) {
        String value = name;
        int plus = value.indexOf('+');
        if (plus >= 0) {
            value = value.substring(plus + 1);
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.matches("f\\d+")
                || lower.matches("c\\d+(_\\d+)?")
                || lower.matches("cidfont.*")
                || lower.matches("font\\d*")
                || lower.matches("tt\\d+");
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
