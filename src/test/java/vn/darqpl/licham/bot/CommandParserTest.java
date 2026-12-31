package vn.darqpl.licham.bot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CommandParserTest {

    @Test
    void parsesSimpleCommand() {
        assertThat(CommandParser.parse("/homnay"))
                .contains(new CommandParser.ParsedCommand("/homnay", ""));
    }

    @Test
    void lowercasesNameAndKeepsArguments() {
        assertThat(CommandParser.parse("  /GIO   15 8 Giỗ cụ nội "))
                .contains(new CommandParser.ParsedCommand("/gio", "15 8 Giỗ cụ nội"));
    }

    @Test
    void parsesCommandAfterGroupMention() {
        assertThat(CommandParser.parse("@Bot Lịch Âm Nhà Mình /homnay"))
                .contains(new CommandParser.ParsedCommand("/homnay", ""));
        assertThat(CommandParser.parse("@Bot Lịch Âm Nhà Mình /tet"))
                .contains(new CommandParser.ParsedCommand("/tet", ""));
    }

    @Test
    void keepsSlashesInsideArguments() {
        assertThat(CommandParser.parse("/doi 15/8/2026"))
                .contains(new CommandParser.ParsedCommand("/doi", "15/8/2026"));
    }

    @Test
    void ignoresDatesAndPlainText() {
        assertThat(CommandParser.parse("15/8/2026")).isEmpty();
        assertThat(CommandParser.parse("mùng 1 Tết")).isEmpty();
        assertThat(CommandParser.parse("")).isEmpty();
        assertThat(CommandParser.parse(null)).isEmpty();
    }
}
