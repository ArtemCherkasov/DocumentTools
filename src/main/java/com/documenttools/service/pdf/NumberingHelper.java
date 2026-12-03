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

    private int nextAbstractNumId = 0;
    private BigInteger bulletNumId = null;
    private final Map<String, BigInteger> numberedNumIdCache = new HashMap<>();

    public BigInteger getBulletNumId(XWPFDocument docx) {
        if (bulletNumId != null) return bulletNumId;
        bulletNumId = createBulletNumbering(docx);
        return bulletNumId;
    }

    public BigInteger getNumberedNumId(XWPFDocument docx, String prefix, int start) {
        String key = prefix + ":" + start;
        return numberedNumIdCache.computeIfAbsent(key, k -> createNumberedNumbering(docx, prefix, start));
    }

    /** Legacy method — creates a new numbering each call (for backward compat). */
    public BigInteger getNumberedNumId(XWPFDocument docx) {
        return getNumberedNumId(docx, "", 1);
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

    private BigInteger createNumberedNumbering(XWPFDocument docx, String prefix, int start) {
        try {
            XWPFNumbering numbering = docx.createNumbering();
            if (numbering == null) return BigInteger.ZERO;

            CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
            abstractNum.setAbstractNumId(BigInteger.valueOf(nextAbstractNumId++));

            // Parse prefix segments (e.g., "15.1." → [15, 1])
            String[] prefixSegments = prefix.isEmpty() ? new String[0] : prefix.replaceAll("\\.$", "").split("\\.");
            int numLevels = prefixSegments.length + 1; // prefix levels + 1 variable level

            for (int lvlIdx = 0; lvlIdx < numLevels; lvlIdx++) {
                CTLvl lvl = abstractNum.addNewLvl();
                lvl.setIlvl(BigInteger.valueOf(lvlIdx));

                if (lvlIdx < prefixSegments.length) {
                    // Constant level (prefix segment)
                    setStart(lvl, Integer.parseInt(prefixSegments[lvlIdx]));
                    setNumFmt(lvl, STNumberFormat.DECIMAL);
                    // Level text: just the number (no dot for non-last levels, or with dot)
                    setLvlText(lvl, "%" + (lvlIdx + 1) + ".");
                    setIndent(lvl, 470 + lvlIdx * 360, 399);
                } else {
                    // Variable level (the actual list number)
                    setStart(lvl, start);
                    setNumFmt(lvl, STNumberFormat.DECIMAL);
                    // Build level text: %1.%2.%3. ... etc.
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
            return numbering.addNum(abstractNumId);
        } catch (Exception e) {
            return BigInteger.ZERO;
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
