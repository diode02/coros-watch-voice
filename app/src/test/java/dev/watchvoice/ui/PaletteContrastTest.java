package dev.watchvoice.ui;

import static org.junit.Assert.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

public final class PaletteContrastTest {
    @Test public void lightRolesHaveReadableContrast() throws Exception { check("values"); }
    @Test public void darkRolesHaveReadableContrast() throws Exception { check("values-night"); }

    private static void check(String qualifiers) throws Exception {
        Path res = Path.of("src/main/res/" + qualifiers + "/colors.xml");
        if (!Files.isRegularFile(res)) res = Path.of("app").resolve(res);
        Matcher entries = Pattern.compile("<color name=\"wrist_([a-z_]+)\">#([0-9A-Fa-f]{6})</color>")
                .matcher(String.join("\n", Files.readAllLines(res)));
        Map<String, Integer> colors = new HashMap<>();
        while (entries.find()) colors.put(entries.group(1), Integer.parseInt(entries.group(2), 16));

        for (String background : new String[] {"background", "surface", "selected"}) {
            for (String foreground : new String[] {"text", "muted", "accent", "error"}) {
                expectContrast(colors, foreground, background);
            }
        }
        expectContrast(colors, "on_accent", "accent");
        expectContrast(colors, "on_warning", "warning");
    }

    private static void expectContrast(Map<String, Integer> palette, String foreground, String background) {
        double a = luminance(palette.get(foreground)), b = luminance(palette.get(background));
        double contrast = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
        assertTrue(foreground + " on " + background + " has contrast " + contrast,
                contrast >= 4.5);
    }

    private static double luminance(int color) {
        return 0.2126 * linear(color >> 16 & 255)
                + 0.7152 * linear(color >> 8 & 255) + 0.0722 * linear(color & 255);
    }

    private static double linear(int channel) {
        double fraction = channel / 255.0;
        return fraction <= 0.04045 ? fraction / 12.92 : Math.pow((fraction + 0.055) / 1.055, 2.4);
    }
}
