package com.ruet.covergen.ui;

import com.ruet.covergen.layout.CoverLayout;
import com.ruet.covergen.model.CoverPageData;
import com.ruet.covergen.model.StudentInfo;
import com.ruet.covergen.model.Teacher;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Live scaled A4 preview of the RUET cover page using Graphics2D.
 */
public class CoverPreviewPanel extends JPanel {
    private static final int VIRTUAL_WIDTH = 595;
    private static final int VIRTUAL_HEIGHT = 842;

    /** The ratio of the A4 sheet: width against height. */
    private static final double A4_RATIO = (double) VIRTUAL_WIDTH / VIRTUAL_HEIGHT;

    private BufferedImage logoImage;
    private CoverPageData data;

    public CoverPreviewPanel(Path baseDir) {
        setBackground(new Color(228, 232, 238));
        // The preview scales the A4 sheet into whatever space it is given, so the preferred
        // size only sets the starting ratio. The sheet is never cut off and never stretched,
        // so what the user sees always has the proportions of the exported page.
        setPreferredSize(new Dimension(460, 650));
        loadLogo(baseDir);
    }

    private void loadLogo(Path baseDir) {
        try (InputStream stream = CoverPreviewPanel.class.getResourceAsStream("/ruet_logo.png")) {
            if (stream != null) {
                logoImage = ImageIO.read(stream);
                return;
            }
        } catch (IOException ignored) {
            // Fall through
        }
        Path fallback = baseDir.resolve("resources").resolve("ruet_logo.png");
        if (Files.exists(fallback)) {
            try {
                logoImage = ImageIO.read(fallback.toFile());
            } catch (IOException ignored) {
                logoImage = null;
            }
        }
    }

    public void setCoverPageData(CoverPageData data) {
        this.data = data;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            int pad = 8;
            int availW = Math.max(120, getWidth() - pad * 2);
            int availH = Math.max(160, getHeight() - pad * 2);

            // The sheet is scaled to the largest size that still fits into the panel in both
            // directions, so the cover page uses the whole preview box instead of leaving a
            // wide empty margin beside it. Scaling only by the height would keep the A4
            // ratio but waste all the horizontal space.
            double fitScale = Math.min((double) availW / VIRTUAL_WIDTH, (double) availH / VIRTUAL_HEIGHT);
            int pageW = (int) Math.round(VIRTUAL_WIDTH * fitScale);
            int pageH = (int) Math.round(VIRTUAL_HEIGHT * fitScale);
            pageW = Math.max(1, Math.min(pageW, availW));
            pageH = Math.max(1, Math.min(pageH, availH));

            int pageX = Math.max(0, (getWidth() - pageW) / 2);
            int pageY = Math.max(0, (getHeight() - pageH) / 2);

            // Drop shadow
            g2.setColor(new Color(0, 0, 0, 35));
            g2.fillRect(pageX + 4, pageY + 4, pageW, pageH);

            // White A4 sheet
            g2.setColor(Color.WHITE);
            g2.fillRect(pageX, pageY, pageW, pageH);
            g2.setColor(new Color(180, 185, 195));
            g2.drawRect(pageX, pageY, pageW, pageH);

            if (data == null) {
                return;
            }

            double scale = (double) pageW / VIRTUAL_WIDTH;
            g2.translate(pageX, pageY);
            g2.scale(scale, scale);

            drawVirtualPage(g2);
        } finally {
            g2.dispose();
        }
    }

    private void drawVirtualPage(Graphics2D g2) {
        g2.setColor(Color.BLACK);
        int marginX = 54;
        int contentW = VIRTUAL_WIDTH - marginX * 2;
        int y = 58;

        // Motto (12.5 pt)
        Font mottoFont = new Font("Times New Roman", Font.PLAIN, 13);
        y = drawCentered(g2, "Heaven's Light is Our Guide", mottoFont, y);
        y += 8;

        // Crest (sized from the shared layout metrics, mirroring the PDF renderer)
        if (logoImage != null) {
            int logoH = Math.round(CoverLayout.LOGO_HEIGHT_PT);
            int logoW = (int) Math.round((double) logoImage.getWidth() / logoImage.getHeight() * logoH);
            int logoX = (VIRTUAL_WIDTH - logoW) / 2;
            g2.drawImage(logoImage, logoX, y, logoW, logoH, null);
            y += logoH + Math.round(CoverLayout.LOGO_GAP_PT);
        } else {
            y += 130;
        }

        // University Header (16 pt bold)
        Font uniFont = new Font("Times New Roman", Font.BOLD, 16);
        y = drawCentered(g2, data.getUniversityHeader(), uniFont, y);

        // Department line (14 pt bold) directly under the university name
        String deptHeader = data.getDepartmentHeader();
        if (deptHeader != null && !deptHeader.isEmpty()) {
            Font deptFont = new Font("Times New Roman", Font.BOLD, 14);
            y = drawCentered(g2, deptHeader, deptFont, y);
        }
        y += 38;

        // Underlined Document Type (17 pt bold underlined)
        Font docTypeBase = new Font("Times New Roman", Font.BOLD, 17);
        Map<TextAttribute, Object> attrs = new java.util.HashMap<>(docTypeBase.getAttributes());
        attrs.put(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON);
        Font docTypeFont = docTypeBase.deriveFont(attrs);
        y = drawCentered(g2, data.getDocumentType().isEmpty() ? "LAB REPORT" : data.getDocumentType(), docTypeFont, y);
        y += 34;

        // Course Details (14 pt)
        Font detailFont = new Font("Times New Roman", Font.PLAIN, 14);
        int labelX = marginX;
        int colonX = marginX + 118;
        int valX = marginX + 136;
        int valMaxW = marginX + contentW - valX;

        y = drawDetailRow(g2, detailFont, labelX, colonX, valX, valMaxW, "Course no", data.getCourseNo(), y);
        y = drawDetailRow(g2, detailFont, labelX, colonX, valX, valMaxW, "Course title", data.getCourseTitle(), y);
        if (!data.getItemNumber().isEmpty()) {
            String itemLbl = data.getItemLabel().isEmpty() ? "Experiment no" : data.getItemLabel();
            y = drawDetailRow(g2, detailFont, labelX, colonX, valX, valMaxW, itemLbl, data.getItemNumber(), y);
        }
        if (!data.getTopicValue().isEmpty()) {
            String topicLbl = data.getTopicLabel().isEmpty() ? "Experiment name" : data.getTopicLabel();
            y = drawDetailRow(g2, detailFont, labelX, colonX, valX, valMaxW, topicLbl, data.getTopicValue(), y);
        }

        // Submission Block positioned toward lower part of A4 page
        int subY = Math.max(y + 40, 610);
        int midX = VIRTUAL_WIDTH / 2;
        int rightColX = midX + 14;
        int colMaxW = (contentW / 2) - 18;

        Font subHeaderFont = new Font("Times New Roman", Font.BOLD, 14);
        Font subBodyFont = new Font("Times New Roman", Font.PLAIN, 12);

        StudentInfo s = data.getStudentInfo();
        int leftEndY = subY;
        g2.setFont(subHeaderFont);
        g2.drawString("Submitted by", marginX, leftEndY);
        leftEndY += 24;
        g2.setFont(subBodyFont);
        leftEndY = drawWrapped(g2, "Name: " + s.getName(), marginX, leftEndY, colMaxW, 17);
        leftEndY = drawWrapped(g2, "Roll: " + s.getRoll(), marginX, leftEndY, colMaxW, 17);
        if (!s.getSection().isEmpty()) {
            leftEndY = drawWrapped(g2, "Section: " + s.getSection(), marginX, leftEndY, colMaxW, 17);
        }
        if (!s.getSession().isEmpty()) {
            leftEndY = drawWrapped(g2, "Session: " + s.getSession(), marginX, leftEndY, colMaxW, 17);
        }
        // The student's department is not printed: the university name at the top of the
        // page already says which department this cover page belongs to.

        Teacher t = data.getTeacher();
        int rightEndY = subY;
        g2.setFont(subHeaderFont);
        g2.drawString("Submitted to", rightColX, rightEndY);
        rightEndY += 24;
        g2.setFont(subBodyFont);
        rightEndY = drawWrapped(g2, t.getName(), rightColX, rightEndY, colMaxW, 17);
        rightEndY = drawWrapped(g2, t.getDesignation() + ",", rightColX, rightEndY, colMaxW, 17);
        rightEndY = drawWrapped(g2, t.getFormattedDepartmentLine(), rightColX, rightEndY, colMaxW, 17);

        int lineBottom = Math.max(leftEndY, rightEndY) - 6;
        g2.setStroke(new BasicStroke(1.1f));
        g2.drawLine(midX, subY - 13, midX, lineBottom);

        // Dates at the very bottom of the page
        int dateY = Math.max(lineBottom + 36, 782);
        g2.setFont(subBodyFont);
        if (!data.getDateOfExperiment().isEmpty()) {
            g2.drawString("Date of Experiment: " + data.getDateOfExperiment(), marginX, dateY);
        }
        if (!data.getDateOfSubmission().isEmpty()) {
            String subDateStr = "Date of Submission: " + data.getDateOfSubmission();
            int strW = g2.getFontMetrics().stringWidth(subDateStr);
            g2.drawString(subDateStr, marginX + contentW - strW, dateY);
        }
    }

    private int drawCentered(Graphics2D g2, String text, Font font, int baselineY) {
        g2.setFont(font);
        FontMetrics fm = g2.getFontMetrics();
        int x = (VIRTUAL_WIDTH - fm.stringWidth(text)) / 2;
        g2.drawString(text, x, baselineY);
        return baselineY + fm.getHeight();
    }

    private int drawDetailRow(Graphics2D g2, Font font, int labelX, int colonX, int valX, int valMaxW,
                              String label, String value, int y) {
        g2.setFont(font);
        g2.drawString(label, labelX, y);
        g2.drawString(":", colonX, y);
        return drawWrapped(g2, value, valX, y, valMaxW, 20) + 8;
    }

    private int drawWrapped(Graphics2D g2, String text, int x, int y, int maxWidth, int lineHeight) {
        if (text == null || text.isEmpty()) {
            return y + lineHeight;
        }
        FontMetrics fm = g2.getFontMetrics();
        List<String> lines = wrapText(text, fm, maxWidth);
        int curY = y;
        for (String line : lines) {
            g2.drawString(line, x, curY);
            curY += lineHeight;
        }
        return curY;
    }

    private static List<String> wrapText(String text, FontMetrics fm, int maxWidth) {
        if (fm.stringWidth(text) <= maxWidth) {
            return Collections.singletonList(text);
        }
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            if (current.length() == 0) {
                current.append(word);
            } else if (fm.stringWidth(current + " " + word) <= maxWidth) {
                current.append(' ').append(word);
            } else {
                lines.add(current.toString());
                current = new StringBuilder(word);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }
}
