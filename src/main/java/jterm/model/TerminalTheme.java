package jterm.model;

import java.util.List;
import java.util.Optional;

/**
 * A terminal colour scheme: default foreground / background and the 16 ANSI colours
 * (black, red, green, yellow, blue, magenta, cyan, white, then their bright variants), as 0xRRGGBB.
 */
public record TerminalTheme(String name, int foreground, int background, int[] palette, boolean dark) {

    public static final String DEFAULT_NAME = "Campbell";

    private static final int[] PUTTY = {
            0x000000, 0xBB0000, 0x00BB00, 0xBBBB00, 0x0000BB, 0xBB00BB, 0x00BBBB, 0xBBBBBB,
            0x555555, 0xFF5555, 0x55FF55, 0xFFFF55, 0x5555FF, 0xFF55FF, 0x55FFFF, 0xFFFFFF};
    private static final int[] SOLARIZED = {
            0x073642, 0xDC322F, 0x859900, 0xB58900, 0x268BD2, 0xD33682, 0x2AA198, 0xEEE8D5,
            0x002B36, 0xCB4B16, 0x586E75, 0x657B83, 0x839496, 0x6C71C4, 0x93A1A1, 0xFDF6E3};
    private static final int[] TANGO = {
            0x2E3436, 0xCC0000, 0x4E9A06, 0xC4A000, 0x3465A4, 0x75507B, 0x06989A, 0xD3D7CF,
            0x555753, 0xEF2929, 0x8AE234, 0xFCE94F, 0x729FCF, 0xAD7FA8, 0x34E2E2, 0xEEEEEC};

    public static final List<TerminalTheme> BUILT_IN = List.of(
            new TerminalTheme("Campbell", 0xCCCCCC, 0x0C0C0C, new int[]{
                    0x0C0C0C, 0xC50F1F, 0x13A10E, 0xC19C00, 0x0037DA, 0x881798, 0x3A96DD, 0xCCCCCC,
                    0x767676, 0xE74856, 0x16C60C, 0xF9F1A5, 0x3B78FF, 0xB4009E, 0x61D6D6, 0xF2F2F2}, true),
            new TerminalTheme("PuTTY", 0xBBBBBB, 0x000000, PUTTY, true),
            new TerminalTheme("Solarized Dark", 0x839496, 0x002B36, SOLARIZED, true),
            new TerminalTheme("Solarized Light", 0x657B83, 0xFDF6E3, SOLARIZED, false),
            new TerminalTheme("Dracula", 0xF8F8F2, 0x282A36, new int[]{
                    0x21222C, 0xFF5555, 0x50FA7B, 0xF1FA8C, 0xBD93F9, 0xFF79C6, 0x8BE9FD, 0xF8F8F2,
                    0x6272A4, 0xFF6E6E, 0x69FF94, 0xFFFFA5, 0xD6ACFF, 0xFF92DF, 0xA4FFFF, 0xFFFFFF}, true),
            new TerminalTheme("Monokai", 0xF8F8F2, 0x272822, new int[]{
                    0x272822, 0xF92672, 0xA6E22E, 0xF4BF75, 0x66D9EF, 0xAE81FF, 0xA1EFE4, 0xF8F8F2,
                    0x75715E, 0xF92672, 0xA6E22E, 0xF4BF75, 0x66D9EF, 0xAE81FF, 0xA1EFE4, 0xF9F8F5}, true),
            new TerminalTheme("Nord", 0xD8DEE9, 0x2E3440, new int[]{
                    0x3B4252, 0xBF616A, 0xA3BE8C, 0xEBCB8B, 0x81A1C1, 0xB48EAD, 0x88C0D0, 0xE5E9F0,
                    0x4C566A, 0xBF616A, 0xA3BE8C, 0xEBCB8B, 0x81A1C1, 0xB48EAD, 0x8FBCBB, 0xECEFF4}, true),
            new TerminalTheme("Gruvbox Dark", 0xEBDBB2, 0x282828, new int[]{
                    0x282828, 0xCC241D, 0x98971A, 0xD79921, 0x458588, 0xB16286, 0x689D6A, 0xA89984,
                    0x928374, 0xFB4934, 0xB8BB26, 0xFABD2F, 0x83A598, 0xD3869B, 0x8EC07C, 0xEBDBB2}, true),
            new TerminalTheme("One Dark", 0xABB2BF, 0x282C34, new int[]{
                    0x282C34, 0xE06C75, 0x98C379, 0xE5C07B, 0x61AFEF, 0xC678DD, 0x56B6C2, 0xABB2BF,
                    0x5C6370, 0xE06C75, 0x98C379, 0xE5C07B, 0x61AFEF, 0xC678DD, 0x56B6C2, 0xFFFFFF}, true),
            new TerminalTheme("Tango Light", 0x2E3436, 0xFFFFFF, TANGO, false),
            new TerminalTheme("Tango Dark", 0xD3D7CF, 0x2E3436, TANGO, true),
            new TerminalTheme("Paper", 0x1F2937, 0xFAFAF7, new int[]{
                    0x1F2937, 0xB91C1C, 0x15803D, 0xA16207, 0x1D4ED8, 0x7E22CE, 0x0E7490, 0x9CA3AF,
                    0x4B5563, 0xDC2626, 0x16A34A, 0xCA8A04, 0x2563EB, 0x9333EA, 0x0891B2, 0x111827}, false),
            new TerminalTheme("Retro Green", 0x33FF66, 0x000000, PUTTY, true),
            new TerminalTheme("Retro Amber", 0xFFB000, 0x000000, PUTTY, true));

    public static Optional<TerminalTheme> find(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        return BUILT_IN.stream().filter(t -> t.name.equalsIgnoreCase(name.trim())).findFirst();
    }

    public static TerminalTheme findOrDefault(String name) {
        return find(name).orElseGet(() -> find(DEFAULT_NAME).orElseThrow());
    }

    /** The same theme with other default colours (null keeps the theme's). */
    public TerminalTheme withColors(Integer fg, Integer bg) {
        int b = bg == null ? background : bg;
        return new TerminalTheme(name, fg == null ? foreground : fg, b, palette, luminance(b) < 0.5);
    }

    /** Selection background: the default background moved 35% towards the foreground. */
    public int selectionBackground() {
        return blend(background, foreground, 0.35);
    }

    public static double luminance(int rgb) {
        return (0.2126 * ((rgb >> 16) & 0xFF) + 0.7152 * ((rgb >> 8) & 0xFF) + 0.0722 * (rgb & 0xFF)) / 255.0;
    }

    static int blend(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** "#RRGGBB" → 0xRRGGBB, or null when blank / invalid. */
    public static Integer parseHex(String s) {
        if (s == null || s.isBlank()) return null;
        String h = s.trim().startsWith("#") ? s.trim().substring(1) : s.trim();
        try {
            return h.length() == 6 ? Integer.parseInt(h, 16) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String toHex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    @Override
    public String toString() {
        return name;
    }
}
