package com.ruet.covergen.layout;

/**
 * Shared layout metrics for the A4 RUET cover page.
 *
 * <p>The cover page is rendered by three independent renderers (DOCX, PDF and the live
 * Swing preview). They must agree on the crest size and the vertical rhythm around it,
 * otherwise the preview stops matching the exported document. Keeping the numbers here
 * makes that agreement explicit and adjustable in one place.</p>
 */
public final class CoverLayout {
    private CoverLayout() {
    }

    /** Height of the RUET crest on the cover page, in PostScript points (1/72 inch). */
    public static final float LOGO_HEIGHT_PT = 180f; // 2.50 inches

    /** Height of the RUET crest in English Metric Units (914400 EMU per inch). */
    public static final long LOGO_HEIGHT_EMU = Math.round(LOGO_HEIGHT_PT * 12700L);

    /** Vertical gap between the crest and the university header line. */
    public static final float LOGO_GAP_PT = 22f;

    /** Vertical gap between the crest and the university header line, in twips. */
    public static final int LOGO_GAP_TWIPS = (int) Math.round(LOGO_GAP_PT * 20);
}
