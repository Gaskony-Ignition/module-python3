package com.gaskony.python3.designer;

import org.junit.jupiter.api.Test;

import javax.swing.JTable;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.Component;
import java.awt.Font;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Diagnostics dialog's log table: the Level column shows its header and every level name whole (the README
 * picture showed "Le..." and "IN..."), in the dialog's own fonts and in the same fonts at the Designer's 2x scaling,
 * and a message's line break stays visible.
 */
class DiagnosticsLogColumnsTest {

    /** True when the renderer's text fits the column without the "..." cut. */
    private static void assertWhole(JTable table, int column, Object value, boolean header) {
        TableColumn col = table.getColumnModel().getColumn(column);
        TableCellRenderer r = header ? table.getTableHeader().getDefaultRenderer() : table.getCellRenderer(0, column);
        Component c = r.getTableCellRendererComponent(table, value, false, false, header ? -1 : 0, column);
        // the text a JTable cell has room for: the column width less the cell spacing
        int room = col.getWidth() - table.getIntercellSpacing().width;
        assertThat(c.getPreferredSize().width)
                .as("%s '%s' in %s (needs %d px, column %d px)", header ? "header" : "cell", value, c.getFont(),
                        c.getPreferredSize().width, col.getWidth())
                .isLessThanOrEqualTo(room);
    }

    private static void assertLevelColumnWhole(JTable table) {
        assertWhole(table, 1, "Level", true);
        for (String level : DiagnosticsPanel.LOG_LEVELS) {
            assertWhole(table, 1, level, false);
        }
        assertWhole(table, 0, "Time", true);
        assertWhole(table, 0, "11:20:59", false);
    }

    @Test
    void levelColumnFitsTheLongestLevelAndItsHeaderInTheDialogsFont() {
        JTable table = new DiagnosticsPanel().logsTable();
        assertThat(table.getFont()).isEqualTo(ModernTheme.withSize(ModernTheme.FONT_REGULAR, 11));
        assertLevelColumnWhole(table);
    }

    @Test
    void levelColumnRefitsWhenTheDesignerScalesTheFonts() {
        JTable table = new DiagnosticsPanel().logsTable();
        // The README picture's Designer drew the dialog's 11 pt fonts at twice the size.
        table.setFont(ModernTheme.withSize(ModernTheme.FONT_REGULAR, 22));
        table.getTableHeader().setFont(ModernTheme.withSize(ModernTheme.FONT_BOLD, 22));
        assertLevelColumnWhole(table);
        Font big = table.getFont();
        assertThat(table.getColumnModel().getColumn(1).getWidth())
                .isGreaterThan(table.getFontMetrics(big).stringWidth("ERROR"));
    }

    @Test
    void messageLineBreakShowsAsBackslashN() {
        assertThat(DiagnosticsPanel.oneLine("import statistics\nstatistics.mean([1, 2])"))
                .isEqualTo("import statistics\\nstatistics.mean([1, 2])");
        assertThat(DiagnosticsPanel.oneLine("a\r\nb\rc")).isEqualTo("a\\nb\\nc");
        JTable table = new DiagnosticsPanel().logsTable();
        Component c = table.getCellRenderer(0, 2)
                .getTableCellRendererComponent(table, "import statistics\nstatistics.mean([1, 2])", false, false, 0, 2);
        assertThat(((javax.swing.JLabel) c).getText()).isEqualTo("import statistics\\nstatistics.mean([1, 2])");
    }
}
