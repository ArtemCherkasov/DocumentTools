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

/**
 * NumberingHelper — creates numbering definitions in DOCX for bullet and
 * numbered lists. Each call creates a fresh abstractNum/num so list groups
 * are numbered independently (not as one continuous list).
 */
public class NumberingHelper {

    private int nextAbstractNumId = 0;

    public BigInteger getBulletNumId(XWPFDocument docx) {
        return createNumbering(docx, true);
    }

    public BigInteger getNumberedNumId(XWPFDocument docx) {
        return createNumbering(docx, false);
    }

    private BigInteger createNumbering(XWPFDocument docx, boolean isBullet) {
        try {
            XWPFNumbering numbering = docx.createNumbering();
            if (numbering == null) return BigInteger.ZERO;

            CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
            abstractNum.setAbstractNumId(BigInteger.valueOf(nextAbstractNumId++));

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

            // Set indentation matching etalon: left=470, hanging=399
            var pPr = lvl.addNewPPr();
            CTInd ind = pPr.addNewInd();
            ind.setLeft(BigInteger.valueOf(470));
            ind.setHanging(BigInteger.valueOf(399));

            var xwpfAbstractNum = new org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abstractNum);
            var abstractNumId = numbering.addAbstractNum(xwpfAbstractNum);
            return numbering.addNum(abstractNumId);
        } catch (Exception e) {
            return BigInteger.ZERO;
        }
    }
}
