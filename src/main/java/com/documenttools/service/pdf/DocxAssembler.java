package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.ExtractedImage;
import com.documenttools.service.pdf.model.Hyperlink;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableData;
import com.documenttools.service.pdf.model.TextAlignment;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STUnderline;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * DocxAssembler — builds a complete XWPFDocument from analyzed pages.
 * Creates sections with header/footer parts, page breaks between pages.
 */
public class DocxAssembler {

    private static final float POINTS_TO_TWIPS = 20.0f;
    private final FontMapper fontMapper = new FontMapper();
    private NumberingHelper numberingHelper;

    public XWPFDocument assemble(List<AnalyzedPage> pages, PDDocument pdf,
                                  List<Hyperlink> hyperlinks,
                                  List<List<ExtractedImage>> pageImages) throws IOException {
        XWPFDocument docx = new XWPFDocument();
        if (pages.isEmpty()) return docx;

        setPageLayout(docx, pdf);
        numberingHelper = new NumberingHelper();

        // Group pages into sections by header/footer changes
        int sectionStart = 0;
        for (int i = 0; i < pages.size(); i++) {
            boolean sectionEnd = (i == pages.size() - 1) ||
                    !sameHeaderFooter(pages.get(i), pages.get(i + 1));

            // Render page content
            for (ContentBlock block : pages.get(i).content()) {
                if (block instanceof ContentBlock.ParagraphBlock pb) {
                    renderParagraph(docx, pb.paragraph(), pages.get(i).margins(),
                            filterHyperlinks(hyperlinks, pages.get(i).pageIndex()));
                } else if (block instanceof ContentBlock.TableBlock tb) {
                    renderTable(docx, tb.table());
                }
            }

            // Add images for this page inline after content
            if (pageImages != null && i < pageImages.size()) {
                for (ExtractedImage img : pageImages.get(i)) {
                    addInlineImage(docx, img, i);
                }
            }

            if (sectionEnd) {
                // Create header/footer for this section
                createHeaderFooter(docx, pages.get(sectionStart));

                if (i < pages.size() - 1) {
                    addSectionBreak(docx, pdf);
                }
                sectionStart = i + 1;
            }
        }

        return docx;
    }

    private boolean sameHeaderFooter(AnalyzedPage a, AnalyzedPage b) {
        return linesText(a.headerLines()).equals(linesText(b.headerLines())) &&
               linesText(a.footerLines()).equals(linesText(b.footerLines()));
    }

    private String linesText(List<StyledLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (StyledLine line : lines) {
            for (StyledFragment f : line.fragments()) sb.append(f.text());
        }
        return sb.toString().replaceAll("\\d", "#").trim();
    }

    private void createHeaderFooter(XWPFDocument docx, AnalyzedPage page) {
        try {
            XWPFHeaderFooterPolicy policy = docx.createHeaderFooterPolicy();

            if (!page.headerLines().isEmpty()) {
                XWPFParagraph[] headerParas = buildHeaderFooterParas(docx, page.headerLines(), page.margins());
                policy.createHeader(XWPFHeaderFooterPolicy.DEFAULT, headerParas);
            }
            if (!page.footerLines().isEmpty()) {
                XWPFParagraph[] footerParas = buildHeaderFooterParas(docx, page.footerLines(), page.margins());
                policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT, footerParas);
            }
        } catch (Exception e) {
            // Header/footer creation can fail if policy already exists
        }
    }

    private XWPFParagraph[] buildHeaderFooterParas(XWPFDocument docx, List<StyledLine> lines,
                                                     com.documenttools.service.pdf.model.PageMargins margins) {
        List<XWPFParagraph> paras = new ArrayList<>();
        for (StyledLine line : lines) {
            if (line.fragments().isEmpty()) continue;
            XWPFParagraph p = docx.createParagraph();

            StyledFragment prevFrag = null;
            for (StyledFragment frag : line.fragments()) {
                String text = frag.text();
                if (text == null || text.isEmpty()) continue;

                if (prevFrag != null) {
                    float prevEndX = prevFrag.x() + prevFrag.width();
                    float gap = frag.x() - prevEndX;
                    if (gap > 1.5f) {
                        int numSpaces = Math.max(1, (int) Math.round(gap / 3.5f));
                        XWPFRun spacer = p.createRun();
                        spacer.setText(" ".repeat(numSpaces));
                    }
                }

                XWPFRun run = p.createRun();
                run.setText(text);
                var fm = fontMapper.map(frag.fontName());
                run.setFontFamily(fm.fontName());
                run.setFontSize(Math.round(frag.fontSize()));
                if (frag.bold() || fm.forceBold()) run.setBold(true);
                if (frag.italic() || fm.forceItalic()) run.setItalic(true);
                String color = frag.color();
                if (color != null && !color.equals("000000")) {
                    run.setColor(color);
                }
                prevFrag = frag;
            }
            paras.add(p);
        }
        return paras.toArray(new XWPFParagraph[0]);
    }

    private void renderParagraph(XWPFDocument docx, Paragraph para,
                                  com.documenttools.service.pdf.model.PageMargins margins,
                                  List<Hyperlink> pageHyperlinks) {
        if (para.lines().isEmpty()) return;

        XWPFParagraph p = docx.createParagraph();
        p.setAlignment(toPoiAlignment(para.alignment()));

        if (para.isListItem()) {
            try {
                BigInteger numId = para.isNumbered()
                        ? numberingHelper.getNumberedNumId(docx)
                        : numberingHelper.getBulletNumId(docx);
                p.setNumID(numId);
            } catch (Exception ignored) {}
        }

        StyledLine firstLine = para.lines().get(0);
        float indentPt = Math.max(0, firstLine.startX() - margins.left());
        int indentTwips = (int) (indentPt * POINTS_TO_TWIPS);
        if (indentTwips > 20) {
            p.setIndentationLeft(indentTwips);
        }

        for (int li = 0; li < para.lines().size(); li++) {
            StyledLine line = para.lines().get(li);
            if (line.fragments().isEmpty()) continue;

            if (li > 0) {
                XWPFRun br = p.createRun();
                br.addBreak();
            }

            StyledFragment prevFrag = null;
            for (StyledFragment frag : line.fragments()) {
                String text = frag.text();
                if (text == null || text.isEmpty()) continue;

                if (prevFrag != null) {
                    float prevEndX = prevFrag.x() + prevFrag.width();
                    float gap = frag.x() - prevEndX;
                    if (gap > 1.5f) {
                        int numSpaces = Math.max(1, (int) Math.round(gap / 3.5f));
                        XWPFRun spacer = p.createRun();
                        spacer.setText(" ".repeat(numSpaces));
                    }
                }

                Hyperlink link = findHyperlink(frag, line.y(), pageHyperlinks);
                if (link != null) {
                    createHyperlinkRun(docx, p, text, frag, link);
                } else {
                    XWPFRun run = p.createRun();
                    run.setText(text);
                    var fm = fontMapper.map(frag.fontName());
                    run.setFontFamily(fm.fontName());
                    run.setFontSize(Math.round(frag.fontSize()));
                    if (frag.bold() || fm.forceBold()) run.setBold(true);
                    if (frag.italic() || fm.forceItalic()) run.setItalic(true);
                    String color = frag.color();
                    if (color != null && !color.equals("000000")) {
                        run.setColor(color);
                    }
                }
                prevFrag = frag;
            }
        }
    }

    private List<Hyperlink> filterHyperlinks(List<Hyperlink> all, int pageIndex) {
        List<Hyperlink> result = new ArrayList<>();
        if (all == null) return result;
        for (Hyperlink h : all) {
            if (h.pageIndex() == pageIndex) result.add(h);
        }
        return result;
    }

    private Hyperlink findHyperlink(StyledFragment frag, float fragY, List<Hyperlink> hyperlinks) {
        if (hyperlinks == null || hyperlinks.isEmpty()) return null;
        float fragX = frag.x();
        float fragEndX = frag.x() + frag.width();
        for (Hyperlink h : hyperlinks) {
            float hEndX = h.x() + h.width();
            float hEndY = h.y() + h.height();
            // Check both X and Y overlap
            boolean xOverlap = fragX < hEndX && fragEndX > h.x();
            boolean yOverlap = fragY >= h.y() - 5 && fragY <= hEndY + 5;
            if (xOverlap && yOverlap) {
                return h;
            }
        }
        return null;
    }

    private void createHyperlinkRun(XWPFDocument docx, XWPFParagraph p, String text,
                                     StyledFragment frag, Hyperlink link) {
        try {
            // Add external relationship for the URI
            String relId = docx.getPackagePart().addExternalRelationship(
                    link.uri(),
                    "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink"
            ).getId();

            // Create CTHyperlink in paragraph
            CTHyperlink hyperlink = p.getCTP().addNewHyperlink();
            hyperlink.setId(relId);

            // Create run inside hyperlink
            CTR ctr = hyperlink.addNewR();
            CTText ctText = ctr.addNewT();
            ctText.setStringValue(text);

            // Set formatting
            CTRPr rPr = ctr.addNewRPr();
            var fm = fontMapper.map(frag.fontName());
            rPr.addNewRFonts().setAscii(fm.fontName());
            rPr.addNewSz().setVal(BigInteger.valueOf(Math.round(frag.fontSize() * 2)));
            rPr.addNewColor().setVal("0000FF");
            rPr.addNewU().setVal(STUnderline.SINGLE);
        } catch (Exception e) {
            XWPFRun run = p.createRun();
            run.setText(text);
        }
    }

    private static final int PIXEL_TO_EMU = 9525;

    private void addInlineImage(XWPFDocument docx, ExtractedImage img, int pageIdx) {
        try {
            XWPFParagraph p = docx.createParagraph();
            p.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun run = p.createRun();
            run.addPicture(
                    new java.io.ByteArrayInputStream(img.pngBytes()),
                    XWPFDocument.PICTURE_TYPE_PNG,
                    "image_" + pageIdx + "_" + System.nanoTime() + ".png",
                    img.widthPx() * PIXEL_TO_EMU,
                    img.heightPx() * PIXEL_TO_EMU);
        } catch (Exception e) {
            // Skip image if embedding fails
        }
    }

    private ParagraphAlignment toPoiAlignment(TextAlignment alignment) {
        return switch (alignment) {
            case CENTER -> ParagraphAlignment.CENTER;
            case RIGHT -> ParagraphAlignment.RIGHT;
            case JUSTIFY -> ParagraphAlignment.BOTH;
            case LEFT -> ParagraphAlignment.LEFT;
        };
    }

    private void renderTable(XWPFDocument docx, TableData table) {
        List<List<com.documenttools.service.pdf.model.TableCell>> rows = table.rows();
        if (rows.isEmpty()) return;

        int numCols = rows.stream().mapToInt(List::size).max().orElse(0);
        if (numCols == 0) return;

        XWPFTable tbl = docx.createTable(rows.size(), numCols);

        for (int r = 0; r < rows.size(); r++) {
            List<com.documenttools.service.pdf.model.TableCell> row = rows.get(r);
            for (int c = 0; c < row.size() && c < numCols; c++) {
                var cell = row.get(c);
                XWPFTableCell tc = tbl.getRow(r).getCell(c);
                tc.setText(cell.text());

                if (!cell.text().isEmpty()) {
                    XWPFParagraph cp = tc.getParagraphs().get(0);
                    XWPFRun run = cp.getRuns().isEmpty() ? cp.createRun() : cp.getRuns().get(0);
                    run.setFontFamily(cell.fontName());
                    run.setFontSize(Math.round(cell.fontSize()));
                    if (cell.bold()) run.setBold(true);
                    if (cell.italic()) run.setItalic(true);
                    String color = cell.color();
                    if (color != null && !color.equals("000000")) {
                        run.setColor(color);
                    }
                }
            }
        }
    }

    private void addSectionBreak(XWPFDocument docx, PDDocument pdf) {
        List<XWPFParagraph> paragraphs = docx.getParagraphs();
        if (paragraphs.isEmpty()) return;

        XWPFParagraph last = paragraphs.get(paragraphs.size() - 1);
        CTP ctP = last.getCTP();
        CTPPr pPr = ctP.isSetPPr() ? ctP.getPPr() : ctP.addNewPPr();
        CTSectPr sectPr = pPr.isSetSectPr() ? pPr.getSectPr() : pPr.addNewSectPr();
        fillSectPr(sectPr, pdf);
    }

    private void setPageLayout(XWPFDocument docx, PDDocument pdf) {
        if (pdf.getNumberOfPages() == 0) return;
        CTSectPr sectPr = docx.getDocument().getBody().getSectPr();
        if (sectPr == null) {
            sectPr = docx.getDocument().getBody().addNewSectPr();
        }
        fillSectPr(sectPr, pdf);
    }

    private void fillSectPr(CTSectPr sectPr, PDDocument pdf) {
        PDRectangle mediaBox = pdf.getPage(0).getMediaBox();
        long widthTwips = (long) (mediaBox.getWidth() * POINTS_TO_TWIPS);
        long heightTwips = (long) (mediaBox.getHeight() * POINTS_TO_TWIPS);

        CTPageSz pageSize = sectPr.isSetPgSz() ? sectPr.getPgSz() : sectPr.addNewPgSz();
        pageSize.setW(widthTwips);
        pageSize.setH(heightTwips);

        CTPageMar margins = sectPr.isSetPgMar() ? sectPr.getPgMar() : sectPr.addNewPgMar();
        margins.setTop(0);
        margins.setBottom(0);
        margins.setLeft(0);
        margins.setRight(0);
    }
}
