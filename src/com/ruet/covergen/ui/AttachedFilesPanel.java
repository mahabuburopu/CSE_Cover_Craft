package com.ruet.covergen.ui;

import com.ruet.covergen.merge.ReportAttachment;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows the files the user attached as a numbered list.
 *
 * <p>Every row carries the serial number of the file, its name and the address it was taken
 * from, so the user can see at a glance what is going to be merged. The rows keep the order in
 * which the files were attached, because that is the order they are merged in.</p>
 */
public class AttachedFilesPanel extends JPanel {

    /**
     * The height the list is given at most, so the cover page preview keeps the space it
     * needs. The list scrolls when more files are attached than fit in it.
     */
    private static final int MAX_LIST_HEIGHT = 132;

    /** The column titles of the attached file list. */
    private static final String[] COLUMN_TITLES = {"No.", "File Name", "File Address"};

    /** The model behind the attached file list. */
    private final AttachedFilesTableModel tableModel = new AttachedFilesTableModel();

    private final JTable table = new JTable(tableModel);

    private final JLabel summaryLabel = new JLabel("  No file attached");

    /** The attachment the user selected in the list, or {@code null}. */
    private ReportAttachment.Attachment selected;

    public AttachedFilesPanel() {
        setLayout(new BorderLayout());
        setBackground(Color.WHITE);

        // The list must never grow past its own height, so it cannot push the cover page
        // preview out of the window.
        setPreferredSize(new Dimension(560, MAX_LIST_HEIGHT));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, MAX_LIST_HEIGHT));
        setMinimumSize(new Dimension(0, MAX_LIST_HEIGHT));

        JLabel title = new JLabel("  Attached Files");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        title.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        add(title, BorderLayout.NORTH);

        table.setFont(table.getFont().deriveFont(Font.PLAIN, 11.5f));
        table.setRowHeight(24);
        table.setGridColor(new Color(222, 226, 232));
        table.setShowVerticalLines(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.setFillsViewportHeight(false);
        table.getTableHeader().setReorderingAllowed(false);

        // The serial number keeps a fixed width, the file name takes what it needs and the
        // address gets the rest, so it is never pushed out of the panel.
        table.getColumnModel().getColumn(0).setPreferredWidth(36);
        table.getColumnModel().getColumn(0).setMaxWidth(44);
        table.getColumnModel().getColumn(1).setPreferredWidth(170);
        table.getColumnModel().getColumn(1).setMinWidth(110);
        TableColumn addressColumn = table.getColumnModel().getColumn(2);
        addressColumn.setPreferredWidth(320);
        addressColumn.setMinWidth(140);
        addressColumn.setCellRenderer(new AddressRenderer());

        // Clicking a row selects the file, so it can be removed again.
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row >= 0 && row < tableModel.getRowCount()) {
                    table.setRowSelectionInterval(row, row);
                }
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) {
                return;
            }
            int row = table.getSelectedRow();
            selected = row >= 0 && row < tableModel.getRowCount() ? tableModel.getItem(row) : null;
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(222, 226, 232)));
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        summaryLabel.setForeground(new Color(95, 102, 112));
        summaryLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
        add(summaryLabel, BorderLayout.SOUTH);
    }

    /**
     * Shows the attached files, in the order they were attached.
     */
    public void setAttachments(List<ReportAttachment.Attachment> attachments) {
        tableModel.setItems(attachments);
        selected = null;
        table.clearSelection();
        if (attachments == null || attachments.isEmpty()) {
            summaryLabel.setText("  No file attached");
            summaryLabel.setForeground(new Color(95, 102, 112));
        } else {
            int count = attachments.size();
            summaryLabel.setText("  " + count + " file" + (count == 1 ? "" : "s")
                    + " attached — merged in this order");
            summaryLabel.setForeground(new Color(24, 118, 66));
        }
    }

    /**
     * The attachment the user selected in the list, or {@code null} when nothing is selected.
     */
    public ReportAttachment.Attachment getSelected() {
        return selected;
    }

    /**
     * The rows of the attached file list.
     */
    private static final class AttachedFilesTableModel extends AbstractTableModel {
        private final List<ReportAttachment.Attachment> items = new ArrayList<>();

        void setItems(List<ReportAttachment.Attachment> attachments) {
            items.clear();
            if (attachments != null) {
                items.addAll(attachments);
            }
            fireTableDataChanged();
        }

        ReportAttachment.Attachment getItem(int row) {
            return items.get(row);
        }

        @Override
        public int getRowCount() {
            return items.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMN_TITLES.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMN_TITLES[column];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }

        @Override
        public Object getValueAt(int row, int column) {
            ReportAttachment.Attachment item = items.get(row);
            switch (column) {
                case 0:
                    return String.valueOf(row + 1);
                case 1:
                    return item.getFileName();
                default:
                    return item.getFileAddress();
            }
        }
    }

    /**
     * Draws the file address so a long path stays readable inside its column.
     *
     * <p>The beginning of the path is kept, because that is where the drive and the folders
     * are, and only the tail of a very long path is cut off.</p>
     */
    private static final class AddressRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            String text = value == null ? "" : value.toString();
            int available = Math.max(30, table.getColumnModel().getColumn(column).getWidth() - 12);
            if (text.length() > available) {
                text = text.substring(0, Math.max(3, available - 3)) + "...";
            }
            setToolTipText(value == null ? "" : value.toString());
            return super.getTableCellRendererComponent(table, text, isSelected, hasFocus, row, column);
        }
    }
}
