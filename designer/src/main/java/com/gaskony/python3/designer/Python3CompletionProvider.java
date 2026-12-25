package com.gaskony.python3.designer;

import org.fife.ui.autocomplete.BasicCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.DefaultCompletionProvider;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Custom completion provider for Python code that uses the Gateway's Jedi-powered
 * completion engine to provide intelligent auto-completion suggestions.
 *
 * v2.4.0: Enhanced error handling and diagnostics
 */
public class Python3CompletionProvider extends DefaultCompletionProvider {
    private static final Logger logger = LoggerFactory.getLogger(Python3CompletionProvider.class);

    private final Python3RestClient restClient;
    private boolean jediAvailable = true;  // Assume available until proven otherwise
    private long lastFailureTime = 0;
    private static final long FAILURE_COOLDOWN = 60000;  // 1 minute cooldown after failures

    /**
     * Hard cap on how long a completion fetch may hold the EDT. The AutoComplete
     * library invokes {@link #getCompletionsImpl} synchronously on the EDT, so a
     * slow or cold Jedi must never be allowed to freeze the Designer. On timeout
     * we return no completions; the request keeps running server-side and warms
     * Jedi, so the next Ctrl+Space is typically fast. A timeout deliberately does
     * NOT trigger the failure cooldown.
     */
    private static final long COMPLETION_TIMEOUT_MS = 1500;

    /** Narrowest and widest the choices list may be, in pixels at the list's font. */
    static final int MIN_CHOICES_WIDTH = 260;
    static final int MAX_CHOICES_WIDTH = 560;
    /** Room for the list's icon gap, insets and vertical scroll bar beside the longest entry's text. */
    static final int CHOICES_CHROME = 48;
    /** Width of the description pane; its HTML has no fixed width, so it wraps to this. */
    static final int DESC_WIDTH = 420;

    /** Told the completions just fetched, before the list shows them (the console sizes the list from them). */
    private java.util.function.Consumer<List<Completion>> sizeListener;

    public Python3CompletionProvider(Python3RestClient restClient) {
        this.restClient = restClient;
    }

    void setSizeListener(java.util.function.Consumer<List<Completion>> listener) {
        this.sizeListener = listener;
    }

    /**
     * One Jedi completion as a list entry. Jedi's {@code complete} is only the rest of the word still to type
     * ("an" for "me" -> "mean"); the list shows and inserts the whole name, which replaces the identifier part
     * already typed ({@link #getAlreadyEnteredText}). The short description is the kind (function, module, ...),
     * so an entry reads "mean - function"; signature and docstring are in the description pane.
     */
    BasicCompletion toCompletion(CompletionResult result) {
        String name = result.getText() != null ? result.getText() : "";
        if (name.isEmpty() && result.getComplete() != null) {
            name = result.getComplete();
        }
        return new BasicCompletion(this, name, result.getType(), buildSummary(result));
    }

    /**
     * Width for the choices list: the longest entry's text at the list's font plus the list's own chrome,
     * between {@link #MIN_CHOICES_WIDTH} and {@link #MAX_CHOICES_WIDTH}.
     */
    static int choicesWidth(List<? extends Completion> completions, java.awt.FontMetrics fm) {
        int longest = 0;
        for (Completion c : completions) {
            longest = Math.max(longest, fm.stringWidth(c.toString()));
        }
        return Math.max(MIN_CHOICES_WIDTH, Math.min(MAX_CHOICES_WIDTH, longest + CHOICES_CHROME));
    }

    /**
     * Returns true if autocomplete is currently available.
     *
     * @return true if Jedi is available, false otherwise
     */
    public boolean isAvailable() {
        return jediAvailable && (System.currentTimeMillis() - lastFailureTime > FAILURE_COOLDOWN);
    }

    /**
     * Returns a status message about autocomplete availability.
     *
     * @return status message
     */
    public String getStatusMessage() {
        if (!jediAvailable) {
            return "Autocomplete unavailable (Jedi not installed)";
        } else if (System.currentTimeMillis() - lastFailureTime < FAILURE_COOLDOWN) {
            long secondsRemaining = (FAILURE_COOLDOWN - (System.currentTimeMillis() - lastFailureTime)) / 1000;
            return "Autocomplete temporarily disabled (" + secondsRemaining + "s cooldown)";
        } else {
            return "Autocomplete ready (Ctrl+Space)";
        }
    }

    @Override
    protected List<Completion> getCompletionsImpl(JTextComponent comp) {
        List<Completion> completions = new ArrayList<>();

        if (!(comp instanceof RSyntaxTextArea)) {
            return completions;
        }

        RSyntaxTextArea textArea = (RSyntaxTextArea) comp;

        try {
            // Get cursor position
            int caretPos = textArea.getCaretPosition();
            int lineNum = textArea.getLineOfOffset(caretPos);
            int lineStart = textArea.getLineStartOffset(lineNum);
            int column = caretPos - lineStart;

            // Get all code in the editor
            String code = textArea.getText();

            // Convert to 1-based line number for Python
            int pythonLine = lineNum + 1;

            logger.debug("Getting completions at line {}, column {}", pythonLine, column);

            // Fetch over Gateway RPC on a background thread, bounded by
            // COMPLETION_TIMEOUT_MS so the EDT can never be frozen by a slow call.
            List<CompletionResult> results;
            try {
                results = CompletableFuture.supplyAsync(() -> {
                    try {
                        return restClient.getCompletions(code, pythonLine, column);
                    } catch (Exception ex) {
                        throw new CompletionException(ex);
                    }
                }).get(COMPLETION_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                logger.debug("Completion request exceeded {} ms (Jedi may be warming up); returning none",
                        COMPLETION_TIMEOUT_MS);
                return completions;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return completions;
            } catch (ExecutionException ee) {
                // Unwrap so the existing Jedi-detection / cooldown logic below sees
                // the original exception message.
                Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
                throw cause instanceof Exception ? (Exception) cause : new Exception(cause);
            }

            // Convert CompletionResult objects to RSyntaxTextArea Completion objects
            for (CompletionResult result : results) {
                completions.add(toCompletion(result));
            }
            if (sizeListener != null) {
                sizeListener.accept(completions);
            }

            logger.debug("Providing {} completions", completions.size());

            // Mark Jedi as available if we got results successfully
            if (!jediAvailable && !results.isEmpty()) {
                jediAvailable = true;
                logger.info("Autocomplete now available (Jedi detected)");
            }

        } catch (BadLocationException e) {
            logger.error("Failed to get cursor position", e);
        } catch (Exception e) {
            // Distinguish between different error types
            String errorMsg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";

            if (errorMsg.contains("jedi") || errorMsg.contains("not installed") || errorMsg.contains("module not found")) {
                // Jedi not available
                if (jediAvailable) {
                    logger.warn("Autocomplete unavailable: Jedi not installed on Gateway. Install with: pip install jedi");
                    jediAvailable = false;
                }
            } else {
                // Other error - temporary failure
                logger.debug("Failed to get completions from Gateway: {}", e.getMessage());
                lastFailureTime = System.currentTimeMillis();
            }
            // Return empty list on error - don't break the user experience
        }

        return completions;
    }

    /**
     * Builds a rich HTML summary for the completion popup.
     *
     * @param result the completion result
     * @return HTML-formatted summary
     */
    String buildSummary(CompletionResult result) {
        // No fixed width: the HTML wraps to the description pane. Every colour is explicit and from ModernTheme,
        // matching the pane's own background (set by the console), so nothing depends on the Designer's look and feel.
        StringBuilder html = new StringBuilder();
        html.append("<html><body style='padding: 4px; color: ").append(hex(ModernTheme.LIGHT_FOREGROUND)).append(";'>");

        // Type badge
        if (result.getType() != null) {
            html.append("<span style='background-color: ").append(getTypeColor(result.getType()))
                .append("; color: ").append(hex(ModernTheme.LIGHT_BACKGROUND))
                .append("; font-weight: bold;'>&nbsp;")
                .append(escapeHtml(result.getType().toUpperCase()))
                .append("&nbsp;</span>&nbsp; ");
        }

        // Completion text: the heading
        html.append("<b style='color: ").append(hex(ModernTheme.LIGHT_FOREGROUND)).append(";'>")
            .append(escapeHtml(result.getText())).append("</b>");

        // Signature
        if (result.getSignature() != null && !result.getSignature().isEmpty()) {
            html.append("<br><code style='color: ").append(hex(ModernTheme.LIGHT_FOREGROUND_MUTED)).append(";'>")
                .append(escapeHtml(result.getSignature()))
                .append("</code>");
        }

        // Description
        if (result.getDescription() != null && !result.getDescription().isEmpty()) {
            html.append("<p style='margin-top: 5px; color: ").append(hex(ModernTheme.LIGHT_FOREGROUND_SECONDARY)).append(";'>")
                .append(escapeHtml(result.getDescription()))
                .append("</p>");
        }

        // Docstring (first 200 chars)
        if (result.getDocstring() != null && !result.getDocstring().isEmpty()) {
            String docstring = result.getDocstring();
            if (docstring.length() > 200) {
                docstring = docstring.substring(0, 200) + "...";
            }
            html.append("<p style='margin-top: 5px; color: ").append(hex(ModernTheme.LIGHT_FOREGROUND_SECONDARY))
                .append("; font-style: italic;'>")
                .append(escapeHtml(docstring))
                .append("</p>");
        }

        html.append("</body></html>");
        return html.toString();
    }

    private static String hex(java.awt.Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    /**
     * Gets a color for the completion type badge (white text on it).
     *
     * @param type the completion type (function, class, module, etc.)
     * @return hex color code
     */
    private String getTypeColor(String type) {
        switch (type.toLowerCase()) {
            case "function":
            case "method":
                return hex(ModernTheme.LIGHT_PRIMARY);
            case "class":
                return hex(ModernTheme.WARNING_TEXT);
            case "keyword":
                return hex(ModernTheme.ERROR);
            case "variable":
            case "instance":
                return hex(ModernTheme.LIGHT_SUCCESS);
            default:
                return hex(ModernTheme.LIGHT_FOREGROUND_MUTED);
        }
    }

    /**
     * Escapes HTML special characters.
     *
     * @param text the text to escape
     * @return escaped HTML
     */
    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;")
                   .replace("\"", "&quot;")
                   .replace("'", "&#39;");
    }

    @Override
    public String getAlreadyEnteredText(JTextComponent comp) {
        String text = "";
        try {
            // Get the text from the start of the current word to the cursor
            int caretPos = comp.getCaretPosition();
            int start = caretPos;

            // Find the start of the identifier being typed (letter, digit, or underscore). Not across a dot:
            // Jedi completes the member after the dot ("statistics.me" -> "mean"), and the chosen name replaces
            // exactly this much text.
            while (start > 0) {
                char ch = comp.getText(start - 1, 1).charAt(0);
                if (!Character.isLetterOrDigit(ch) && ch != '_') {
                    break;
                }
                start--;
            }

            text = comp.getText(start, caretPos - start);

        } catch (BadLocationException e) {
            logger.error("Failed to get already entered text", e);
        }

        return text;
    }
}
