#!/usr/bin/env python3
"""Compare isolated face-service containers at inference concurrency 1 and 2."""
import argparse
import ast
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import math
from pathlib import Path
import statistics
import subprocess
import threading
import time
import urllib.error
import urllib.request
import uuid


def docker(*args):
    return subprocess.check_output(['docker', *args], text=True).strip()


def summary(values):
    values = sorted(values)
    if not values:
        return None
    return dict(count=len(values), mean=statistics.mean(values),
                median=statistics.median(values), p95=values[math.ceil(.95 * len(values)) - 1],
                maximum=max(values))


def request(url, path, name, endpoint):
    boundary = 'gallery-benchmark-' + uuid.uuid4().hex
    payload = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; '
               f'filename="{name}"\r\nContent-Type: application/octet-stream\r\n\r\n').encode()
    payload += path.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
    started = time.perf_counter()
    result = dict(name=name, endpoint=endpoint)
    try:
        req = urllib.request.Request(url + endpoint, data=payload,
                                     headers={'Content-Type': f'multipart/form-data; boundary={boundary}'})
        with urllib.request.urlopen(req, timeout=180) as response:
            data = json.load(response)
        result.update(ok=True, faces=len(data.get('faces', [])))
    except Exception as exc:
        result.update(ok=False, error=str(exc))
    result['duration_ms'] = (time.perf_counter() - started) * 1000
    return result


def sample_gpu(stop, samples):
    while not stop.is_set():
        try:
            output = subprocess.check_output(
                ['nvidia-smi', '--query-gpu=index,memory.used,utilization.gpu',
                 '--format=csv,noheader,nounits'], text=True, timeout=5)
            for line in output.splitlines():
                index, memory, utilization = [int(v.strip()) for v in line.split(',')]
                samples.append(dict(gpu=index, memory_mib=memory, utilization_percent=utilization))
        except (OSError, ValueError, subprocess.SubprocessError):
            pass
        stop.wait(.5)


def trial(args, image, files, slots, iteration):
    name = 'gallery-benchmark-' + uuid.uuid4().hex[:12]
    output = args.output / f'concurrency-{slots}-trial-{iteration}'
    output.mkdir(parents=True)
    stop = threading.Event()
    samples = []
    sampler = None
    created = False
    try:
        docker('run', '-d', '--name', name, '--gpus', 'all',
               '-p', '127.0.0.1::8082', '--volumes-from', args.container,
               '-e', 'AI_REQUIRE_GPU=true', '-e', 'DEEPFACE_MODEL=ArcFace',
               '-e', 'DEEPFACE_DETECTOR=retinaface',
               '-e', f'MAX_CONCURRENT_INFERENCE={slots}', image)
        created = True
        port = docker('port', name, '8082/tcp').split(':')[-1]
        url = 'http://127.0.0.1:' + port
        deadline = time.monotonic() + 180
        while True:
            try:
                with urllib.request.urlopen(url + '/health', timeout=5) as response:
                    if json.load(response).get('ready'):
                        break
            except (OSError, ValueError):
                pass
            if time.monotonic() >= deadline:
                raise RuntimeError('Benchmark container did not become ready')
            time.sleep(1)

        # Warm every input shape sequentially before measurement.
        endpoints = ['/detect', '/nsfw/detect'] if args.mixed else ['/detect']
        for i, path in enumerate(files):
            for endpoint in endpoints:
                result = request(url, path, f'warm-{i}{path.suffix}', endpoint)
                if not result['ok']:
                    raise RuntimeError(f'Warm-up failed: {result}')
        jobs = [(url, path, f'measured-{r}-{i}{path.suffix}', endpoint)
                for r in range(args.repeats) for i, path in enumerate(files) for endpoint in endpoints]
        sampler = threading.Thread(target=sample_gpu, args=(stop, samples), daemon=True)
        sampler.start()
        started = time.perf_counter()
        with ThreadPoolExecutor(max_workers=args.clients) as pool:
            results = list(pool.map(lambda job: request(*job), jobs))
        elapsed = time.perf_counter() - started
        stop.set()
        sampler.join(timeout=6)
        logs = docker('logs', name)
        profiles = []
        for line in logs.splitlines():
            if 'profile measured-' in line and '{' in line:
                try:
                    profiles.append(dict(endpoint='/detect' if 'Face profile' in line else '/nsfw/detect',
                                         stages=ast.literal_eval(line[line.index('{'):])) )
                except (ValueError, SyntaxError):
                    pass
        report = dict(concurrency=slots, trial=iteration, elapsed_seconds=elapsed,
                      successful_requests_per_second=sum(r['ok'] for r in results) / elapsed,
                      failures=sum(not r['ok'] for r in results),
                      endpoints={endpoint: summary([r['duration_ms'] for r in results
                                                   if r['ok'] and r['endpoint'] == endpoint])
                                 for endpoint in endpoints},
                      stages={endpoint: {key: summary([p['stages'][key] for p in profiles
                                                     if p['endpoint'] == endpoint and key in p['stages']])
                                         for key in ['queueWaitMs', 'inferenceMs', 'totalMs']}
                              for endpoint in endpoints},
                      gpu_peak_memory_mib={str(index): max(s['memory_mib'] for s in samples if s['gpu'] == index)
                                           for index in {s['gpu'] for s in samples}},
                      requests=results, gpu_samples=samples)
        (output / 'results.json').write_text(json.dumps(report, indent=2) + '\n')
        return report
    finally:
        stop.set()
        if sampler:
            sampler.join(timeout=6)
        if created:
            try:
                (output / 'container.log').write_text(docker('logs', name))
            finally:
                docker('rm', '-f', name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('images', type=Path, help='Directory containing a fixed JPEG/PNG/WebP sample')
    parser.add_argument('--container', default='gallery-face-service', help='Source of image and model-cache mounts')
    parser.add_argument('--clients', type=int, default=6)
    parser.add_argument('--repeats', type=int, default=3)
    parser.add_argument('--trials', type=int, default=2, help='Alternate order across trials to reduce ordering bias')
    parser.add_argument('--mixed', action='store_true', help='Submit face and NSFW requests to the shared queue')
    parser.add_argument('--output', type=Path, required=True, help='New results directory')
    args = parser.parse_args()
    if min(args.clients, args.repeats, args.trials) < 1:
        parser.error('clients, repeats and trials must be positive')
    files = sorted(p for p in args.images.rglob('*') if p.is_file() and p.suffix.lower() in {'.jpg', '.jpeg', '.png', '.webp'})
    if not files:
        parser.error('No supported images found')
    args.output.mkdir(parents=True, exist_ok=False)
    image = docker('inspect', args.container, '--format', '{{.Image}}')
    manifest = dict(image=image, clients=args.clients, repeats=args.repeats, mixed=args.mixed,
                    files=[dict(path=str(p), sha256=hashlib.sha256(p.read_bytes()).hexdigest()) for p in files])
    (args.output / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    reports = []
    for iteration in range(1, args.trials + 1):
        for slots in ([1, 2] if iteration % 2 else [2, 1]):
            result = trial(args, image, files, slots, iteration)
            reports.append(result)
            print(f"Trial {iteration}, concurrency {slots}: "
                  f"{result['successful_requests_per_second']:.2f} requests/s; "
                  f"{result['failures']} failures; latency={result['endpoints']}", flush=True)
    (args.output / 'summary.json').write_text(json.dumps(reports, indent=2) + '\n')


if __name__ == '__main__':
    main()
