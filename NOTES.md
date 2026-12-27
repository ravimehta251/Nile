# Notes

- I chose per-owner row locks to give writes for the same caller a consistent order.
- Confirmation saves one commitment, one follow-up task, and the retry receipt in a single transaction.
- Database uniqueness constrains both the commitment and task relationships.
- Evidence uses exact UTF-16 slices of the stored note text.
- A correction supplies the current due date while the original note still supports the promise.
- Revoking the current date evidence leaves the due date unknown and hides the commitment from the brief.
- I would revisit the lock granularity if a single caller needed higher write throughput.
- `X-User-Id` simulates identity for the local exercise.
- Extraction uses narrow English rules and runs offline.
- The integration tests use synthetic notes and an adjustable clock with a separate MySQL schema.
- [Swagger UI](http://localhost:8080/swagger-ui/index.html) is available for manual API testing once the service is running.
- The optional changes feed is omitted.
