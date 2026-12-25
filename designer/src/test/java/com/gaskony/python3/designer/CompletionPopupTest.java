package com.gaskony.python3.designer;

import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.autocomplete.BasicCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.CompletionCellRenderer;
import org.junit.jupiter.api.Test;

import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.text.View;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Script Console's autocomplete popup for "statistics.me": what each list entry reads, what choosing one
 * inserts, how wide the list is, and the description pane's HTML. Jedi answers name "median", complete "dian".
 */
class CompletionPopupTest {

    private final Python3CompletionProvider provider = new Python3CompletionProvider(null);

    private static CompletionResult jedi(String name, String complete, String signature) {
        return new CompletionResult(name, "function", complete, signature + " -> _NumberT",
                signature + "\nReturn the median (middle value) of numeric data. When the number of data points is odd,"
                        + " return the middle data point. When the number of data points is even, the median is"
                        + " interpolated by taking the average of the two middle values.", signature);
    }

    private static final List<CompletionResult> STATS = List.of(
            jedi("mean", "an", "mean(data)"),
            jedi("median", "dian", "median(data)"),
            jedi("median_grouped", "dian_grouped", "median_grouped(data, interval=1)"),
            jedi("median_high", "dian_high", "median_high(data)"));

    /** The text the AutoComplete library's own list renderer shows for an entry. */
    private static String listText(Completion c) {
        JList<Object> list = new JList<>();
        JLabel label = (JLabel) new CompletionCellRenderer().getListCellRendererComponent(list, c, 0, false, false);
        return label.getText().replaceAll("<[^>]*>", "").replace("&nbsp;", " ").trim();
    }

    @Test
    void eachEntryStartsWithTheWholeName() {
        List<String> shown = new ArrayList<>();
        for (CompletionResult r : STATS) {
            shown.add(listText(provider.toCompletion(r)));
        }
        assertThat(shown).containsExactly("mean - function", "median - function",
                "median_grouped - function", "median_high - function");
    }

    @Test
    void theTypedPartIsTheIdentifierAfterTheDotAndChoosingAnEntryCompletesIt() {
        JTextArea area = new JTextArea("import statistics\nstatistics.me");
        area.setCaretPosition(area.getDocument().getLength());
        assertThat(provider.getAlreadyEnteredText(area)).isEqualTo("me");

        // the library's own insertion: it replaces the already-entered text with the entry's replacement text
        class Inserting extends AutoCompletion {
            Inserting() {
                super(provider);
            }

            void choose(Completion c) {
                insertCompletion(c);
            }
        }
        Inserting ac = new Inserting();
        ac.install(area);
        ac.choose(provider.toCompletion(STATS.get(1)));
        assertThat(area.getText()).isEqualTo("import statistics\nstatistics.median");
    }

    private static FontMetrics metrics() {
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            return g.getFontMetrics(new Font(Font.DIALOG, Font.PLAIN, 13));
        } finally {
            g.dispose();
        }
    }

    @Test
    void theListIsWideEnoughForItsLongestEntryWithinLimits() {
        FontMetrics fm = metrics();
        List<Completion> entries = new ArrayList<>();
        for (CompletionResult r : STATS) {
            entries.add(provider.toCompletion(r));
        }
        int w = Python3CompletionProvider.choicesWidth(entries, fm);
        for (Completion c : entries) {
            assertThat(fm.stringWidth(c.toString()) + Python3CompletionProvider.CHOICES_CHROME)
                    .as("'%s' fits in %d px", c, w).isLessThanOrEqualTo(w);
        }
        assertThat(w).isBetween(Python3CompletionProvider.MIN_CHOICES_WIDTH, Python3CompletionProvider.MAX_CHOICES_WIDTH);

        assertThat(Python3CompletionProvider.choicesWidth(List.of(new BasicCompletion(provider, "x")), fm))
                .isEqualTo(Python3CompletionProvider.MIN_CHOICES_WIDTH);
        assertThat(Python3CompletionProvider.choicesWidth(
                List.of(new BasicCompletion(provider, "a".repeat(400), "function")), fm))
                .isEqualTo(Python3CompletionProvider.MAX_CHOICES_WIDTH);
    }

    @Test
    void theDescriptionWrapsToItsPaneAndItsHeadingIsDarkOnTheLightPane() {
        String html = provider.toCompletion(STATS.get(2)).getSummary();
        assertThat(html).doesNotContainPattern("width\\s*:");

        // laid out at the pane's width less a scroll bar, nothing needs more room than that
        int width = Python3CompletionProvider.DESC_WIDTH - 24;
        JEditorPane pane = new JEditorPane("text/html", html);
        pane.setSize(width, 2000);
        View root = pane.getUI().getRootView(pane);
        assertThat(root.getMinimumSpan(View.X_AXIS)).as("minimum width of the description").isLessThanOrEqualTo(width);

        // the heading word carries its own colour, with strong contrast on the pane the console sets
        String heading = "<b style='color: " + String.format("#%02x%02x%02x", ModernTheme.LIGHT_FOREGROUND.getRed(),
                ModernTheme.LIGHT_FOREGROUND.getGreen(), ModernTheme.LIGHT_FOREGROUND.getBlue()) + ";'>median_grouped</b>";
        assertThat(html).contains(heading);
        assertThat(contrast(ModernTheme.LIGHT_FOREGROUND, ModernTheme.LIGHT_BACKGROUND)).isGreaterThanOrEqualTo(7.0);
    }

    private static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }
}
