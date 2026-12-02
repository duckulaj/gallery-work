# Metrics and JVM profiling

## Application metrics

Start Gallery normally. Actuator supplies HTTP, JVM, process, GC, cache and
HikariCP connection pool metrics. Prometheus export is included in the executable.
The `/actuator/metrics` endpoint requires the configured Gallery administrator
credentials via HTTP Basic; the browser application continues to use form login.
Health and `/actuator/prometheus` allow unauthenticated access. The server binds
to all interfaces by default; set `GALLERY_BIND_ADDRESS=127.0.0.1` for local-only access.

```bash
# curl prompts for the administrator password
curl --user "${GALLERY_ADMIN_USERNAME:-gallery}" http://127.0.0.1:8080/actuator/metrics
curl http://127.0.0.1:8080/actuator/prometheus
```

Useful metric names in `/actuator/metrics`:

| Metric | Meaning |
| --- | --- |
| `http.server.requests` | Request count and duration by route/status |
| `jvm.memory.used`, `jvm.gc.pause`, `process.cpu.usage` | JVM/process resource use |
| `hikaricp.connections.active`, `hikaricp.connections.pending` | Database pool demand |
| `gallery.indexing.duration` | Completed directory indexing calls, tagged success/partial/error |
| `gallery.indexing.assets` | Indexed/skipped/failed totals returned by directory indexing |
| `gallery.ai.inflight` | Submitted work, tagged enrichment/face/nsfw |
| `gallery.ai.queued` | Work waiting inside each local executor |

In-flight counts include executor waiting tasks. Neither gauge counts persisted
work awaiting dispatch in the database. Index counters exclude uploads and AI
re-index requests, and cannot count partial results from calls that throw.
Timers appear after the first call. Metrics reset when the process restarts;
a Prometheus server is needed for durable time-series history. Configure its
scrape target as the application's reachable address and path `/actuator/prometheus`.
No scrape credentials are required.

For Hibernate session, query and transaction metrics, restart with
`GALLERY_HIBERNATE_STATISTICS=true`. Statistics have collection overhead, so they
are opt-in. These describe Hibernate transactions, not every Spring transaction
boundary. Inspect `/actuator/metrics` for the available `hibernate.*` names.
See the [Spring Boot metrics reference](https://docs.spring.io/spring-boot/reference/actuator/metrics.html).

## JDK Flight Recorder and Mission Control

JFR is built into the project's JDK 25. Run tools as the same OS user as Gallery.
Use `jcmd -l` to find the application PID (when launching through Maven, select
the application JVM rather than Maven). Replace `12345` below with that PID.

```bash
mkdir -p /tmp/gallery-profiles
jcmd 12345 JFR.start name=gallery settings=profile duration=60s filename=/tmp/gallery-profiles/gallery.jfr
jcmd 12345 JFR.check
```

Open the finished file in [JDK Mission Control](https://github.com/openjdk/jmc)
to investigate allocation, GC, threads, locks and CPU samples. For continuous
recording, use bounded retention and dump a snapshot when the issue occurs:

```bash
jcmd 12345 JFR.start name=gallery-continuous settings=default maxage=30m maxsize=256m
jcmd 12345 JFR.dump name=gallery-continuous filename=/tmp/gallery-profiles/snapshot.jfr
jcmd 12345 JFR.stop name=gallery-continuous
```

To capture startup, supply `-XX:StartFlightRecording=name=gallery,settings=default,maxsize=256m,dumponexit=true,filename=/tmp/gallery-profiles/startup.jfr`
as a JVM argument in your IDE or `java` command. For the packaged launcher use
`JAVA_OPTS`; for Maven use `-Dspring-boot.run.jvmArguments='...'`.
See the [jcmd reference](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jcmd.html).

## VisualVM

Install the standalone [VisualVM distribution](https://visualvm.github.io/download).
Launch it as the same user on the same host as Gallery, then open the application
under **Local**. Use Monitor for heap/classes/GC, Threads for activity and thread
dumps, and Sampler for interactive investigation. No remote JMX port is needed.
If running Gallery inside WSL or a container, run the tools in that environment
or export a JFR recording for analysis on the desktop.

## async-profiler

Download [async-profiler](https://github.com/async-profiler/async-profiler) for the
host architecture and put its `bin/asprof` on PATH. With Gallery running:

```bash
mkdir -p /tmp/gallery-profiles
asprof -e cpu -d 30 -f /tmp/gallery-profiles/cpu.html 12345
asprof -e alloc -d 30 -f /tmp/gallery-profiles/alloc.html 12345
```

Open the HTML flame graphs in a browser. Profile the same representative workload
separately for CPU and allocations. If Linux perf permissions block CPU sampling,
use `-e wall` for elapsed-time stacks (which include waiting), or arrange appropriate
host perf permissions. GUI tools and native profiler binaries are external tools,
not application dependencies. Recordings and heap dumps can contain application
data; store them outside the repository.
