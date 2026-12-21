# Observability

Add `sp-core-observability` and the application is observable without a line of configuration: metrics, traces and structured logs.

## What the application gets

- **The service port.** `8081` serves only `/actuator/health` (with the probes `liveness` and `readiness`) and `/actuator/prometheus`, without authentication; the
  main port serves none of them and no other endpoint exists. Override `management.server.port` and `management.endpoints.web.exposure.include` as usual.
- **GraphQL metrics.** The timer `graphql.request` (with a histogram) is tagged `operation`, `type` and `outcome`. The first 200 operation names
  (`sp-core.observability.max-operation-names`) become a tag; later and anonymous operations are `other`, so a client cannot make the number of series grow.
  The counter `graphql.errors{operation,code}` counts the errors a mutation returned as a member of its result union.
- **Database metrics.** Statistics of Hibernate, the pool of Hikari and the scheduler of db-scheduler are meters of the same registry.
  A query slower than 200 ms (`hibernate.log_slow_query`) is logged by `org.hibernate.SQL_SLOW` with its text and without the values of its parameters.
- **Traces.** The `traceparent` of a caller continues in the spans and in every log record of the request, also while nothing is exported. Spans leave
  the application only when `management.opentelemetry.tracing.export.otlp.endpoint` is set; OTLP export of metrics is off (Prometheus pulls).
- **Logs.** JSON in the ECS format with `trace.id`, `span.id` and `request.id` (the header `X-Request-Id` of the caller or a new id, also in the response)
  for non-interactive runs (containers). The `dev` and `local` profiles, IDE runs (`spring.output.ansi.enabled=always`) and interactive TTYs keep plain text.

Nothing secret is in them: not the variables of a request, not tokens or the header `Authorization`, not the parameters of SQL.

## The defaults

The module sets these properties with the lowest priority, so anything the application writes wins:

```kotlin
// include: sp-core-observability/src/main/kotlin/ru/spliterash/core/observability/ObservabilityDefaults.kt#defaults
        val DEFAULTS: Map<String, Any> = mapOf(
            // The probes and the metrics only on the service port, without authentication; every other endpoint is off until the application turns it on.
            "management.server.port" to 8081,
            "management.endpoints.web.exposure.include" to "health,prometheus",
            "management.endpoint.health.probes.enabled" to true,
            // Prometheus pulls (vmagent); nothing is pushed to an OTLP collector unless the application gives its address.
            "management.otlp.metrics.export.enabled" to false,
            "management.metrics.distribution.percentiles-histogram.graphql.request" to true,
            // The statistics of Hibernate become metrics; a query slower than the threshold is logged by Hibernate, without the values of the parameters.
            "spring.jpa.properties.hibernate.generate_statistics" to true,
            "spring.jpa.properties.hibernate.log_slow_query" to 200,
            // The ECS format of Boot writes the MDC keys of the tracer as they are; the standard names are trace.id and span.id.
            "logging.structured.json.rename.traceId" to "trace.id",
            "logging.structured.json.rename.spanId" to "span.id",
            // Envers prints one INFO line per audited entity at startup.
            "logging.level.org.hibernate.envers.configuration.internal.metadata.AuditMetadataGenerator" to "WARN",
        )
```

## Testing it

```kotlin
// include: sp-core-example/src/test/kotlin/ru/spliterash/core/example/observability/ObservabilityTest.kt#service-port
    @Test
    fun `the metrics are on the service port, nothing else of actuator is, and the main port has none`() {
        val metrics = get(service("/actuator/prometheus"))
        assertThat(metrics.statusCode()).isEqualTo(200)
        assertThat(metrics.body()).contains("# HELP", "jvm_memory_used_bytes")
        assertThat(get(main("/actuator/prometheus")).statusCode()).isEqualTo(404)
        assertThat(get(service("/actuator/env")).statusCode()).isEqualTo(404)
        assertThat(get(service("/actuator/health/liveness")).statusCode()).isEqualTo(200)
        assertThat(get(service("/actuator/health/readiness")).statusCode()).isEqualTo(200)
    }
```

In a test the service port is `management.server.port=0`; the port of the context is `local.management.port`.
