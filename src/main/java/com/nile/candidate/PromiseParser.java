package com.nile.candidate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.nile.evidence.DueDate;
import com.nile.evidence.SourceSpan;
import com.nile.evidence.SourcedValue;
import com.nile.note.Note;
import org.springframework.stereotype.Component;

@Component
public class PromiseParser {
    private static final String WORD = "[\\p{L}\\p{M}\\p{N}]++(?:[-'’][\\p{L}\\p{M}\\p{N}]++)*+";
    private static final String ITEM = WORD + "(?: (?!by )" + WORD + ")*+";
    private static final String ISO_DATE = "[0-9]{4}-[0-9]{2}-[0-9]{2}";
    private static final String ENGLISH_DATE = "[0-9]{1,2} [A-Z][a-z]+(?: [0-9]{4})?";
    private static final Pattern PROMISE = Pattern.compile(
            "(?:\\A|(?<=[.!?\\r\\n]))[ \\t]*(?<sentence>(?<promisor>I) promised (?<recipient>"
            + WORD + ") (?<item>" + ITEM + ") by (?<date>"
            + ISO_DATE + "|" + ENGLISH_DATE + ")\\.)");
    private static final Pattern AMBIGUOUS_WORD = Pattern.compile(
            "(?:^| )(?:by|or|not|never|no|if|unless|maybe|perhaps|possibly|\\S+n['’]t)(?: |$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CORRECTION = Pattern.compile(
            "\\A\\s*New due date is (?<date>" + ISO_DATE + ")\\.\\s*\\z");
    private static final DateTimeFormatter ENGLISH = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT);

    public List<Proposal> extractCandidates(Note note, ZoneId zone) {
        int creationYear = note.createdAt().toInstant(ZoneOffset.UTC).atZone(zone).getYear();
        Matcher matches = PROMISE.matcher(note.text());
        List<Proposal> proposals = new ArrayList<>();
        while (matches.find()) {
            String item = matches.group("item");
            if (AMBIGUOUS_WORD.matcher(item).find() || AMBIGUOUS_WORD.matcher(matches.group("recipient")).find()) {
                continue;
            }
            String dateText = matches.group("date");
            boolean inferred = dateText.indexOf('-') < 0 && dateText.lastIndexOf(' ') == dateText.indexOf(' ');
            var date = parseDate(dateText, inferred, creationYear);
            if (date.isPresent()) {
                proposals.add(new Proposal(span(note, matches, "sentence"), span(note, matches, "promisor"),
                        new SourcedValue<>(matches.group("recipient"), span(note, matches, "recipient")),
                        new SourcedValue<>(item, span(note, matches, "item")),
                        new DueDate(date.get(), span(note, matches, "date"), inferred)));
            }
        }
        return proposals;
    }

    public Optional<DueDate> extractCorrection(Note note) {
        Matcher match = CORRECTION.matcher(note.text());
        if (!match.matches()) {
            return Optional.empty();
        }
        return parseDate(match.group("date"), false, 0)
                .map(date -> new DueDate(date, span(note, match, "date"), false));
    }

    private static Optional<LocalDate> parseDate(String text, boolean inferred, int creationYear) {
        try {
            LocalDate date = text.indexOf('-') >= 0
                    ? LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE)
                    : LocalDate.parse(inferred ? text + " " + creationYear : text, ENGLISH);
            return date.getYear() >= 1000 ? Optional.of(date) : Optional.empty();
        } catch (DateTimeParseException invalidDate) {
            return Optional.empty();
        }
    }

    private static SourceSpan span(Note note, Matcher match, String group) {
        return new SourceSpan(note.id(), match.start(group), match.end(group));
    }
}
