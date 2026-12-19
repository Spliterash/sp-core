# pg-schema-diff built from the source of a pinned release; the version is a build argument so that bumps are one-line changes.
FROM golang:1.25-alpine AS build
ARG PG_SCHEMA_DIFF_VERSION=v1.0.10
RUN CGO_ENABLED=0 GOBIN=/out go install github.com/stripe/pg-schema-diff/cmd/pg-schema-diff@${PG_SCHEMA_DIFF_VERSION}

FROM alpine:3.22
COPY --from=build /out/pg-schema-diff /usr/local/bin/pg-schema-diff
ENTRYPOINT ["pg-schema-diff"]
