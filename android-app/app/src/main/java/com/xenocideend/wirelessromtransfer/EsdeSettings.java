package com.xenocideend.wirelessromtransfer;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the bits of ES-DE's own es_settings.xml that change where it looks for things. */
public final class EsdeSettings {
    private static final Pattern MEDIA_DIRECTORY =
        Pattern.compile("<string\\s+name=\"MediaDirectory\"\\s+value=\"([^\"]*)\"");

    private EsdeSettings() {}

    /** ES-DE's custom media folder, or "" when it uses the default (or the file cant be read). */
    public static String mediaDirectory(File esSettings) {
        try {
            return mediaDirectoryFrom(new String(Files.readAllBytes(esSettings.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    // only a full path counts, anything relative or with ES-DE's own placeholders falls back to the default
    static String mediaDirectoryFrom(String xml) {
        Matcher m = MEDIA_DIRECTORY.matcher(xml);
        if (!m.find()) {
            return "";
        }
        String value = m.group(1).replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
        value = AppSettings.trimSlash(value);
        return value.startsWith("/") && value.length() > 1 ? value : "";
    }
}
