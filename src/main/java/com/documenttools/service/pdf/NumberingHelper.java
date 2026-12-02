package com.documenttools.service.pdf;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFNumbering;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLevelText;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNumFmt;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;

import java.math.BigInteger;

/**
 * NumberingHelper — creates numbering definitions in DOCX for bullet and
 * numbered lists. Returns numId values to assign to list item paragraphs.
 */
public class NumberingHelper {

    private BigInteger bulletNumId = null;
    private BigInteger numberedNumId = null;

    public BigInteger getBulletNumId(XWPFDocument docx) {
        if (bulletNumId != null) return bulletNumId;
        bulletNumId = createNumbering(docx, true);
        return bulletNumId;
    }

    public BigInteger getNumberedNumId(XWPFDocument docx) {
        if (numberedNumId != null) return numberedNumId;
        numberedNumId = createNumbering(docx, false);
        return numberedNumId;
    }

    private BigInteger createNumbering(XWPFDocument docx, boolean isBullet) {
        try {
            XWPFNumbering numbering = docx.createNumbering();
            if (numbering == null) return BigInteger.ZERO;

            CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
            abstractNum.setAbstractNumId(isBullet ? BigInteger.ZERO : BigInteger.ONE);

            CTLvl lvl = abstractNum.addNewLvl();
            lvl.setIlvl(BigInteger.ZERO);

            CTDecimalNumber start = CTDecimalNumber.Factory.newInstance();
            start.setVal(BigInteger.ONE);
            lvl.setStart(start);

            CTNumFmt numFmt = CTNumFmt.Factory.newInstance();
            numFmt.setVal(isBullet ? STNumberFormat.BULLET : STNumberFormat.DECIMAL);
            lvl.setNumFmt(numFmt);

            CTLevelText lvlText = CTLevelText.Factory.newInstance();
            lvlText.setVal(isBullet ? "•" : "%1.");
            lvl.setLvlText(lvlText);

            var xwpfAbstractNum = new org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abstractNum);
            var abstractNumId = numbering.addAbstractNum(xwpfAbstractNum);
            return numbering.addNum(abstractNumId);
        } catch (Exception e) {
            return BigInteger.ZERO;
        }
    }
}
