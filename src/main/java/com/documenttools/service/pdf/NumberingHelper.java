package com.documenttools.service.pdf;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFNumbering;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTInd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLevelText;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNumFmt;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

/**
 * NumberingHelper — creates numbering definitions in DOCX for bullet and
 * numbered lists. Groups numbered paragraphs by prefix to share numId.
 */
public class NumberingHelper {

    public record NumRef(BigInteger numId, int ilvl) {}

    private int nextAbstractNumId = 0;
    private BigInteger bulletNumId = null;
    private final Map<Integer, NumRef> groupCache = new HashMap<>();

    public BigInteger getBulletNumId(XWPFDocument docx) {
        if (bulletNumId != null) return bulletNumId;
        bulletNumId = createBulletNumbering(docx);
        return bulletNumId;
    }

    /** Get or create numId for a numbered group. groupNum is managed by caller. */
    public NumRef getNumberedNumId(XWPFDocument docx, String prefix, int start, int groupNum) {
        return groupCache.computeIfAbsent(groupNum, g -> createNumberedNumbering(docx, prefix, start));
    }

    private BigInteger createBulletNumbering(XWPFDocument docx) {
        try {
            XWPFNumbering numbering = docx.createNumbering();
            if (numbering == null) return BigInteger.ZERO;

            CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
            abstractNum.setAbstractNumId(BigInteger.valueOf(nextAbstractNumId++));

            CTLvl lvl = abstractNum.addNewLvl();
            lvl.setIlvl(BigInteger.ZERO);
            setStart(lvl, 1);
            setNumFmt(lvl, STNumberFormat.BULLET);
            setLvlText(lvl, "•");
            setIndent(lvl, 470, 399);

            var xwpfAbstractNum = new org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abstractNum);
            var abstractNumId = numbering.addAbstractNum(xwpfAbstractNum);
            return numbering.addNum(abstractNumId);
        } catch (Exception e) {
            return BigInteger.ZERO;
        }
    }

    private NumRef createNumberedNumbering(XWPFDocument docx, String prefix, int start) {
        try {
            XWPFNumbering numbering = docx.createNumbering();
            if (numbering == null) return new NumRef(BigInteger.ZERO, 0);

            CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
            abstractNum.setAbstractNumId(BigInteger.valueOf(nextAbstractNumId++));

            // Cyrillic letter list: multi-level LOWER_LETTER with ")" suffix
            if ("@letter".equals(prefix)) {
                for (int lvlIdx = 0; lvlIdx <= 5; lvlIdx++) {
                    CTLvl lvl = abstractNum.addNewLvl();
                    lvl.setIlvl(BigInteger.valueOf(lvlIdx));
                    setStart(lvl, 1);
                    setNumFmt(lvl, STNumberFormat.LOWER_LETTER);
                    setLvlText(lvl, "%1)");
                    setIndent(lvl, 470 + lvlIdx * 360, 399);
                }

                var xwpfAbstractNum = new org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abstractNum);
                var abstractNumId = numbering.addAbstractNum(xwpfAbstractNum);
                BigInteger numId = numbering.addNum(abstractNumId);
                return new NumRef(numId, 0);
            }

            String[] prefixSegments = prefix.isEmpty() ? new String[0] : prefix.replaceAll("\\.$", "").split("\\.");
            int prefixIlvl = prefixSegments.length;
            int numLevels = 6; // always create levels 0..5
            int ilvl = prefixIlvl;

            for (int lvlIdx = 0; lvlIdx < numLevels; lvlIdx++) {
                CTLvl lvl = abstractNum.addNewLvl();
                lvl.setIlvl(BigInteger.valueOf(lvlIdx));

                if (lvlIdx < prefixSegments.length) {
                    setStart(lvl, Integer.parseInt(prefixSegments[lvlIdx]));
                    setNumFmt(lvl, STNumberFormat.DECIMAL);
                    setLvlText(lvl, "%" + (lvlIdx + 1) + ".");
                    setIndent(lvl, 470 + lvlIdx * 360, 399);
                } else {
                    setStart(lvl, start);
                    setNumFmt(lvl, STNumberFormat.DECIMAL);
                    StringBuilder lt = new StringBuilder();
                    for (int l = 0; l <= lvlIdx; l++) {
                        if (l > 0) lt.append(".");
                        lt.append("%").append(l + 1);
                    }
                    lt.append(".");
                    setLvlText(lvl, lt.toString());
                    setIndent(lvl, 470 + lvlIdx * 360, 399);
                }
            }

            var xwpfAbstractNum = new org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abstractNum);
            var abstractNumId = numbering.addAbstractNum(xwpfAbstractNum);
            BigInteger numId = numbering.addNum(abstractNumId);
            return new NumRef(numId, ilvl);
        } catch (Exception e) {
            return new NumRef(BigInteger.ZERO, 0);
        }
    }

    private void setStart(CTLvl lvl, int val) {
        CTDecimalNumber start = CTDecimalNumber.Factory.newInstance();
        start.setVal(BigInteger.valueOf(val));
        lvl.setStart(start);
    }

    private void setNumFmt(CTLvl lvl, STNumberFormat.Enum fmt) {
        CTNumFmt numFmt = CTNumFmt.Factory.newInstance();
        numFmt.setVal(fmt);
        lvl.setNumFmt(numFmt);
    }

    private void setLvlText(CTLvl lvl, String text) {
        CTLevelText lvlText = CTLevelText.Factory.newInstance();
        lvlText.setVal(text);
        lvl.setLvlText(lvlText);
    }

    private void setIndent(CTLvl lvl, int left, int hanging) {
        var pPr = lvl.addNewPPr();
        CTInd ind = pPr.addNewInd();
        ind.setLeft(BigInteger.valueOf(left));
        ind.setHanging(BigInteger.valueOf(hanging));
    }
}
