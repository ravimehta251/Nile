# NILE commitment service

A Spring Boot HTTP service that turns immutable meeting notes into confirmed commitments with source spans and open follow-up tasks.

## Run locally

Use Java 21, Maven, and MySQL 8. From the repository root, connect to MySQL with `mysql -u root -p` and run the following once. Replace the example passwords if needed, and use the same values in `.env`.

```sql
CREATE DATABASE IF NOT EXISTS nile CHARACTER SET utf8mb4;
CREATE DATABASE IF NOT EXISTS nile_test CHARACTER SET utf8mb4;
CREATE USER IF NOT EXISTS 'nile_app'@'localhost' IDENTIFIED BY 'local-app-password';
CREATE USER IF NOT EXISTS 'nile_test'@'localhost' IDENTIFIED BY 'local-test-password';
GRANT ALL PRIVILEGES ON nile.* TO 'nile_app'@'localhost';
GRANT ALL PRIVILEGES ON `nile\_test`.* TO 'nile_test'@'localhost';
```

Keep the backslash in the test grant so the underscore is literal. The integration suite checks that its database connection uses the local `nile_test` schema and that its account is scoped to that schema.

Create a `.env` file in the repository root, or update your existing local settings. Spring reads it as Java properties and environment variables can override its values.

```properties
DB_URL=jdbc:mysql://localhost:3306/nile
DB_USERNAME=nile_app
DB_PASSWORD=local-app-password
TEST_DB_URL=jdbc:mysql://localhost:3306/nile_test
TEST_DB_USERNAME=nile_test
TEST_DB_PASSWORD=local-test-password
APP_ZONE=UTC
```

```sh
mvn verify
mvn spring-boot:run
```

Flyway creates the tables on startup. The server listens on port 8080 by default. To run only the parser tests without MySQL, use `mvn "-Dtest=PromiseParserTest" test`.

## HTTP API

After starting the service, open [Swagger UI](http://localhost:8080/swagger-ui/index.html) to try the endpoints.

Send a positive `X-User-Id` on each request. This header simulates caller identity for the exercise. JSON requests use `Content-Type: application/json`.

| Request | Input and result |
| --- | --- |
| `POST /notes` | Send `{"text":"..."}`. Returns `201` and the note ID. |
| `POST /notes/{id}/extract` | Returns `200` and the candidates with their source spans. A note with no matches returns an empty array. |
| `POST /candidates/{id}/confirm` | Send `{"accept":true}` with an `Idempotency-Key`. Returns `201`, the commitment and task IDs, and an ETag. A matching retry returns the original response. A different request using the same key returns `409`. |
| `PATCH /commitments/{id}` | Send `{"dueDate":"2026-12-27","sourceNoteId":42}` with the current version as a quoted `If-Match` value, such as `"1"`. The newer note must say `New due date is 2026-12-27.` with the requested date. Returns `200` and a new ETag, or `412` for a stale version. |
| `GET /brief` | Returns `200` and today's confirmed commitments with an open follow-up and live evidence for every field. The response includes each commitment's version. |
| `POST /notes/{id}/revoke` | Returns `204`, including on a repeat. Dependent claims disappear from the next brief. |

Owner-scoped resources belonging to another caller return `404`. Spans are zero-based and end-exclusive, measured in UTF-16 code units. The parser recognizes `I promised <recipient> <item> by <date>.` with a one-word recipient, an ISO date or English day and month, and an optional year for English dates. The note's creation year in `APP_ZONE` supplies a missing year.

## Try it in PowerShell

Run this against the local server with `APP_ZONE=UTC` as configured above. The pricing sentence produces no candidate.

```powershell
$base = 'http://localhost:8080'
$headers = @{ 'X-User-Id' = '101' }
$today = [DateTime]::UtcNow.ToString('yyyy-MM-dd')
$body = @{ text = "I promised Priya the roadmap by $today. We may discuss pricing next week." } | ConvertTo-Json
$note = Invoke-RestMethod "$base/notes" -Method Post -Headers $headers -ContentType 'application/json' -Body $body
$candidate = (Invoke-RestMethod "$base/notes/$($note.id)/extract" -Method Post -Headers $headers) | Select-Object -First 1
$confirmHeaders = $headers + @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
Invoke-RestMethod "$base/candidates/$($candidate.id)/confirm" -Method Post -Headers $confirmHeaders -ContentType 'application/json' -Body '{"accept":true}'
Invoke-RestMethod "$base/brief" -Headers $headers
Invoke-RestMethod "$base/notes/$($note.id)/revoke" -Method Post -Headers $headers
Invoke-RestMethod "$base/brief" -Headers $headers
```
