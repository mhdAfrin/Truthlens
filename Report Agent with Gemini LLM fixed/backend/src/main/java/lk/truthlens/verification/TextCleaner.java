package lk.truthlens.verification;

import java.text.Normalizer;

/** Removes invisible characters that news sites insert into article text and that break matching. */
final class TextCleaner {
    private TextCleaner() {}

    static String clean(String text) {
        if (text == null) return null;
        String cleaned = text
            .replaceAll("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u206A-\\u206F\\uFEFF\\u00AD\\u180E]", "")
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ');
        return Normalizer.normalize(cleaned, Normalizer.Form.NFC);
    }
}
