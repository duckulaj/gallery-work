import importlib.util
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('benchmark', Path(__file__).parents[1] / 'benchmark-face-service.py')
benchmark = importlib.util.module_from_spec(spec)
spec.loader.exec_module(benchmark)


class RequestTest(unittest.TestCase):
    def test_multipart_response_and_failure_accounting(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'image.jpg'
            path.write_bytes(b'image-bytes')
            with patch.object(benchmark.urllib.request, 'urlopen', return_value=io.BytesIO(b'{"faces":[{}]}')) as opened:
                result = benchmark.request('http://localhost', path, 'measured-0-0.jpg', '/detect')
                self.assertTrue(result['ok'])
                self.assertEqual(1, result['faces'])
                req = opened.call_args.args[0]
                self.assertEqual('http://localhost/detect', req.full_url)
                self.assertIn(b'filename="measured-0-0.jpg"', req.data)
                self.assertIn(b'image-bytes', req.data)
            with patch.object(benchmark.urllib.request, 'urlopen', side_effect=TimeoutError('timed out')):
                result = benchmark.request('http://localhost', path, 'measured-0-0.jpg', '/detect')
                self.assertFalse(result['ok'])
                self.assertIn('timed out', result['error'])
                self.assertGreaterEqual(result['duration_ms'], 0)
