package de.cismet.custom.visualdiff;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.netbeans.api.diff.DiffView;
import org.netbeans.api.editor.mimelookup.MimeLookup;
import org.netbeans.api.editor.settings.FontColorSettings;
import org.netbeans.api.java.lexer.JavaTokenId;
import org.netbeans.api.lexer.Language;
import org.netbeans.api.lexer.TokenHierarchy;
import org.netbeans.api.lexer.TokenSequence;
import org.netbeans.modules.editor.java.JavaKit;
import org.netbeans.modules.editor.search.SearchBar;

import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;
import javax.swing.text.StyleConstants;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Exercises the actual standalone Swing viewer, not a mock of the NetBeans
 * diff API. Run under a display (e.g. xvfb-run on Linux).
 */
@Timeout(60)
class VisualDiffGuiTest {

    private static final String PLAIN = "text/plain";
    private static final String JAVA = "text/x-java";
    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final String LEFT = "header\nold first\ncommon 1\ncommon 2\nold second\nfooter\n";
    private static final String RIGHT = "header\nnew first\ncommon 1\ncommon 2\nnew second\nfooter\n";
    private static final String SEARCH_TEXT = "uniqueterm";

    private final ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();
    private final Handler logHandler = new Handler() {
        @Override public void publish(LogRecord event) {
            if (event.getThrown() != null) {
                errors.add(event.getThrown());
            }
        }
        @Override public void flush() {
            // Errors are captured immediately; there is no buffered output.
        }
        @Override public void close() {
            // No external resources are owned by this handler.
        }
    };
    private Thread.UncaughtExceptionHandler previousHandler;
    private boolean monitoring;
    private JFrame frame;
    private DiffPanel panel;
    private Robot robot;

    @BeforeEach
    void openWindow() throws Exception {
        if (Boolean.getBoolean("visualdiff.gui.required")) {
            assertFalse(GraphicsEnvironment.isHeadless(), "CI requires a graphical display");
        }
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a graphical display");
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> errors.add(error));
        Logger.getLogger("").addHandler(logHandler);
        monitoring = true;
        robot = new Robot();
        robot.setAutoDelay(30);
        onEdt(() -> {
            frame = new JFrame("Visual diff regression test");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            panel = new DiffPanel(frame);
            frame.setContentPane(panel);
            frame.setSize(1000, 700);
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            frame.toFront();
            return null;
        });
        robot.waitForIdle();
    }

    @AfterEach
    void closeWindow() throws Exception {
        if (!monitoring) {
            return;
        }
        try {
            onEdt(() -> {
                if (frame != null) {
                    // SearchBar is a global NetBeans singleton: don't leave it attached to a disposed editor.
                    for (SearchBar bar : descendants(frame, SearchBar.class)) {
                        if (bar.isVisible()) {
                            bar.looseFocus();
                        }
                    }
                    frame.dispose();
                }
                return null;
            });
            if (robot != null) {
                robot.waitForIdle();
            }
            onEdt(() -> null);
        } finally {
            Logger.getLogger("").removeHandler(logHandler);
            Thread.setDefaultUncaughtExceptionHandler(previousHandler);
        }
        if (!errors.isEmpty()) {
            AssertionError failure = new AssertionError("Unexpected background/UI error(s)");
            errors.forEach(failure::addSuppressed);
            throw failure;
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "text/x-java", "text/html", "text/javascript", "application/json"})
    void displaysBothSourcesAndCountsTwoSeparatedChanges(String mime) throws Exception {
        String left = sourceFor(mime, "1", "2");
        String right = sourceFor(mime, "3", "4");
        DiffView view = compare(left, right, mime, 2);
        assertEquals(2, onEdt(view::getDifferenceCount));
        assertEquals(left, onEdt(() -> editorWithText(view, left).getText()));
        assertEquals(right, onEdt(() -> editorWithText(view, right).getText()));
        assertTrue(onEdt(() -> view.getComponent().isShowing()));
    }

    @Test
    void identicalSourcesHaveNoDifferencesAndNavigationDoesNotThrow() throws Exception {
        DiffView view = compare(LEFT, LEFT, PLAIN, 0);
        click(button("Next"));
        click(button("Previous"));
        assertEquals(0, onEdt(view::getDifferenceCount));
    }

    @Test
    void navigationButtonsHaveIconsAndWrapInBothDirections() throws Exception {
        DiffView view = compare(LEFT, RIGHT, PLAIN, 2);
        JButton next = button("Next");
        JButton previous = button("Previous");
        assertTrue(onEdt(() -> next.getIcon() != null && previous.getIcon() != null));
        await("initial difference", () -> onEdtUnchecked(() -> view.getCurrentDifference() >= 0));
        onEdt(() -> { view.setCurrentDifference(0); return null; });
        awaitIndex(view, 0);
        click(next);
        awaitIndex(view, 1);
        click(next);
        awaitIndex(view, 0);
        click(previous);
        awaitIndex(view, 1);
        click(previous);
        awaitIndex(view, 0);
    }

    @Test
    void missingAndBlankSourcesShowMissingStateAndRecover() throws Exception {
        onEdt(() -> {
            panel.setLeftAndRight(null, PLAIN, "left", RIGHT, PLAIN, "right");
            return null;
        });
        assertMissing();
        onEdt(() -> {
            panel.setLeft(" \t\n", PLAIN, "left");
            return null;
        });
        assertMissing();
        DiffView view = compare(LEFT, RIGHT, PLAIN, 2);
        onEdt(() -> {
            panel.setRight("", PLAIN, "right");
            return null;
        });
        assertMissing();
        DiffView recovered = compare(RIGHT, LEFT, PLAIN, 2);
        assertNotSame(view, recovered);
    }

    @Test
    void insertionAndDeletionWithUnicodeAreDisplayedWithoutCorruption() throws Exception {
        String left = "header\nremove café 日本語\ncommon 1\ncommon 2\nfooter\n";
        String right = "header\ncommon 1\ncommon 2\ninsert Ω naïve\nfooter\n";
        DiffView view = compare(left, right, PLAIN, 2);
        assertEquals(left, onEdt(() -> editorWithText(view, left).getText()));
        assertEquals(right, onEdt(() -> editorWithText(view, right).getText()));
    }

    @Test
    void distantDifferencesScrollBothPanes() throws Exception {
        StringBuilder left = new StringBuilder();
        StringBuilder right = new StringBuilder();
        for (int line = 0; line < 200; line++) {
            left.append("line ").append(line).append('\n');
            right.append("line ").append(line);
            if (line == 4 || line == 180) {
                right.append(" changed");
            }
            right.append('\n');
        }
        String leftText = left.toString();
        String rightText = right.toString();
        DiffView view = compare(leftText, rightText, PLAIN, 2);
        JEditorPane leftEditor = onEdt(() -> editorWithText(view, leftText));
        JEditorPane rightEditor = onEdt(() -> editorWithText(view, rightText));
        onEdt(() -> { view.setCurrentDifference(0); return null; });
        awaitIndex(view, 0);
        int startLeft = onEdt(() -> leftEditor.getVisibleRect().y);
        int startRight = onEdt(() -> rightEditor.getVisibleRect().y);
        click(button("Next"));
        awaitIndex(view, 1);
        await("both editors scrolled to distant difference", () -> onEdtUnchecked(() ->
                leftEditor.getVisibleRect().y > startLeft && rightEditor.getVisibleRect().y > startRight));
    }

    @Test
    void repeatedComparisonsReplaceTheViewAndItsDocuments() throws Exception {
        DiffView first = compare(LEFT, RIGHT, PLAIN, 2);
        String javaLeft = sourceFor(JAVA, "1", "2");
        String javaRight = sourceFor(JAVA, "3", "4");
        DiffView second = compare(javaLeft, javaRight, JAVA, 2);
        assertNotSame(first, second);
        assertFalse(onEdt(() -> first.getComponent().isShowing()));
        DiffView third = compare(RIGHT, LEFT, PLAIN, 2);
        assertNotSame(second, third);
        assertFalse(onEdt(() -> second.getComponent().isShowing()));
        assertEquals(LEFT, onEdt(() -> editorWithText(third, LEFT).getText()));
    }

    @Test
    void javaEditorsUseJavaKitLexerAndThemeColors() throws Exception {
        String left = sourceFor(JAVA, "1", "2");
        String right = sourceFor(JAVA, "3", "4");
        DiffView view = compare(left, right, JAVA, 2);
        onEdt(() -> {
            for (String text : List.of(left, right)) {
                JEditorPane editor = editorWithText(view, text);
                assertInstanceOf(JavaKit.class, editor.getEditorKit());
                assertEquals(JAVA, editor.getContentType());
                // NetBeans lexer access requires the document read lock, even on the EDT.
                editor.getDocument().render(() -> {
                    TokenSequence<?> tokens = TokenHierarchy.get(editor.getDocument()).tokenSequence();
                    assertNotNull(tokens, "Java editor document has no lexer");
                    assertEquals(JavaTokenId.language(), tokens.language());
                    tokens.moveStart();
                    boolean foundClass = false;
                    while (tokens.moveNext()) {
                        if (tokens.token().id() == JavaTokenId.CLASS) {
                            foundClass = true;
                            break;
                        }
                    }
                    assertTrue(foundClass, "Expected a Java keyword token");
                });
            }
            assertEquals(JavaTokenId.language(), Language.find(JAVA));
            FontColorSettings colors = MimeLookup.getLookup(JAVA).lookup(FontColorSettings.class);
            assertNotNull(colors);
            var keyword = colors.getTokenFontColors("keyword");
            assertNotNull(keyword);
            assertNotNull(keyword.getAttribute(StyleConstants.Foreground));
            assertNotNull(UIManager.getColor("nb.diff.added.color"));
            assertNotNull(UIManager.getColor("nb.diff.deleted.color"));
            assertNotNull(UIManager.getColor("nb.diff.changed.color"));
            String theme = System.getProperty("visualdiff.gui.theme");
            if (theme != null) {
                boolean dark = "dark".equals(theme);
                assertEquals(dark, MyColoringStorage.isUsingDarkMode());
                assertEquals(dark ? new Color(0x569CD6) : new Color(0x7F0055),
                        keyword.getAttribute(StyleConstants.Foreground));
                assertEquals(dark ? new Color(40, 80, 40) : new Color(229, 242, 229),
                        UIManager.getColor("nb.diff.added.color"));
            }
            return null;
        });
    }

    @Test
    void readOnlyJavaComparisonAllowsSelectionAndCopy() throws Exception {
        String left = sourceFor(JAVA, "1", "2");
        String right = sourceFor(JAVA, "3", "4");
        DiffView view = compare(left, right, JAVA, 2);
        JEditorPane editor = onEdt(() -> editorWithText(view, left));
        assertFalse(onEdt(editor::isEditable));
        click(editor);
        await("editor focus", () -> onEdtUnchecked(editor::isFocusOwner));
        shortcut(KeyEvent.VK_A);
        await("source selected", () -> onEdtUnchecked(() -> left.equals(editor.getSelectedText())));
        shortcut(KeyEvent.VK_C);
        await("source copied", () -> left.equals(clipboardText()));
        robot.keyPress(KeyEvent.VK_X);
        robot.keyRelease(KeyEvent.VK_X);
        robot.waitForIdle();
        assertEquals(left, onEdt(editor::getText), "Read-only source must not change");
    }

    @Test
    void findBarSearchesJavaSourceAndClosesWithEscape() throws Exception {
        String left = "class Example {\n int " + SEARCH_TEXT + " = 1;\n}\n";
        String right = left.replace("= 1", "= 2");
        DiffView view = compare(left, right, JAVA, 1);
        JEditorPane editor = onEdt(() -> editorWithText(view, left));
        click(editor);
        await("editor focus", () -> onEdtUnchecked(editor::isFocusOwner));
        shortcut(KeyEvent.VK_F);
        await("Find bar", () -> onEdtUnchecked(() ->
                descendants(frame, SearchBar.class).stream().anyMatch(Component::isShowing)));
        SearchBar bar = onEdt(() -> descendants(frame, SearchBar.class).stream()
                .filter(Component::isShowing).findFirst().orElseThrow());
        JTextComponent field = onEdt(() -> descendants(bar, JTextComponent.class).stream()
                .filter(Component::isShowing).filter(JTextComponent::isEditable).findFirst().orElseThrow());
        click(field);
        shortcut(KeyEvent.VK_A);
        for (char c : SEARCH_TEXT.toCharArray()) {
            int key = KeyEvent.getExtendedKeyCodeForChar(c);
            robot.keyPress(key);
            robot.keyRelease(key);
        }
        // Enter executes the real Find Next action, not a direct search API invocation.
        robot.keyPress(KeyEvent.VK_ENTER);
        robot.keyRelease(KeyEvent.VK_ENTER);
        await("matching source text selected", () -> onEdtUnchecked(() ->
                SEARCH_TEXT.equals(editor.getSelectedText())));
        robot.keyPress(KeyEvent.VK_ESCAPE);
        robot.keyRelease(KeyEvent.VK_ESCAPE);
        await("Find bar closed", () -> onEdtUnchecked(() -> !bar.isShowing()));
        assertEquals(left, onEdt(editor::getText));
    }

    private DiffView compare(String left, String right, String mime, int expectedCount) throws Exception {
        DiffView old = onEdt(panel::getDiffView);
        onEdt(() -> {
            panel.setLeftAndRight(left, mime, "Left source", right, mime, "Right source");
            return null;
        });
        await("new diff view with loaded sources and " + expectedCount + " differences", () ->
                onEdtUnchecked(() -> {
                    DiffView view = panel.getDiffView();
                    return view != null && view != old && view.getComponent().isShowing()
                            && view.getDifferenceCount() == expectedCount
                            && hasBothSources(view, left, right);
                }));
        return onEdt(panel::getDiffView);
    }

    private static boolean hasBothSources(DiffView view, String left, String right) {
        List<JEditorPane> editors = descendants(view.getComponent(), JEditorPane.class);
        long leftCount = editors.stream().filter(Component::isShowing)
                .filter(editor -> left.equals(editor.getText())).count();
        return left.equals(right) ? leftCount >= 2 : leftCount >= 1 && editors.stream()
                .filter(Component::isShowing).anyMatch(editor -> right.equals(editor.getText()));
    }

    private static JEditorPane editorWithText(DiffView view, String expected) {
        return descendants(view.getComponent(), JEditorPane.class).stream()
                .filter(Component::isShowing)
                .filter(editor -> expected.equals(editor.getText()))
                .findFirst().orElseThrow(() -> new AssertionError("Source editor not found"));
    }

    private static String sourceFor(String mime, String first, String second) {
        return switch (mime) {
            case JAVA -> "class Example {\n int first = " + first + ";\n // separator\n"
                    + " // separator two\n int second = " + second + ";\n}\n";
            case "text/html" -> "<html>\n<p>" + first + "</p>\n<div>same</div>\n"
                    + "<div>same again</div>\n<p>" + second + "</p>\n</html>\n";
            case "text/javascript", "application/json" -> "{\n \"first\": " + first + ",\n"
                    + " \"same\": 0,\n \"sameAgain\": 0,\n \"second\": " + second + "\n}\n";
            default -> "header\n" + first + "\ncommon 1\ncommon 2\n" + second + "\nfooter\n";
        };
    }

    private void assertMissing() throws Exception {
        String message = ResourceBundle.getBundle("de/cismet/custom/visualdiff/Bundle", Locale.ENGLISH)
                .getString("DiffPanel.txtFilesMissing.text");
        await("missing-input message", () -> onEdtUnchecked(() ->
                descendants(panel, JLabel.class).stream().anyMatch(label ->
                        label.isShowing() && message.equals(label.getText()))));
        DiffView view = onEdt(panel::getDiffView);
        if (view != null) {
            assertFalse(onEdt(() -> view.getComponent().isShowing()));
        }
    }

    private void awaitIndex(DiffView view, int index) throws InterruptedException {
        await("difference index " + index, () -> onEdtUnchecked(() -> view.getCurrentDifference() == index));
    }

    private JButton button(String name) throws Exception {
        return onEdt(() -> descendants(frame.getJMenuBar(), JButton.class).stream()
                .filter(button -> name.equals(button.getText()))
                .findFirst().orElseThrow());
    }

    private void click(Component component) throws Exception {
        Point center = onEdt(() -> {
            assertTrue(component.isShowing());
            Point p = component.getLocationOnScreen();
            return new Point(p.x + component.getWidth() / 2, p.y + component.getHeight() / 2);
        });
        robot.mouseMove(center.x, center.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.waitForIdle();
    }

    private void shortcut(int key) {
        int modifier = (Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() & InputEvent.META_DOWN_MASK) != 0
                ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
        robot.keyPress(modifier);
        robot.keyPress(key);
        robot.keyRelease(key);
        robot.keyRelease(modifier);
        robot.waitForIdle();
    }

    private static String clipboardText() {
        try {
            return Objects.toString(Toolkit.getDefaultToolkit().getSystemClipboard()
                    .getData(DataFlavor.stringFlavor), "");
        } catch (Exception notReady) {
            return "";
        }
    }

    private void await(String description, BooleanSupplier condition) throws InterruptedException {
        CompletableFuture<Void> complete = new CompletableFuture<>();
        Timer timer = onEdtUnchecked(() -> {
            Timer poll = new Timer(25, event -> {
                try {
                    assertTrue(errors.isEmpty(), () -> "UI error while waiting for " + description + ": " + errors);
                    if (condition.getAsBoolean()) {
                        complete.complete(null);
                    }
                } catch (AssertionError | RuntimeException failure) {
                    complete.completeExceptionally(failure);
                }
            });
            poll.start();
            return poll;
        });
        try {
            complete.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            fail("Timed out waiting for " + description, timeout);
        } catch (ExecutionException failed) {
            fail("Error while waiting for " + description, failed.getCause());
        } finally {
            onEdtUnchecked(() -> { timer.stop(); return null; });
        }
    }

    private static <T extends Component> List<T> descendants(Component root, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (type.isInstance(root)) {
            result.add(type.cast(root));
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                result.addAll(descendants(child, type));
            }
        }
        return result;
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.call();
        }
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static <T> T onEdtUnchecked(Callable<T> action) {
        try {
            return onEdt(action);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }
}
