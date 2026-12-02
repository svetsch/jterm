package jterm.term;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Watches terminal output and answers expected prompts once (sudo password, telnet login...).
 * Answers are only given while a rule is armed, and each rule fires at most once.
 */
public class PromptWatcher {

    private static final Pattern ANSI = Pattern.compile(
            "\u001B\\[[0-9;?<>=]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)|\u001B[()][0-9A-Za-z]|\u001B[@-Z\\\\-_=>78]");
    private static final int TAIL = 1024;

    private record Rule(Pattern pattern, String answer, long deadline, Runnable onAnswered) {
    }

    private final Consumer<String> sender;
    private final List<Rule> rules = new ArrayList<>();
    private final StringBuilder tail = new StringBuilder();

    /** @param sender writes text to the remote side */
    public PromptWatcher(Consumer<String> sender) {
        this.sender = sender;
    }

    /** Arms a one-shot answer; output seen before this call is ignored. */
    public synchronized void expect(Pattern prompt, String answer, Duration timeout, Runnable onAnswered) {
        tail.setLength(0);
        rules.add(new Rule(prompt, answer, System.currentTimeMillis() + timeout.toMillis(), onAnswered));
    }

    public synchronized boolean isArmed() {
        rules.removeIf(r -> r.deadline < System.currentTimeMillis());
        return !rules.isEmpty();
    }

    public synchronized void clear() {
        rules.clear();
    }

    /** Called with each chunk of output received from the remote side. */
    public void onOutput(char[] buf, int off, int len) {
        String answer = null;
        Runnable callback = null;
        synchronized (this) {
            if (rules.isEmpty()) return;
            tail.append(buf, off, len);
            if (tail.length() > TAIL * 2) tail.delete(0, tail.length() - TAIL);
            String text = ANSI.matcher(tail).replaceAll("");
            long now = System.currentTimeMillis();
            for (Iterator<Rule> it = rules.iterator(); it.hasNext(); ) {
                Rule r = it.next();
                if (r.deadline < now) {
                    it.remove();
                } else if (r.pattern.matcher(text).find()) {
                    it.remove();
                    tail.setLength(0);
                    answer = r.answer;
                    callback = r.onAnswered;
                    break;
                }
            }
        }
        if (answer != null) {
            sender.accept(answer);
            if (callback != null) callback.run();
        }
    }
}
