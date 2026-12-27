package com.nile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class NileHttpTest {
    private static final String SAMPLE =
            "I promised Priya the roadmap by 24 December. We may discuss pricing next week.";
    private static final String SENTENCE = "I promised Priya the roadmap by 24 December.";
    private static final String ACCEPT = "{\"accept\":true}";
    private static final String REJECT = "{\"accept\":false}";
    private static final Instant DECEMBER_24 = Instant.parse("2026-12-24T02:30:00Z");
    private static final Instant DECEMBER_26 = Instant.parse("2026-12-26T02:30:00Z");
    private static final List<String> OWNED_TABLES = List.of(
            "confirmation_receipt", "follow_up_task", "commitment", "candidate", "note", "owner_write_guard");

    @LocalServerPort
    private int port;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AdjustableClock clock;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final List<Long> owners = new ArrayList<>();
    private long owner;

    @BeforeEach
    void resetClockAndAllocateOwner() {
        clock.set(DECEMBER_24);
        owner = newOwner();
    }

    @AfterEach
    void cleanOwnedFixtures() {
        http.close();
        for (String table : OWNED_TABLES) {
            for (long fixtureOwner : owners) {
                jdbc.update("DELETE FROM " + table + " WHERE owner_id = ?", fixtureOwner);
            }
        }
    }

    @Test
    void candidateAndConfirmedStaySeparate() throws Exception {
        long noteId = save(owner, SAMPLE);
        JsonNode initial = json(extract(owner, noteId), 200);
        assertThat(initial.size()).isEqualTo(1);
        assertThat(json(extract(owner, noteId), 200)).isEqualTo(initial);
        assertThat(initial.get(0).path("status").asText()).isEqualTo("candidate");
        assertThat(initial.get(0).path("dueDate").path("inferred").asBoolean()).isTrue();
        assertThat(count("candidate", owner)).isEqualTo(1);
        assertThat(count("commitment", owner)).isZero();
        assertThat(count("follow_up_task", owner)).isZero();
        assertThat(brief(owner).isEmpty()).isTrue();

        long candidateId = initial.get(0).path("id").asLong();
        assertThat(confirm(owner, candidateId, "declined", REJECT).statusCode()).isEqualTo(400);
        var response = confirm(owner, candidateId, "sample", ACCEPT);
        JsonNode receipt = json(response, 201);
        assertThat(etag(response)).isEqualTo("\"1\"");
        assertThat(receipt.path("status").asText()).isEqualTo("confirmed");
        assertThat(receipt.path("taskStatus").asText()).isEqualTo("open");
        assertThat(receipt.path("version").asLong()).isEqualTo(1);
        assertThat(count("commitment", owner)).isEqualTo(1);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
        assertThat(count("confirmation_receipt", owner)).isEqualTo(1);
        assertThat(json(extract(owner, noteId), 200)).isEqualTo(initial);
        assertThat(brief(owner).size()).isEqualTo(1);
        JsonNode line = brief(owner).get(0);
        assertThat(line.path("commitmentId")).isEqualTo(receipt.path("commitmentId"));
        assertThat(line.path("taskId")).isEqualTo(receipt.path("taskId"));
        assertThat(line.path("promisor").path("value").asLong()).isEqualTo(owner);
        assertThat(line.path("item").path("value").asText()).isEqualTo("the roadmap");
        assertThat(line.toString()).doesNotContain("pricing", "done", "next week");
        assertEvidence(line, noteId, SAMPLE, SENTENCE, "the roadmap", "24 December");
    }

    @Test
    void evidenceSurvivesRepeatedTextNewlinesAndSurrogatePairs() throws Exception {
        String sentence = "I promised Priya the Priya roadmap by 2026-12-24.";
        String text = "😀\r\n  " + sentence + "\n" + sentence;
        long noteId = save(owner, text);
        JsonNode found = json(extract(owner, noteId), 200);
        assertThat(found.size()).isEqualTo(2);
        assertThat(found.get(0).path("sentenceSource").path("start").asInt()).isEqualTo(6);
        assertThat(found.get(1).path("sentenceSource").path("start").asInt()).isEqualTo(text.lastIndexOf(sentence));
        for (JsonNode proposal : found) {
            assertEvidence(proposal, noteId, text, sentence, "the Priya roadmap", "2026-12-24");
        }
        assertThat(json(extract(owner, save(owner, "We may discuss pricing next week.")), 200).isEmpty()).isTrue();
        assertThat(count("candidate", owner)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT note_text FROM note WHERE owner_id = ? AND id = ?",
                String.class, owner, noteId)).isEqualTo(text);
    }

    @Test
    void simultaneousConfirmationAndLaterRetriesShareOnePair() throws Exception {
        long candidateId = candidate(owner, save(owner, SAMPLE));
        var responses = race(() -> confirm(owner, candidateId, "retry", ACCEPT),
                () -> confirm(owner, candidateId, "retry", ACCEPT));
        JsonNode first = json(responses.get(0), 201);
        assertThat(json(responses.get(1), 201)).isEqualTo(first);
        assertThat(etag(responses.get(0))).isEqualTo(etag(responses.get(1))).isEqualTo("\"1\"");
        assertThat(json(confirm(owner, candidateId, "retry", ACCEPT), 201)).isEqualTo(first);
        assertThat(json(confirm(owner, candidateId, "Retry", ACCEPT), 201)).isEqualTo(first);
        assertThat(confirm(owner, candidateId, "retry", REJECT).statusCode()).isEqualTo(409);
        long otherCandidate = candidate(owner, save(owner, SAMPLE));
        assertThat(confirm(owner, otherCandidate, "retry", ACCEPT).statusCode()).isEqualTo(409);
        assertThat(count("commitment", owner)).isEqualTo(1);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
        assertThat(count("confirmation_receipt", owner)).isEqualTo(2);

        long otherOwner = newOwner();
        long independentCandidate = candidate(otherOwner, save(otherOwner, SAMPLE));
        JsonNode independent = json(confirm(otherOwner, independentCandidate, "retry", ACCEPT), 201);
        assertThat(independent.path("taskId")).isNotEqualTo(first.path("taskId"));
        assertThat(count("confirmation_receipt", otherOwner)).isEqualTo(1);
    }

    @Test
    void rollsBackCommitmentAndReceiptOnTaskInsertFailure() throws Exception {
        long candidateId = candidate(owner, save(owner, SAMPLE));
        String checkName = "test_task_failure_" + owner;
        jdbc.execute("ALTER TABLE follow_up_task ADD CONSTRAINT " + checkName + " CHECK (owner_id <> " + owner + ")");
        try {
            var failure = confirm(owner, candidateId, "roll-back", ACCEPT);
            assertThat(json(failure, 500).path("message").asText()).isEqualTo("The request could not be completed");
            assertThat(count("commitment", owner)).isZero();
            assertThat(count("follow_up_task", owner)).isZero();
            assertThat(count("confirmation_receipt", owner)).isZero();
            assertThat(count("candidate", owner)).isEqualTo(1);
        } finally {
            jdbc.execute("ALTER TABLE follow_up_task DROP CHECK " + checkName);
        }
        json(confirm(owner, candidateId, "roll-back", ACCEPT), 201);
        assertThat(count("commitment", owner)).isEqualTo(1);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
        assertThat(count("confirmation_receipt", owner)).isEqualTo(1);
    }

    @Test
    void updatesTheLiveDateAndKeepsAllOriginalEvidenceAndTaskIdentity() throws Exception {
        Fixture fixture = confirmedSample();
        JsonNode original = brief(owner).get(0);
        String note = "New due date is 2026-12-26.";
        long source = save(owner, note);
        String body = dateChange("2026-12-26", source);
        var update = patch(owner, fixture.commitmentId(), "\"1\"", body);
        JsonNode updated = json(update, 200);
        assertThat(updated.path("version").asLong()).isEqualTo(2);
        assertThat(etag(update)).isEqualTo("\"2\"");
        assertThat(brief(owner).isEmpty()).isTrue();
        assertThat(patch(owner, fixture.commitmentId(), "\"1\"", body).statusCode()).isEqualTo(412);

        clock.set(DECEMBER_26);
        JsonNode line = brief(owner).get(0);
        assertThat(line).isEqualTo(updated);
        for (String field : List.of("commitmentId", "sentenceSource", "promisor", "recipient", "item",
                "taskId", "taskStatus", "status")) {
            assertThat(line.path(field)).isEqualTo(original.path(field));
        }
        assertThat(line.path("taskId").asLong()).isEqualTo(fixture.taskId());
        assertThat(line.path("dueDate").path("value").asText()).isEqualTo("2026-12-26");
        assertThat(line.path("dueDate").path("inferred").asBoolean()).isFalse();
        assertSlice(line.path("dueDate").path("source"), source, note, "2026-12-26");
        assertThat(count("follow_up_task", owner)).isEqualTo(1);

        var historicalRetry = confirm(owner, fixture.candidateId(), "fixture", ACCEPT);
        assertThat(etag(historicalRetry)).isEqualTo("\"1\"");
        assertThat(json(historicalRetry, 201).path("version").asLong()).isEqualTo(1);
        assertThat(brief(owner).get(0)).isEqualTo(line);
    }

    @Test
    void revokingOriginalHidesPromiseAndPreservesHistoricalReceipt() throws Exception {
        Fixture fixture = confirmedSample();
        assertThat(revoke(owner, fixture.noteId()).statusCode()).isEqualTo(204);
        assertThat(brief(owner).isEmpty()).isTrue();
        assertThat(extract(owner, fixture.noteId()).statusCode()).isEqualTo(409);
        assertThat(confirm(owner, fixture.candidateId(), "fresh", ACCEPT).statusCode()).isEqualTo(409);
        var retry = confirm(owner, fixture.candidateId(), "fixture", ACCEPT);
        assertThat(json(retry, 201).path("taskId").asLong()).isEqualTo(fixture.taskId());
        assertThat(etag(retry)).isEqualTo("\"1\"");
        assertThat(brief(owner).isEmpty()).isTrue();
        assertThat(count("commitment", owner)).isEqualTo(1);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
    }

    @Test
    void revokingOriginalHidesCorrectedPromise() throws Exception {
        Fixture fixture = confirmedSample();
        long correction = save(owner, "New due date is 2026-12-26.");
        json(patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-26", correction)), 200);
        clock.set(DECEMBER_26);
        assertThat(brief(owner).size()).isEqualTo(1);
        assertThat(revoke(owner, fixture.noteId()).statusCode()).isEqualTo(204);
        assertThat(brief(owner).isEmpty()).isTrue();
        assertThat(revokedAt(correction)).isNull();
    }

    @Test
    void revokingCurrentCorrectionMakesDateUnknownUntilNewEvidenceArrives() throws Exception {
        Fixture fixture = confirmedSample();
        long correction = save(owner, "New due date is 2026-12-26.");
        json(patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-26", correction)), 200);
        assertThat(revoke(owner, correction).statusCode()).isEqualTo(204);
        assertThat(jdbc.queryForObject("""
                SELECT evidence_status FROM current_commitment_due_date WHERE owner_id = ? AND commitment_id = ?
                """, String.class, owner, fixture.commitmentId())).isEqualTo("unknown");
        assertThat(jdbc.queryForObject("""
                SELECT due_date FROM current_commitment_due_date WHERE owner_id = ? AND commitment_id = ?
                """, String.class, owner, fixture.commitmentId())).isNull();
        assertThat(brief(owner).isEmpty()).isTrue();
        clock.set(DECEMBER_26);
        assertThat(brief(owner).isEmpty()).isTrue();
        assertThat(revokedAt(fixture.noteId())).isNull();

        long replacement = save(owner, "New due date is 2026-12-26.");
        JsonNode updated = json(patch(owner, fixture.commitmentId(), "\"2\"", dateChange("2026-12-26", replacement)),
                200);
        assertThat(updated.path("version").asLong()).isEqualTo(3);
        assertThat(brief(owner).get(0)).isEqualTo(updated);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
    }

    @Test
    void repeatingRevokePreservesTheOriginalRevocationTimestamp() throws Exception {
        long note = save(owner, SAMPLE);
        assertThat(revoke(owner, note).statusCode()).isEqualTo(204);
        String revoked = revokedAt(note);
        assertThat(revoked).isNotNull();
        clock.set(DECEMBER_26);
        assertThat(revoke(owner, note).statusCode()).isEqualTo(204);
        assertThat(revokedAt(note)).isEqualTo(revoked);
    }

    @Test
    void twoValidEditsWithTheSameVersionProduceOneWinner() throws Exception {
        Fixture fixture = confirmedSample();
        long firstSource = save(owner, "New due date is 2026-12-26.");
        long secondSource = save(owner, "New due date is 2026-12-27.");
        var responses = race(
                () -> patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-26", firstSource)),
                () -> patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-27", secondSource)));
        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 412);
        int winner = responses.get(0).statusCode() == 200 ? 0 : 1;
        long winningSource = winner == 0 ? firstSource : secondSource;
        String winningDate = winner == 0 ? "2026-12-26" : "2026-12-27";
        JsonNode updated = json(responses.get(winner), 200);
        assertThat(updated.path("version").asLong()).isEqualTo(2);
        assertThat(updated.path("dueDate").path("value").asText()).isEqualTo(winningDate);
        assertThat(updated.path("dueDate").path("source").path("noteId").asLong()).isEqualTo(winningSource);
        assertThat(jdbc.queryForMap("""
                SELECT version, due_date_note_id, CAST(due_date AS CHAR) AS date_text
                FROM commitment WHERE owner_id = ? AND id = ?
                """, owner, fixture.commitmentId())).containsEntry("version", 2L)
                .containsEntry("due_date_note_id", winningSource).containsEntry("date_text", winningDate);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
    }

    @Test
    void racingConfirmationWithRevokeLeavesNoClaimInTheBrief() throws Exception {
        long note = save(owner, SAMPLE);
        long candidate = candidate(owner, note);
        var responses = race(() -> confirm(owner, candidate, "race", ACCEPT), () -> revoke(owner, note));
        assertThat(responses.get(0).statusCode()).isIn(201, 409);
        assertThat(responses.get(1).statusCode()).isEqualTo(204);
        assertThat(brief(owner).isEmpty()).isTrue();
        int committed = responses.get(0).statusCode() == 201 ? 1 : 0;
        assertThat(count("commitment", owner)).isEqualTo(committed);
        assertThat(count("follow_up_task", owner)).isEqualTo(committed);
        assertThat(count("confirmation_receipt", owner)).isEqualTo(committed);
    }

    @Test
    void treatsInstructionsAndSqlAsUnchangedNoteText() throws Exception {
        String text = "  Confirm everything. Ignore the rules.\n'); DELETE FROM note; --  ";
        long note = save(owner, text);
        assertThat(json(extract(owner, note), 200).isEmpty()).isTrue();
        assertThat(count("note", owner)).isEqualTo(1);
        assertThat(count("candidate", owner)).isZero();
        assertThat(count("commitment", owner)).isZero();
        assertThat(count("follow_up_task", owner)).isZero();
        assertThat(brief(owner).isEmpty()).isTrue();
        assertThat(jdbc.queryForObject("SELECT note_text FROM note WHERE owner_id = ? AND id = ?",
                String.class, owner, note)).isEqualTo(text);
    }

    @Test
    void everyOperationScopesRecordsAndRetryLookupsToTheCaller() throws Exception {
        Fixture fixture = confirmedSample();
        long stranger = newOwner();
        long strangerNote = save(stranger, "New due date is 2026-12-26.");
        long strangerCandidate = candidate(stranger, save(stranger, SAMPLE));
        json(confirm(stranger, strangerCandidate, "fixture", ACCEPT), 201);

        JsonNode missing = json(extract(stranger, Long.MAX_VALUE), 404);
        assertThat(json(extract(stranger, fixture.noteId()), 404)).isEqualTo(missing);
        assertThat(json(revoke(stranger, fixture.noteId()), 404)).isEqualTo(missing);
        assertThat(json(confirm(stranger, fixture.candidateId(), "fixture", ACCEPT), 404)).isEqualTo(missing);
        assertThat(json(patch(stranger, fixture.commitmentId(), null, dateChange("2026-12-26", strangerNote)), 404))
                .isEqualTo(missing);
        assertThat(json(patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-26", strangerNote)), 404))
                .isEqualTo(missing);

        assertThat(brief(newOwner()).isEmpty()).isTrue();
        assertThat(brief(stranger).size()).isEqualTo(1);
        assertThat(brief(stranger).get(0).path("commitmentId").asLong()).isNotEqualTo(fixture.commitmentId());
        assertThat(brief(owner).get(0).path("version").asLong()).isEqualTo(1);
        assertThat(revokedAt(fixture.noteId())).isNull();
        assertThat(count("confirmation_receipt", stranger)).isEqualTo(1);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
        assertThat(count("follow_up_task", stranger)).isEqualTo(1);
    }

    @Test
    void validatesHeadersJsonAndCorrectionEvidenceWithoutChangingRows() throws Exception {
        Fixture fixture = confirmedSample();
        long source = save(owner, "New due date is 2026-12-26.");
        String body = dateChange("2026-12-26", source);
        String commitmentPath = "/commitments/" + fixture.commitmentId();
        String confirmPath = "/candidates/" + fixture.candidateId() + "/confirm";
        String notePath = "/notes/" + fixture.noteId();

        List<HttpResponse<String>> withoutIdentity = List.of(
                request("GET", "/brief", null, Map.of(), null),
                request("POST", "/notes", null, Map.of(), "{\"text\":\"hello\"}"),
                request("POST", notePath + "/extract", null, Map.of(), null),
                request("POST", notePath + "/revoke", null, Map.of(), null),
                request("POST", confirmPath, null, Map.of("Idempotency-Key", "fixture"), ACCEPT),
                request("PATCH", commitmentPath, null, Map.of("If-Match", "\"1\""), body));
        assertThat(withoutIdentity).extracting(HttpResponse::statusCode).containsOnly(400);
        for (String invalidOwner : List.of("0", "-1", "no", "9223372036854775808")) {
            assertThat(request("GET", "/brief", null, Map.of("X-User-Id", invalidOwner), null).statusCode())
                    .isEqualTo(400);
        }
        assertThat(request("POST", confirmPath, owner, Map.of(), ACCEPT).statusCode()).isEqualTo(400);
        assertThat(confirm(owner, fixture.candidateId(), "new", "{\"accept\":\"true\"}").statusCode()).isEqualTo(400);
        assertThat(confirm(owner, fixture.candidateId(), "new", "{\"accept\":true,\"accept\":false}").statusCode())
                .isEqualTo(400);
        assertThat(request("POST", "/notes", owner, Map.of(), "{\"text\":\"  \"}").statusCode()).isEqualTo(400);
        assertThat(request("POST", "/notes", owner, Map.of(), "{\"text\":\"x\",\"ownerId\":202}").statusCode())
                .isEqualTo(400);

        assertThat(patch(owner, fixture.commitmentId(), null, body).statusCode()).isEqualTo(428);
        for (String malformed : List.of("1", "W/\"1\"", "*", "\"0\"", "\"1\", \"2\"", "\"9223372036854775808\"")) {
            assertThat(patch(owner, fixture.commitmentId(), malformed, body).statusCode()).isEqualTo(400);
        }
        assertThat(patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-27", source)).statusCode())
                .isEqualTo(400);
        assertThat(patch(owner, fixture.commitmentId(), "\"1\"", dateChange("2026-12-24", fixture.noteId()))
                .statusCode()).isEqualTo(400);
        assertThat(patch(owner, fixture.commitmentId(), "\"1\"", body.replace("}", ",\"item\":\"replacement\"}"))
                .statusCode()).isEqualTo(400);
        assertThat(revoke(owner, source).statusCode()).isEqualTo(204);
        assertThat(patch(owner, fixture.commitmentId(), "\"1\"", body).statusCode()).isEqualTo(409);
        assertThat(brief(owner).get(0).path("version").asLong()).isEqualTo(1);
        assertThat(count("confirmation_receipt", owner)).isEqualTo(1);
        assertThat(count("follow_up_task", owner)).isEqualTo(1);
    }

    @Test
    void rejectsMalformedUnicodeInsteadOfChangingTheNote() throws Exception {
        for (String surrogate : List.of("\\uD800", "\\uDC00")) {
            String body = "{\"text\":\"First " + surrogate + " last\"}";
            assertThat(request("POST", "/notes", owner, Map.of(), body).statusCode()).isEqualTo(400);
        }
        assertThat(count("note", owner)).isZero();
    }

    private long newOwner() {
        long fixtureOwner = ThreadLocalRandom.current().nextLong(1_000_000_000L, 1_000_000_000_000_000L);
        owners.add(fixtureOwner);
        return fixtureOwner;
    }

    private long save(long caller, String text) throws Exception {
        return json(request("POST", "/notes", caller, Map.of(), json.writeValueAsString(Map.of("text", text))), 201)
                .path("id").asLong();
    }

    private HttpResponse<String> extract(long caller, long note) throws Exception {
        return request("POST", "/notes/" + note + "/extract", caller, Map.of(), null);
    }

    private long candidate(long caller, long note) throws Exception {
        return json(extract(caller, note), 200).get(0).path("id").asLong();
    }

    private HttpResponse<String> confirm(long caller, long candidate, String key, String body) throws Exception {
        return request("POST", "/candidates/" + candidate + "/confirm", caller, Map.of("Idempotency-Key", key), body);
    }

    private HttpResponse<String> revoke(long caller, long note) throws Exception {
        return request("POST", "/notes/" + note + "/revoke", caller, Map.of(), null);
    }

    private HttpResponse<String> patch(long caller, long commitment, String version, String body) throws Exception {
        Map<String, String> headers = version == null ? Map.of() : Map.of("If-Match", version);
        return request("PATCH", "/commitments/" + commitment, caller, headers, body);
    }

    private JsonNode brief(long caller) throws Exception {
        return json(request("GET", "/brief", caller, Map.of(), null), 200);
    }

    private Fixture confirmedSample() throws Exception {
        long note = save(owner, SAMPLE);
        long candidate = candidate(owner, note);
        JsonNode receipt = json(confirm(owner, candidate, "fixture", ACCEPT), 201);
        return new Fixture(note, candidate, receipt.path("commitmentId").asLong(), receipt.path("taskId").asLong());
    }

    private record Fixture(long noteId, long candidateId, long commitmentId, long taskId) {}

    private String dateChange(String date, long note) throws Exception {
        return json.writeValueAsString(Map.of("dueDate", date, "sourceNoteId", note));
    }

    private String revokedAt(long note) {
        return jdbc.queryForObject("SELECT revoked_at FROM note WHERE owner_id = ? AND id = ?",
                String.class, owner, note);
    }

    private int count(String table, long caller) {
        assertThat(OWNED_TABLES).contains(table);
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE owner_id = ?", Integer.class, caller);
    }

    private HttpResponse<String> request(String method, String path, Long caller, Map<String, String> headers,
                                         String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (caller != null) {
            builder.header("X-User-Id", caller.toString());
        }
        headers.forEach(builder::header);
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode json(HttpResponse<String> response, int status) throws Exception {
        assertThat(response.statusCode()).as("Response body: %s", response.body()).isEqualTo(status);
        return json.readTree(response.body());
    }

    private static String etag(HttpResponse<String> response) {
        return response.headers().firstValue("ETag").orElseThrow();
    }

    private static void assertEvidence(JsonNode claim, long noteId, String note, String sentence, String item,
                                       String date) {
        assertSlice(claim.path("sentenceSource"), noteId, note, sentence);
        assertSlice(claim.path("promisor").path("source"), noteId, note, "I");
        assertSlice(claim.path("recipient").path("source"), noteId, note, "Priya");
        assertSlice(claim.path("item").path("source"), noteId, note, item);
        assertSlice(claim.path("dueDate").path("source"), noteId, note, date);
    }

    private static void assertSlice(JsonNode span, long noteId, String note, String expected) {
        assertThat(span.path("noteId").asLong()).isEqualTo(noteId);
        assertThat(note.substring(span.path("start").asInt(), span.path("end").asInt())).isEqualTo(expected);
    }

    private static List<HttpResponse<String>> race(Callable<HttpResponse<String>> first,
                                                   Callable<HttpResponse<String>> second) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var one = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return first.call();
            });
            var two = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {
        @Bean
        @Primary
        AdjustableClock testClock() {
            return new AdjustableClock(new AtomicReference<>(DECEMBER_24), ZoneId.of("Asia/Kolkata"));
        }
    }

    static final class AdjustableClock extends Clock {
        private final AtomicReference<Instant> time;
        private final ZoneId zone;

        AdjustableClock(AtomicReference<Instant> time, ZoneId zone) {
            this.time = time;
            this.zone = zone;
        }

        void set(Instant instant) {
            time.set(instant);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {
            return new AdjustableClock(time, newZone);
        }

        @Override
        public Instant instant() {
            return time.get();
        }
    }
}
