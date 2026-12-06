package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.ExtractedImage;
import com.documenttools.service.pdf.model.Hyperlink;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableData;
import com.documenttools.service.pdf.model.TextAlignment;
import com.documenttools.service.pdf.layout.ListDetector;
import com.documenttools.service.pdf.layout.MarkerSplitter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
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
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblLayoutType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * DocxAssembler — builds a complete XWPFDocument from analyzed pages.
 * Creates sections with per-section header/footer parts, page breaks between pages.
 */
public class DocxAssembler {

    private static final float POINTS_TO_TWIPS = 20.0f;
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(https?://[\\w\\-._~:/?#@!$&'()*+,;=%]+|www\\.[\\w\\-._~:/?#@!$&'()*+,;=%]+)");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "([\\w.\\-]+@[\\w.\\-]+\\.\\w{2,})");
    private final FontMapper fontMapper = new FontMapper();
    private final Map<String, String> relIdCache = new HashMap<>();
    private NumberingHelper numberingHelper;
    private int currentGroupNum = 0;
    private String currentGroupPrefix = null;
    private int tableGroupNum = 0;

    public XWPFDocument assemble(List<AnalyzedPage> pages, PDDocument pdf,
                                  List<Hyperlink> hyperlinks,
                                  List<List<ExtractedImage>> pageImages) throws IOException {
        XWPFDocument docx = new XWPFDocument();
        if (pages.isEmpty()) return docx;

        boolean skeletonOnly = "true".equals(System.getProperty("docx.skeletonOnly"));

        // Set up document-level sectPr (will be assigned to the LAST section)
        setPageLayout(docx, pdf, pages.get(pages.size() - 1).margins());
        numberingHelper = new NumberingHelper();

        // Group pages into sections by header/footer changes
        int sectionStart = 0;
        CTSectPr currentSectPr = null; // will be created on first sectionEnd
        for (int i = 0; i < pages.size(); i++) {
            boolean sectionEnd = (i == pages.size() - 1) ||
                    !sameHeaderFooter(pages.get(i), pages.get(i + 1));

            // Render page content with images interleaved by Y position
            List<ExtractedImage> pageImgs = (pageImages != null && i < pageImages.size())
                    ? pageImages.get(i) : List.of();
            // Sort images by Y (top-down)
            List<ExtractedImage> sortedImgs = new ArrayList<>(pageImgs);
            sortedImgs.sort((a, b) -> Float.compare(a.y(), b.y()));
            int imgIdx = 0;
            List<Hyperlink> pageHyperlinks = filterHyperlinks(hyperlinks, pages.get(i).pageIndex());

            for (ContentBlock block : pages.get(i).content()) {
                float blockY = getBlockY(block);
                // Render any images with Y < this block's Y
                while (imgIdx < sortedImgs.size() && sortedImgs.get(imgIdx).y() < blockY) {
                    addInlineImage(docx, sortedImgs.get(imgIdx), i);
                    imgIdx++;
                }
                if (block instanceof ContentBlock.ParagraphBlock pb) {
                    if (skeletonOnly) {
                        docx.createParagraph(); // empty paragraph in skeleton mode
                    } else {
                        renderParagraph(docx, pb.paragraph(), pages.get(i).margins(), pageHyperlinks);
                    }
                } else if (block instanceof ContentBlock.TableBlock tb) {
                    renderTable(docx, tb.table(), pageHyperlinks, skeletonOnly);
                }
            }
            // Render remaining images after all content
            while (imgIdx < sortedImgs.size()) {
                addInlineImage(docx, sortedImgs.get(imgIdx), i);
                imgIdx++;
            }

            // Page break: add only if next page is in the same section (not at section boundary)
            if (i < pages.size() - 1 && !sectionEnd) {
                XWPFParagraph brkPara = docx.createParagraph();
                brkPara.createRun().addBreak(BreakType.PAGE);
            }

            if (sectionEnd) {
                // Create sectPr for this section
                if (i < pages.size() - 1) {
                    // Non-last section: paragraph-level sectPr on a dedicated empty paragraph
                    currentSectPr = addSectionBreak(docx, pdf, pages.get(sectionStart).margins());
                } else {
                    // Last section: use document-level sectPr
                    currentSectPr = docx.getDocument().getBody().getSectPr();
                }
                // Create header/footer for this section, bound to currentSectPr
                createHeaderFooter(docx, pages.get(sectionStart), currentSectPr);
                sectionStart = i + 1;
            }
        }

        return docx;
    }

    private boolean sameHeaderFooter(AnalyzedPage a, AnalyzedPage b) {
        return linesText(a.headerLines()).equals(linesText(b.headerLines())) &&
               linesText(a.footerLines()).equals(linesText(b.footerLines()));
    }

    /** Raw text comparison (no digit normalization) for section splitting. */
    private String linesText(List<StyledLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (StyledLine line : lines) {
            for (StyledFragment f : line.fragments()) sb.append(f.text());
        }
        return sb.toString().trim();
    }

    /** Get the Y coordinate of a content block for image interleaving. */
    private float getBlockY(ContentBlock block) {
        if (block instanceof ContentBlock.ParagraphBlock pb) {
            if (!pb.paragraph().lines().isEmpty()) {
                return pb.paragraph().lines().get(0).y();
            }
        }
        return Float.MAX_VALUE; // tables and empty blocks render after images
    }

    /** Create header/footer parts bound to a specific section's sectPr.
     *  Paragraphs are created directly in the header/footer part to avoid
     *  POI copying them into the body (п.12). */
    private void createHeaderFooter(XWPFDocument docx, AnalyzedPage page, CTSectPr sectPr) {
        try {
            XWPFHeaderFooterPolicy policy = new XWPFHeaderFooterPolicy(docx, sectPr);

            if (!page.headerLines().isEmpty()) {
                XWPFHeader header = policy.createHeader(XWPFHeaderFooterPolicy.DEFAULT);
                for (StyledLine line : page.headerLines()) {
                    if (line.fragments().isEmpty()) continue;
                    XWPFParagraph p = header.createParagraph();
                    renderLineRuns(p, line);
                }
            }
            if (!page.footerLines().isEmpty()) {
                XWPFFooter footer = policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT);
                for (StyledLine line : page.footerLines()) {
                    if (line.fragments().isEmpty()) continue;
                    XWPFParagraph p = footer.createParagraph();
                    renderLineRuns(p, line);
                }
            }
        } catch (Exception e) {
            // Header/footer creation can fail if policy already exists
        }
    }

    private static final String PUNCTUATION_BRACKETS = ".;:?!,()[]\u00AB\u00BB\u2014";

    private String lastFragmentText(StyledLine line) {
        if (line.fragments().isEmpty()) return null;
        StyledFragment last = line.fragments().get(line.fragments().size() - 1);
        return last.text();
    }

    private String firstFragmentText(StyledLine line) {
        if (line.fragments().isEmpty()) return null;
        return line.fragments().get(0).text();
    }

    private boolean isPunctuationOrBracket(char c) {
        return PUNCTUATION_BRACKETS.indexOf(c) >= 0;
    }

    /** Max spaces inserted for a wide inter-fragment gap (justify padding,
     *  column gutters) — keeps runs under the 10-space text-quality limit. */
    private static final int MAX_GAP_SPACES = 5;

    /** Collapse internal space runs to one and strip justify tails (layout is
     *  preserved: spacers are computed from X geometry, not text length). */
    private String normalizeFragmentText(String text) {
        String t = text.replaceAll("\\s{2,}", " ");
        return t.stripTrailing();
    }

    /** Render styled line runs into an existing paragraph (used for header/footer). */
    private void renderLineRuns(XWPFParagraph p, StyledLine line) {
        StyledFragment prevFrag = null;
        for (StyledFragment frag : line.fragments()) {
            String text = frag.text();
            if (text == null || text.isEmpty()) continue;
            text = normalizeFragmentText(text);
            if (text.isEmpty()) continue;

            if (prevFrag != null) {
                float prevEndX = prevFrag.x() + prevFrag.width();
                float gap = frag.x() - prevEndX;
                if (gap > 1.5f) {
                    int numSpaces = Math.min(MAX_GAP_SPACES,
                            Math.max(1, (int) Math.round(gap / 3.5f)));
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
    }

    private void renderParagraph(XWPFDocument docx, Paragraph para,
                                  PageMargins margins,
                                  List<Hyperlink> pageHyperlinks) {
        if (para.lines().isEmpty()) return;

        XWPFParagraph p = docx.createParagraph();
        p.setAlignment(toPoiAlignment(para.alignment()));

        StyledLine firstLine = para.lines().get(0);
        float indentPt = Math.max(0, firstLine.startX() - margins.left());

        if (para.isListItem()) {
            try {
                if (para.isNumbered()) {
                    // Track numbering groups: new group when prefix changes
                    if (!para.numberPrefix().equals(currentGroupPrefix)) {
                        currentGroupNum++;
                        currentGroupPrefix = para.numberPrefix();
                    }
                    var ref = numberingHelper.getNumberedNumId(docx, para.numberPrefix(), para.numberStart(), currentGroupNum);
                    p.setNumID(ref.numId());
                    // Compute visual nesting level from indentation thresholds
                    int visualLevel;
                    if (indentPt < 3) visualLevel = 0;
                    else if (indentPt < 12) visualLevel = 1;
                    else if (indentPt < 28) visualLevel = 2;
                    else if (indentPt < 55) visualLevel = 3;
                    else if (indentPt < 200) visualLevel = 4;
                    else visualLevel = 5;
                    int finalIlvl;
                    if (ref.ilvl() > 0 && !para.numberPrefix().equals("@letter")) {
                        // Segmented prefix (e.g. "15.") — trust ilvl from prefix
                        finalIlvl = ref.ilvl();
                    } else if (para.numberPrefix().isEmpty()) {
                        // Empty prefix (single-level "1.") — use visualLevel
                        // thresholds same as v20 to avoid ilvl regression.
                        if (indentPt < 3) finalIlvl = 0;
                        else if (indentPt < 12) finalIlvl = 1;
                        else if (indentPt < 28) finalIlvl = 2;
                        else if (indentPt < 55) finalIlvl = 3;
                        else if (indentPt < 200) finalIlvl = 4;
                        else finalIlvl = 5;
                    } else {
                        // @letter — visual level as fallback
                        finalIlvl = Math.max(ref.ilvl(), visualLevel);
                    }
                    if (finalIlvl > 0) {
                        var numPr = p.getCTP().getPPr().getNumPr();
                        numPr.addNewIlvl().setVal(BigInteger.valueOf(finalIlvl));
                    }
                } else {
                    BigInteger numId = numberingHelper.getBulletNumId(docx);
                    p.setNumID(numId);
                    currentGroupPrefix = null;
                }
            } catch (Exception ignored) {}
        } else {
            currentGroupPrefix = null;
        }
        int indentTwips = (int) (indentPt * POINTS_TO_TWIPS);
        if (indentTwips > 20) {
            p.setIndentationLeft(indentTwips);
        }

        for (int li = 0; li < para.lines().size(); li++) {
            StyledLine line = para.lines().get(li);
            if (line.fragments().isEmpty()) continue;

            if (li > 0) {
                // Insert space before break if prev line doesn't end with space
                // and next line doesn't start with punctuation — prevents "Минюстом8" merges
                StyledLine prevLine = para.lines().get(li - 1);
                String prevLast = lastFragmentText(prevLine);
                String nextFirst = firstFragmentText(line);
                boolean needsSpace = prevLast != null && !prevLast.isEmpty()
                        && !prevLast.endsWith(" ")
                        && !prevLast.endsWith("-")
                        && nextFirst != null && !nextFirst.isEmpty()
                        && (!isPunctuationOrBracket(nextFirst.charAt(0))
                            || (prevLast.endsWith(")") && nextFirst.charAt(0) == '('));
                if (needsSpace) {
                    XWPFRun sp = p.createRun();
                    sp.setText(" ");
                }
                XWPFRun br = p.createRun();
                br.addBreak();
            }

            StyledFragment prevFrag = null;
            for (StyledFragment frag : line.fragments()) {
                String text = frag.text();
                if (text == null || text.isEmpty()) continue;
                text = normalizeFragmentText(text);
                if (text.isEmpty()) continue;

                if (prevFrag != null) {
                    float prevEndX = prevFrag.x() + prevFrag.width();
                    float gap = frag.x() - prevEndX;
                    if (gap > 1.5f) {
                        int numSpaces = Math.min(MAX_GAP_SPACES,
                                Math.max(1, (int) Math.round(gap / 3.5f)));
                        XWPFRun spacer = p.createRun();
                        spacer.setText(" ".repeat(numSpaces));
                    }
                }

                Hyperlink link = findHyperlink(frag, line.y(), pageHyperlinks);
                if (link != null) {
                    createHyperlinkRun(docx, p, text, frag, link);
                } else if (!tryLinkify(docx, p, text, frag)) {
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
            // Y: fragment top must be within annotation Y range (±1pt tolerance)
            boolean yMatch = fragY >= h.y() - 1 && fragY <= hEndY + 1;
            if (!yMatch) continue;
            // X: intersection must cover >=90% of BOTH fragment and annotation widths.
            // This prevents false matches where a small fragment sits inside a wide
            // annotation, or a wide fragment contains a small annotation.
            float xOverlap = Math.max(0, Math.min(fragEndX, hEndX) - Math.max(fragX, h.x()));
            boolean xMatch = xOverlap >= frag.width() * 0.9f && xOverlap >= h.width() * 0.9f;
            if (xMatch) {
                return h;
            }
        }
        return null;
    }

    private String normalizeUri(String uri) {
        String s = uri.replaceAll("^[a-zA-Z]+://", "");
        s = s.replaceAll("/+$", "");
        return s;
    }

    private void createHyperlinkRun(XWPFDocument docx, XWPFParagraph p, String text,
                                     StyledFragment frag, Hyperlink link) {
        try {
            String cacheKey = normalizeUri(link.uri());
            String relId = relIdCache.get(cacheKey);
            if (relId == null) {
                relId = docx.getPackagePart().addExternalRelationship(
                        link.uri(),
                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink"
                ).getId();
                relIdCache.put(cacheKey, relId);
            }

            CTHyperlink hyperlink = p.getCTP().addNewHyperlink();
            hyperlink.setId(relId);

            CTR ctr = hyperlink.addNewR();
            CTText ctText = ctr.addNewT();
            ctText.setStringValue(text);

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

    /** Try to linkify URLs/emails anywhere in text (substring-linkify).
     *  Splits fragment into [before] + [hyperlink] + [after] runs.
     *  Returns true if any hyperlink was created. */
    private boolean tryLinkify(XWPFDocument docx, XWPFParagraph p, String text, StyledFragment frag) {
        // Search for URL or email anywhere in text
        var urlM = URL_PATTERN.matcher(text);
        var emailM = EMAIL_PATTERN.matcher(text);

        int urlStart = -1, urlEnd = -1;
        String urlMatch = null;
        if (urlM.find()) {
            urlStart = urlM.start(1);
            urlEnd = urlM.end(1);
            urlMatch = urlM.group(1);
        }
        int emailStart = -1, emailEnd = -1;
        String emailMatch = null;
        if (emailM.find()) {
            emailStart = emailM.start(1);
            emailEnd = emailM.end(1);
            emailMatch = emailM.group(1);
        }

        // Pick the earliest match
        int matchStart = -1, matchEnd = -1;
        String matchText = null, uri = null;
        if (urlStart >= 0 && (emailStart < 0 || urlStart <= emailStart)) {
            matchStart = urlStart;
            matchEnd = urlEnd;
            matchText = urlMatch;
        } else if (emailStart >= 0) {
            matchStart = emailStart;
            matchEnd = emailEnd;
            matchText = emailMatch;
        }
        if (matchText == null) return false;

        // Strip trailing punctuation and numeric segments like ".15.2."
        matchText = matchText.replaceAll("[.,;:)\"]+$", "");
        matchText = matchText.replaceAll("\\.\\d+$", "");
        if (matchText.isEmpty()) return false;

        // Build URI
        if (matchText.contains("@")) {
            uri = "mailto:" + matchText;
        } else if (matchText.startsWith("www.")) {
            uri = "https://" + matchText;
        } else {
            uri = matchText;
        }

        // Split text into before / match / after
        String before = text.substring(0, matchStart);
        String after = text.substring(matchEnd);

        // Render before-text as plain run
        if (!before.isEmpty()) {
            addStyledRun(p, frag, before);
        }
        // Render hyperlink
        createHyperlinkRun(docx, p, matchText, frag, new Hyperlink(-1, 0, 0, 0, 0, uri));
        // Render after-text (recursively linkify)
        if (!after.isEmpty()) {
            if (!tryLinkify(docx, p, after, frag)) {
                addStyledRun(p, frag, after);
            }
        }
        return true;
    }

    /** Add a styled run with fragment formatting. */
    private void addStyledRun(XWPFParagraph p, StyledFragment frag, String text) {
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

    private static final int PIXEL_TO_EMU = 9525;
    private static final int PT_TO_EMU = 12700;

    private void addInlineImage(XWPFDocument docx, ExtractedImage img, int pageIdx) {
        try {
            XWPFParagraph p = docx.createParagraph();
            p.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun run = p.createRun();
            int widthEmu, heightEmu;
            if (img.widthPt() > 0 && img.heightPt() > 0) {
                widthEmu = (int) (img.widthPt() * PT_TO_EMU);
                heightEmu = (int) (img.heightPt() * PT_TO_EMU);
            } else {
                widthEmu = img.widthPx() * PIXEL_TO_EMU;
                heightEmu = img.heightPx() * PIXEL_TO_EMU;
            }
            run.addPicture(
                    new java.io.ByteArrayInputStream(img.pngBytes()),
                    XWPFDocument.PICTURE_TYPE_PNG,
                    "image_" + pageIdx + "_" + System.nanoTime() + ".png",
                    widthEmu, heightEmu);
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

    private void renderTable(XWPFDocument docx, TableData table,
                              List<Hyperlink> pageHyperlinks, boolean skeletonOnly) {
        List<List<com.documenttools.service.pdf.model.TableCell>> rows = table.rows();
        if (rows.isEmpty()) return;

        int logicalCols = rows.stream().mapToInt(List::size).max().orElse(0);
        if (logicalCols == 0) return;

        // Grid columns: use gridColumnCount from TableData (may be > logicalCols due to gridSpan)
        int gridCols = table.gridColumnCount() > 0 ? table.gridColumnCount() : logicalCols;

        XWPFTable tbl = docx.createTable(rows.size(), gridCols);

        // Set column widths from TableData
        if (!table.columnWidths().isEmpty()) {
            var ctTbl = tbl.getCTTbl();
            var tblPr = ctTbl.getTblPr();
            if (tblPr == null) tblPr = ctTbl.addNewTblPr();

            // Fixed table layout so gridCol widths are respected
            var tblLayout = tblPr.isSetTblLayout() ? tblPr.getTblLayout() : tblPr.addNewTblLayout();
            tblLayout.setType(STTblLayoutType.FIXED);

            var tblGrid = ctTbl.getTblGrid();
            if (tblGrid == null) tblGrid = ctTbl.addNewTblGrid();
            // Ensure enough gridCol entries
            while (tblGrid.sizeOfGridColArray() < gridCols) {
                tblGrid.addNewGridCol();
            }
            float totalWidthPt = 0;
            for (int c = 0; c < Math.min(gridCols, table.columnWidths().size()); c++) {
                int widthTwips = (int) (table.columnWidths().get(c) * POINTS_TO_TWIPS);
                tblGrid.getGridColArray(c).setW(BigInteger.valueOf(widthTwips));
                totalWidthPt += table.columnWidths().get(c);
            }
            // Set total table width
            int totalWidthTwips = (int) (totalWidthPt * POINTS_TO_TWIPS);
            var tblW = tblPr.isSetTblW() ? tblPr.getTblW() : tblPr.addNewTblW();
            tblW.setW(BigInteger.valueOf(totalWidthTwips));
            tblW.setType(STTblWidth.DXA);
        }

        for (int r = 0; r < rows.size(); r++) {
            List<com.documenttools.service.pdf.model.TableCell> row = rows.get(r);
            var ctRow = tbl.getRow(r).getCtRow();

            for (int c = 0; c < row.size(); c++) {
                var cell = row.get(c);
                XWPFTableCell tc = tbl.getRow(r).getCell(c);
                var ctTc = tc.getCTTc();
                var tcPr = ctTc.getTcPr();
                if (tcPr == null) tcPr = ctTc.addNewTcPr();

                // Set gridSpan
                if (cell.gridSpan() > 1) {
                    var gridSpan = tcPr.isSetGridSpan() ? tcPr.getGridSpan() : tcPr.addNewGridSpan();
                    gridSpan.setVal(BigInteger.valueOf(cell.gridSpan()));
                }

                // Set vMerge
                if (cell.vMerge() != null) {
                    var vMerge = tcPr.isSetVMerge() ? tcPr.getVMerge() : tcPr.addNewVMerge();
                    if ("restart".equals(cell.vMerge())) {
                        vMerge.setVal(STMerge.RESTART);
                    } else {
                        vMerge.setVal(STMerge.CONTINUE);
                    }
                }

                // Set cell width: sum of spanned grid columns
                int spanStart = 0;
                for (int sc = 0; sc < c; sc++) spanStart += row.get(sc).gridSpan();
                int spanEnd = Math.min(spanStart + cell.gridSpan(), table.columnWidths().size());
                float cellWidthPt = 0;
                for (int sw = spanStart; sw < spanEnd; sw++) {
                    if (sw < table.columnWidths().size()) cellWidthPt += table.columnWidths().get(sw);
                }
                if (cellWidthPt > 0) {
                    int cellWidthTwips = (int) (cellWidthPt * POINTS_TO_TWIPS);
                    var tcW = tcPr.isSetTcW() ? tcPr.getTcW() : tcPr.addNewTcW();
                    tcW.setW(BigInteger.valueOf(cellWidthTwips));
                    tcW.setType(STTblWidth.DXA);
                }

                if (skeletonOnly) {
                    tc.setText("");
                } else if (!cell.text().isEmpty()) {
                    tc.setText("");
                    XWPFParagraph cp = tc.getParagraphs().get(0);

                    // Marker detection inside table cells (bullet + numbered + Cyrillic letter)
                    String cellText = cell.text();
                    var marker = ListDetector.detectCellMarker(cellText);
                    boolean midMarkerSplit = false;
                    if (marker != null) {
                        cellText = marker.strippedText();
                        try {
                            if (marker.isNumbered()) {
                                tableGroupNum++;
                                var ref = numberingHelper.getNumberedNumId(docx, marker.prefix(), marker.start(), 10000 + tableGroupNum);
                                cp.setNumID(ref.numId());
                                if (ref.ilvl() > 0) {
                                    var numPr = cp.getCTP().getPPr().getNumPr();
                                    numPr.addNewIlvl().setVal(BigInteger.valueOf(ref.ilvl()));
                                }
                            } else {
                                BigInteger bulletNumId = numberingHelper.getBulletNumId(docx);
                                cp.setNumID(bulletNumId);
                            }
                        } catch (Exception ignored) {}
                    } else {
                        // Check for marker in the MIDDLE of cell text (from fragment concatenation)
                        int[] midMarker = MarkerSplitter.findMidCellMarker(cellText);
                        if (midMarker != null) {
                            String strippedCell = cellText.stripLeading();
                            String beforeText = strippedCell.substring(0, midMarker[0]).stripTrailing();
                            String afterText = strippedCell.substring(midMarker[0] + midMarker[1]).stripLeading();
                            if (!beforeText.isEmpty()) {
                                String normBefore = normalizeFragmentText(beforeText);
                                StyledFragment beforeFrag = new StyledFragment(
                                        normBefore, cell.fontName(), cell.fontSize(),
                                        cell.bold(), cell.italic(), cell.color(),
                                        cell.x(), cell.width());
                                addStyledRun(cp, beforeFrag, normBefore);
                            }
                            if (!afterText.isEmpty()) {
                                CTP newCtp = tc.getCTTc().addNewP();
                                XWPFParagraph bulletPara = new XWPFParagraph(newCtp, tc);
                                try {
                                    BigInteger bulletNumId = numberingHelper.getBulletNumId(docx);
                                    bulletPara.setNumID(bulletNumId);
                                } catch (Exception ignored) {}
                                String normAfter = normalizeFragmentText(afterText);
                                StyledFragment afterFrag = new StyledFragment(
                                        normAfter, cell.fontName(), cell.fontSize(),
                                        cell.bold(), cell.italic(), cell.color(),
                                        cell.x(), cell.width());
                                addStyledRun(bulletPara, afterFrag, normAfter);
                            }
                            midMarkerSplit = true;
                        }
                    }
                    if (!midMarkerSplit) {
                        String[] cellLines = cellText.split("\n", -1);
                        for (int cli = 0; cli < cellLines.length; cli++) {
                            String lineText = normalizeFragmentText(cellLines[cli]);
                            if (lineText.isEmpty()) continue;
                            if (cli > 0) {
                                XWPFRun br = cp.createRun();
                                br.addBreak();
                            }
                            StyledFragment frag = new StyledFragment(
                                    lineText, cell.fontName(), cell.fontSize(),
                                    cell.bold(), cell.italic(), cell.color(),
                                    cell.x(), cell.width());
                            Hyperlink link = findHyperlink(frag, cell.y(), pageHyperlinks);
                            if (link != null) {
                                createHyperlinkRun(docx, cp, lineText, frag, link);
                            } else if (!tryLinkify(docx, cp, lineText, frag)) {
                                addStyledRun(cp, frag, lineText);
                            }
                        }
                    }
                } else {
                    tc.setText("");
                    // Empty cell: use font/size of first non-empty cell in same column
                    var fallback = findNonEmptyCellInColumn(rows, r, c);
                    if (fallback != null) {
                        XWPFParagraph cp = tc.getParagraphs().get(0);
                        XWPFRun run = cp.getRuns().isEmpty() ? cp.createRun() : cp.getRuns().get(0);
                        var fm = fontMapper.map(fallback.fontName());
                        run.setFontFamily(fm.fontName());
                        run.setFontSize(Math.round(fallback.fontSize()));
                    }
                }
            }

            // Remove excess cells created by POI (gridCols > row.size() due to gridSpan)
            while (ctRow.sizeOfTcArray() > row.size()) {
                ctRow.removeTc(row.size());
            }
        }
    }

    private com.documenttools.service.pdf.model.TableCell findNonEmptyCellInColumn(
            List<List<com.documenttools.service.pdf.model.TableCell>> rows, int excludeRow, int col) {
        for (int r = 0; r < rows.size(); r++) {
            if (r == excludeRow) continue;
            var row = rows.get(r);
            if (col < row.size()) {
                var cell = row.get(col);
                if (!cell.text().isEmpty()) return cell;
            }
        }
        return null;
    }

    /** Create a section break on a dedicated empty paragraph and return its sectPr. */
    private CTSectPr addSectionBreak(XWPFDocument docx, PDDocument pdf, PageMargins margins) {
        XWPFParagraph sectPara = docx.createParagraph();
        CTP ctP = sectPara.getCTP();
        CTPPr pPr = ctP.addNewPPr();
        CTSectPr sectPr = pPr.addNewSectPr();
        fillSectPr(sectPr, pdf, margins);
        return sectPr;
    }

    /** Set up the document-level (first section) sectPr and return it. */
    private CTSectPr setPageLayout(XWPFDocument docx, PDDocument pdf, PageMargins margins) {
        if (pdf.getNumberOfPages() == 0) return null;
        CTSectPr sectPr = docx.getDocument().getBody().getSectPr();
        if (sectPr == null) {
            sectPr = docx.getDocument().getBody().addNewSectPr();
        }
        fillSectPr(sectPr, pdf, margins);
        return sectPr;
    }

    private void fillSectPr(CTSectPr sectPr, PDDocument pdf, PageMargins margins) {
        PDRectangle mediaBox = pdf.getPage(0).getMediaBox();
        float pageWidth = mediaBox.getWidth();
        float pageHeight = mediaBox.getHeight();
        long widthTwips = (long) (pageWidth * POINTS_TO_TWIPS);
        long heightTwips = (long) (pageHeight * POINTS_TO_TWIPS);

        CTPageSz pageSize = sectPr.isSetPgSz() ? sectPr.getPgSz() : sectPr.addNewPgSz();
        pageSize.setW(BigInteger.valueOf(widthTwips));
        pageSize.setH(BigInteger.valueOf(heightTwips));

        CTPageMar mar = sectPr.isSetPgMar() ? sectPr.getPgMar() : sectPr.addNewPgMar();
        // top/bottom: PageMarginsDetector returns 0/pageHeight (Phase 1), use reasonable defaults
        mar.setTop(BigInteger.valueOf((long) (36 * POINTS_TO_TWIPS)));
        mar.setBottom(BigInteger.valueOf((long) (36 * POINTS_TO_TWIPS)));
        mar.setLeft(BigInteger.valueOf((long) (margins.left() * POINTS_TO_TWIPS)));
        // right margin = pageWidth - right edge of text
        mar.setRight(BigInteger.valueOf((long) ((pageWidth - margins.right()) * POINTS_TO_TWIPS)));
        // header/footer distances from page edge
        mar.setHeader(BigInteger.valueOf((long) (12 * POINTS_TO_TWIPS)));
        mar.setFooter(BigInteger.valueOf((long) (22 * POINTS_TO_TWIPS)));
    }
}
