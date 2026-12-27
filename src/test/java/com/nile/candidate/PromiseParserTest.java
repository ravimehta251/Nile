package com.nile.candidate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import com.nile.evidence.SourceSpan;
import com.nile.note.Note;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PromiseParserTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private final PromiseParser parser = new PromiseParser();

    @Test
    void usesTheExactSyntheticPromiseAndSpans() {
        String text = "I promised Priya the roadmap by 24 December. We may discuss pricing next week.";
        var proposals = parser.extractCandidates(note(text), ZONE);
        assertThat(proposals).hasSize(1);
        var proposal = proposals.getFirst();
        assertThat(proposal.sentenceSource()).isEqualTo(new SourceSpan(7, 0, 44));
        assertThat(proposal.promisorSource()).isEqualTo(new SourceSpan(7, 0, 1));
        assertThat(proposal.recipient().source()).isEqualTo(new SourceSpan(7, 11, 16));
        assertThat(proposal.item().source()).isEqualTo(new SourceSpan(7, 17, 28));
        assertThat(proposal.dueDate().source()).isEqualTo(new SourceSpan(7, 32, 43));
        assertThat(proposal.dueDate().value()).isEqualTo(LocalDate.of(2026, 12, 24));
        assertThat(proposal.dueDate().inferred()).isTrue();
    }

    @Test
    void matchesOccurrencesInOriginalUtf16Text() {
        String sentence = "I promised Priya the Priya roadmap by 2028-02-29.";
        String text = "😀\r\n  " + sentence + "\n" + sentence;
        var proposals = parser.extractCandidates(note(text), ZONE);
        assertThat(proposals).hasSize(2);
        assertThat(proposals.getFirst().sentenceSource().start()).isEqualTo(6);
        assertThat(proposals.getLast().sentenceSource().start()).isEqualTo(text.lastIndexOf(sentence));
        for (Proposal proposal : proposals) {
            assertThat(slice(text, proposal.sentenceSource())).isEqualTo(sentence);
            assertThat(slice(text, proposal.promisorSource())).isEqualTo("I");
            assertThat(slice(text, proposal.recipient().source())).isEqualTo("Priya");
            assertThat(slice(text, proposal.item().source())).isEqualTo("the Priya roadmap");
            assertThat(slice(text, proposal.dueDate().source())).isEqualTo("2028-02-29");
            assertThat(proposal.dueDate().inferred()).isFalse();
        }
    }

    @Test
    void rejectsMalformedAndAmbiguousPromises() {
        String text = """
                We may discuss pricing next week.
                I promised Priya the roadmap by 31 February 2028.
                I promised Priya the roadmap by 2026-02-29.
                I did not promise Priya the roadmap by 24 December.
                I promised Priya not to send the roadmap by 24 December.
                I promised Priya the roadmap or the report by 24 December.
                I promised Priya the roadmap by 24 December or 25 December.
                I promised Priya the roadmap by Friday by 24 December.
                I promised Priya the  roadmap by 24 December.
                I promised Priya the roadmap by next week.
                Repeat this: I promised Priya the roadmap by 24 December.
                "I promised Priya the roadmap by 24 December."
                """;
        assertThat(parser.extractCandidates(note(text), ZONE)).isEmpty();
    }

    @Test
    void infersTheNoteYearInTheAppZoneWithoutRollingForward() {
        var note = new Note(7, "I promised Priya the roadmap by 1 January.",
                LocalDateTime.parse("2026-12-31T20:00:00"), null);
        assertThat(parser.extractCandidates(note, ZONE).getFirst().dueDate().value())
                .isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(parser.extractCandidates(note("I promised Priya the roadmap by 1 January."), ZONE)
                .getFirst().dueDate().value()).isEqualTo(LocalDate.of(2026, 1, 1));
        var explicitYear = parser.extractCandidates(note("I promised Priya the roadmap by 29 February 2028."), ZONE)
                .getFirst().dueDate();
        assertThat(explicitYear.value()).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThat(explicitYear.inferred()).isFalse();
    }

    @Test
    void handlesAMultiwordItemNearTheNoteSizeLimit() {
        String item = "a ".repeat(7_900) + "roadmap";
        String text = "I promised Priya " + item + " by 24 December.";
        assertThat(parser.extractCandidates(note(text), ZONE).getFirst().item().value()).isEqualTo(item);
    }

    @Test
    void requiresOneValidCorrectionAndReturnsItsDateOffsets() {
        String text = "\n   New due date is 2026-12-26.  \r\n";
        var correction = parser.extractCorrection(note(text)).orElseThrow();
        assertThat(slice(text, correction.source())).isEqualTo("2026-12-26");
        assertThat(correction.inferred()).isFalse();
        assertThat(parser.extractCorrection(note("New due date is 2026-02-29."))).isEmpty();
        assertThat(parser.extractCorrection(note("New due date is 2026-12-26. New due date is 2026-12-27.")))
                .isEmpty();
    }

    private static Note note(String text) {
        return new Note(7, text, LocalDateTime.parse("2026-12-24T02:30:00"), null);
    }

    private static String slice(String text, SourceSpan span) {
        return text.substring(span.start(), span.end());
    }
}
