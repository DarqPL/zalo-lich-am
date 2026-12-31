package vn.darqpl.licham.bot;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts a slash command from a message. A command is a token starting with {@code /} at the start
 * of the message or after whitespace, so dates such as {@code 15/8/2026} are not mistaken for
 * commands and group mentions such as {@code @Bot Lịch Âm /homnay} still work.
 */
public final class CommandParser {

    private static final Pattern COMMAND = Pattern.compile("(?:^|\\s)(/\\S+)(?:\\s+(.*))?$", Pattern.DOTALL);

    private CommandParser() {
    }

    public record ParsedCommand(String name, String args) {
    }

    public static Optional<ParsedCommand> parse(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = COMMAND.matcher(rawText.strip());
        if (!matcher.find()) {
            return Optional.empty();
        }
        String name = matcher.group(1).toLowerCase(Locale.ROOT);
        String args = matcher.group(2) == null ? "" : matcher.group(2).strip();
        return Optional.of(new ParsedCommand(name, args));
    }
}
