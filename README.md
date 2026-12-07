# Gallery App — Complete Modular VS Code Edition

This archive contains one Maven workspace and one Java entry point for the complete application:

```text
gallery-app/src/main/java/com/hawkins/gallery/GalleryApplication.java
```

Running that class starts one Spring Boot application context containing every Java module: web UI, indexing, persistence, AI enrichment/search, face recognition, review workflow and background schedulers.

## Modules assembled by the main application

- `gallery-domain` — entities, enums and shared events
- `gallery-persistence` — Spring Data JPA repositories
- `gallery-core` — indexing, albums, thumbnails and EXIF handling
- `gallery-ai` — Ollama enrichment, embeddings, search and face integration
- `gallery-review` — NSFW queue, review decisions and quarantine workflow
- `gallery-web` — MVC controllers, Thymeleaf templates, CSS and JavaScript
- `gallery-app` — the only executable module, central configuration and Flyway baseline
- `face-service` — separate Python service started by Docker Compose

`gallery-app/pom.xml` declares all six Java feature modules directly. `GalleryApplication` explicitly scans all `com.hawkins.gallery` components, entities and repositories.

## First-time prerequisites

Install:

- Java 21
- Maven 3.8.7 or later
- VS Code with the recommended extensions when prompted
- PostgreSQL 16 managed by systemd, with the pgvector extension installed
- Docker with Docker Compose (only for the Python face/NSFW service)
- Ollama

Pull the local AI models once:

```bash
ollama pull qwen4:latest
ollama pull mxbai-embed-large
ollama pull minicpm-v4.6
```

Ensure Ollama is running:

```bash
ollama serve
```

## Open and run in VS Code

1. Extract this ZIP into a new directory.
2. In VS Code choose **File → Open Folder** and select the extracted `gallery-work` directory.
3. Allow the Java/Maven extensions to import the multi-module project.
4. Open **Run and Debug**.
5. Select **Run Complete Gallery App**.
6. Press **F5**.

The VS Code profile runs `scripts/start-infrastructure.sh` first. It verifies:

- the systemd-managed PostgreSQL cluster with pgvector is ready on port `5432`
- The Python face/NSFW service on port `8082`

It then launches `com.hawkins.gallery.GalleryApplication`. Flyway creates the complete fresh schema automatically.

## Command-line alternative

From the extracted project root:

```bash
./run-gallery.sh
```

The launcher uses the same local development database credentials as the VS
Code launch profile. Override them when your PostgreSQL role uses a different
password:

```bash
GALLERY_DB_PASSWORD='your-password' ./run-gallery.sh
```

Or start infrastructure and Java separately:

```bash
./scripts/start-infrastructure.sh
mvn -pl gallery-app -am spring-boot:run
```

Build the executable JAR:

```bash
./build.sh
java -jar gallery-app/target/gallery-app-1.0.0-SNAPSHOT.jar
```

By default, `build.sh` deploys `GalleryApp.jar`, all shell scripts, the Docker
Compose file, and the complete face-service build context to
`/home/jonathan/Gallery`. Set `DEST_DIR` to deploy elsewhere.
During deployment, `build.sh` creates
`$GALLERY_DATA_ROOT/gallery/ai-settings.properties` (default:
`~/Gallery-App/data/gallery/ai-settings.properties`) from
`config/default-ai-settings.properties` only when no settings file exists.
Existing settings are preserved across deployments.

## Application addresses

- Gallery: `http://localhost:8080/`
- Review workspace: `http://localhost:8080/review`
- Health: `http://localhost:8080/actuator/health`
- Face-service health: `http://localhost:8082/health`

## Fresh database warning

Flyway migrations are stored in:

```text
gallery-app/src/main/resources/db/migration/
```

PostgreSQL is not run by Docker. Create the local database and enable pgvector as a PostgreSQL administrator before the first application start:

```bash
sudo systemctl start postgresql
sudo -u postgres createdb gallery_ai
sudo -u postgres psql -d gallery_ai -c 'CREATE EXTENSION IF NOT EXISTS vector'
```

Do not recreate an existing database: Flyway applies outstanding migrations when the application starts.

## Configuration

Defaults are in `gallery-app/src/main/resources/application.yml`. They can be overridden without editing source code:

- `GALLERY_DB_URL`
- `GALLERY_DB_USERNAME`
- `GALLERY_DB_PASSWORD`
- `GALLERY_IMPORT_ROOT` (defaults to the current user's home directory)
- `GALLERY_MOUNT_ROOT` (defaults to `/mnt`, allowing mounted folders such as `/mnt/backup`)
- `FACE_SERVICE_URL`
- `OLLAMA_BASE_URL`

The included VS Code launch profile supplies the development defaults.

### AI response and known-person timings

To measure DeepFace response handling and known-person summaries, enable these
loggers in `gallery-app/src/main/resources/application.yml`:

```yaml
logging:
  level:
    com.hawkins.gallery.service.DeepFaceClient: DEBUG
    com.hawkins.gallery.service.KnownFaceService: DEBUG
```

`DeepFace timing` reports `request_ms` (upload, remote inference and response-body
read), `parse_ms` (JSON binding and crop decoding), `total_ms`, face count and
outcome. `Known-person timing` reports `query_ms` (repository call including
projection materialisation), `mapping_ms` (conversion to UI summaries),
`total_ms`, person count and outcome. Transaction setup/commit outside the
summary method is excluded. Durations use a monotonic clock and fractional
milliseconds; a stage that was never reached is logged as `null`.

Compare repeated runs with the same images and database contents after warm-up;
separate successful and failed calls. These logs measure the current code, not
an automatic before/after comparison. Remote model latency and database caches
can dominate total time, so use the stage timings when evaluating parsing or
projection changes. Disable these DEBUG loggers when finished measuring.

Face-service container logs also report `Face profile` entries with
`uploadSaveMs`, `decodeMs`, `queueWaitMs`, `inferenceMs`, `responseMs` and
`totalMs`. `uploadSaveMs` covers reading the already-parsed upload and saving it
to a temporary file, not the entire network upload. `inferenceMs` includes
thread-pool dispatch and model execution, but excludes semaphore waiting.
`responseMs` includes worker dispatch, crop encoding, embedding normalisation
and JSON serialisation. `totalMs` ends after temporary-file cleanup and excludes
network response transmission. Failed and no-face requests are logged too;
stages not reached are omitted.

NSFW profiles now report `queueWaitMs` separately from `inferenceMs` as well.
The existing NSFW `uploadReadMs` and `tempfileWriteMs` fields remain aliases for
the same combined read/write measurement; do not add them together.

After rebuilding/restarting the face service, inspect these profiles with
`docker compose logs -f face-service`. Compare the same images after warm-up;
no detector, input-resolution or concurrency settings were changed.

Run the dependency-light pipeline checks (requires NumPy) with:
`python3 -m unittest discover -s face-service/tests -v`.
These checks cover queue ownership and response construction with model/codec
stubs; real model output equivalence requires the container and GPU runtime.

### Benchmark inference concurrency

Production Compose configuration uses `MAX_CONCURRENT_INFERENCE=2`. The
115-image mixed face/NSFW benchmark achieved 13.21 requests/s versus 7.71 at
concurrency 1, with zero failures and matching face counts across both trials.

Use a fixed directory of representative JPEG/PNG/WebP images, including images
with small faces, several faces, and no faces. Pause gallery enrichment and other
GPU workloads before running. The runner creates one temporary GPU container at
a time using the deployed face-service image and its mounted model cache. It
leaves the existing service running, so its resident GPU memory is part of the
baseline; avoid sending it requests during the experiment.

```bash
python3 scripts/benchmark-face-service.py /path/to/sample-images \
  --mixed --clients 6 --repeats 3 --trials 2 \
  --output /tmp/gallery-inference-benchmark
```

The output directory must not already exist. Docker access, the NVIDIA container
runtime and Python 3 are required. Host `nvidia-smi` supplies optional GPU memory
and utilisation samples; absent samples appear as an empty GPU report.

Each trial warms every image sequentially, then sends the same workload at
inference concurrency 1 and 2. Trial order alternates (1/2, then 2/1). `--mixed`
includes NSFW requests; omit it to measure face detection alone. The client
count limits outstanding requests, independently of the inference-slot count.
Temporary containers use random localhost ports and are removed on normal exit
or handled errors. An abrupt process kill may leave a `gallery-benchmark-*`
container to remove manually.

Results include an image/hash manifest, per-request latency and failures,
successful requests/second, median/p95/max latency, server queue/inference
statistics, raw container logs and GPU samples. GPU usage is device-wide, not
attributed solely to the benchmark. Client latency starts after reading and
constructing the upload; wall-clock throughput includes that preparation.
Compare repeated trials, error rates and face counts before changing the
production concurrency. Faster results with missing faces or errors should not
be treated as a win. This benchmark does not modify production settings.

### JVM diagnostics and application metrics

See [the observability guide](docs/observability.md) for authenticated Actuator and
Prometheus endpoints, indexing and AI queue metrics, optional Hibernate statistics,
JFR/Mission Control, VisualVM attachment, and async-profiler flame graphs.
