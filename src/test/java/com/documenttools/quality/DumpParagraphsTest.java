package com.documenttools.quality;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayInputStream;

/**
 * Dumps paragraphs from generated and etalon DOCX for visual comparison.
 */
class DumpParagraphsTest {

    public static void main(String[] args) throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        Path genPath = projectRoot.resolve("tmp/to.docx");
        Path etalonPath = projectRoot.resolve("tmp/etalon_to.docx");

        System.out.println("=== GENERATED (tmp/to.docx) ===");
        dump(genPath);

        System.out.println();
        System.out.println("=== ETALON (tmp/etalon_to.docx) ===");
        dump(etalonPath);
    }

    private static void dump(Path path) throws Exception {
        byte[] bytes = Files.readAllBytes(path);
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var paras = docx.getParagraphs();
            int start = -1;
            for (int i = 0; i < paras.size(); i++) {
                String text = paras.get(i).getText().strip();
                if (text.contains("Основания для возврата") || 
                    (start < 0 && text.contains("Отказ от договора"))) {
                    start = i;
                    break;
                }
            }
            if (start < 0) {
                System.out.println("Block not found! Dumping last 30 paragraphs:");
                start = Math.max(0, paras.size() - 30);
            }
            int end = Math.min(paras.size(), start + 35);
            for (int i = start; i < end; i++) {
                String text = paras.get(i).getText().strip();
                String truncated = text.length() > 120 ? text.substring(0, 120) : text;
                System.out.printf("[%d] '%s'%n", i, truncated);
            }
        }
    }
}
