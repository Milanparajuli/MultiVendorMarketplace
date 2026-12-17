# PgBouncer for marketplace databases (docs/architecture/connection-pooling-context.md). Built from Alpine's package,
# no third-party image. The config is baked in; the auth login's password comes from the environment at start.
FROM alpine:3.22
RUN apk add --no-cache pgbouncer \
    && addgroup -S -g 70 pgbouncer && adduser -S -D -H -u 70 -G pgbouncer pgbouncer \
    && mkdir -p /etc/pgbouncer /var/run/pgbouncer && chown pgbouncer:pgbouncer /etc/pgbouncer /var/run/pgbouncer
COPY --chmod=644 pgbouncer.ini /etc/pgbouncer/pgbouncer.ini
COPY --chmod=755 entrypoint.sh /usr/local/bin/entrypoint.sh
USER pgbouncer
EXPOSE 6432
ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]
