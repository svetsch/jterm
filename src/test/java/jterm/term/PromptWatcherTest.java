package jterm.term;

import jterm.model.Command;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptWatcherTest {

    private static void feed(PromptWatcher w, String s) {
        w.onOutput(s.toCharArray(), 0, s.length());
    }

    @Test
    void answersSudoPromptOnceEvenWithColours() {
        List<String> sent = new ArrayList<>();
        PromptWatcher w = new PromptWatcher(sent::add);
        w.expect(Pattern.compile(Command.DEFAULT_PROMPT_PATTERN), "pw\r", Duration.ofSeconds(10), null);
        feed(w, "\u001B[01;32mbob@host\u001B[00m$ sudo -i\r\n");
        assertTrue(sent.isEmpty());
        feed(w, "[sudo] password ");
        feed(w, "for bob: ");
        assertEquals(List.of("pw\r"), sent);
        assertFalse(w.isArmed());
        feed(w, "\r\nSorry, try again.\r\n[sudo] password for bob: ");
        assertEquals(1, sent.size(), "one-shot: never answers twice");
    }

    @Test
    void ignoresPromptsSeenBeforeArmingAndExpires() throws Exception {
        List<String> sent = new ArrayList<>();
        PromptWatcher w = new PromptWatcher(sent::add);
        feed(w, "Password: ");
        w.expect(Pattern.compile(Command.DEFAULT_PROMPT_PATTERN), "pw\r", Duration.ofMillis(50), null);
        feed(w, "ls\r\n");
        assertTrue(sent.isEmpty());
        Thread.sleep(80);
        feed(w, "Password: ");
        assertTrue(sent.isEmpty(), "expired rule must not answer");
    }

    @Test
    void defaultPatternMatchesCommonPrompts() {
        Pattern p = Pattern.compile(Command.DEFAULT_PROMPT_PATTERN);
        assertTrue(p.matcher("[sudo] password for alice: ").find());
        assertTrue(p.matcher("Password:").find());
        assertTrue(p.matcher("Mot de passe : ").find());
        assertFalse(p.matcher("Password: changed successfully\r\n$ ").find());
    }
}
