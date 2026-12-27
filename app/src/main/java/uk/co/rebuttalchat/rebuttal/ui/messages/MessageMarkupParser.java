package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.SuperscriptSpan;
import android.text.style.TypefaceSpan;
import java.util.ArrayList;
import java.util.List;

public final class MessageMarkupParser {
    private static final int CODE_BG_COLOR = 0x22808080;

    private MessageMarkupParser() {}

    public static CharSequence parse(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        SpannableStringBuilder out = new SpannableStringBuilder();
        process(out, message, List.of());
        return out;
    }

    private static void process(SpannableStringBuilder out, String section, List<Character> activeTags) {
        int len = section.length();
        for (int index = 0; index < len - 2; index++) {
            char current = section.charAt(index);
            if (!isMarker(current)) {
                continue;
            }

            if (current == '`'
                    && section.charAt(index + 1) == '`'
                    && section.charAt(index + 2) == '`') {
                int end = section.indexOf("```", index + 3);
                if (end > 0) {
                    String before = section.substring(0, index);
                    String inside = section.substring(index + 3, end);
                    String after = section.substring(end + 3);

                    appendStyled(out, before, activeTags, false);

                    List<Character> nested = new ArrayList<>(activeTags);
                    nested.add('`');
                    appendStyled(out, inside, nested, true);

                    process(out, after, activeTags);
                    return;
                }
            } else {
                int end = section.indexOf(current, index + 2);
                if (end > 0) {
                    String before = section.substring(0, index);
                    String inside = section.substring(index + 1, end);
                    String after = section.substring(end + 1);

                    if (!before.isEmpty()) {
                        appendStyled(out, before, activeTags, false);
                    }

                    List<Character> nested = new ArrayList<>(activeTags);
                    nested.add(current);
                    if (current == '`') {
                        appendStyled(out, inside, nested, true);
                    } else {
                        process(out, inside, nested);
                    }

                    if (!after.isEmpty()) {
                        process(out, after, activeTags);
                    }
                    return;
                }
            }
        }

        appendStyled(out, section, activeTags, false);
    }

    private static boolean isMarker(char c) {
        return c == '*' || c == '~' || c == '`' || c == '_' || c == '^' || c == '+' || c == '-';
    }

    private static void appendStyled(
            SpannableStringBuilder out,
            String text,
            List<Character> tags,
            boolean isCodeBlockOrInline
    ) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int start = out.length();
        out.append(text);
        int end = out.length();

        for (char tag : tags) {
            Object span = switch (tag) {
                case '*' -> new StyleSpan(Typeface.BOLD);
                case '_' -> new StyleSpan(Typeface.ITALIC);
                case '~' -> new StrikethroughSpan();
                case '`' -> new TypefaceSpan("monospace");
                case '^' -> new SuperscriptSpan();
                case '-' -> new RelativeSizeSpan(0.82f);
                case '+' -> new RelativeSizeSpan(1.25f);
                default -> null;
            };
            if (span != null) {
                out.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        if (isCodeBlockOrInline) {
            out.setSpan(new BackgroundColorSpan(CODE_BG_COLOR), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
}
