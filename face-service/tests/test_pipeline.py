"""Dependency-light checks for pipeline helpers; run with unittest discover.

Extract helpers without importing the GPU/web stack. Model accuracy still needs
an integration run in the face-service container.
"""
import ast
import asyncio
import base64
from contextlib import contextmanager
import json
from pathlib import Path
import time
import unittest
from types import SimpleNamespace

import numpy as np

SOURCE = Path(__file__).parents[1] / "main.py"


async def dispatch(function, *args):
    return function(*args)


def helpers():
    names = {"_timed_stage", "_run_inference", "_prepare_face_response"}
    tree = ast.parse(SOURCE.read_text())
    tree.body = [node for node in tree.body if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))
                 and node.name in names]
    env = dict(contextmanager=contextmanager, time=time, run_in_threadpool=dispatch,
               _inference_slots=asyncio.Semaphore(1), np=np, base64=base64,
               MIN_CONFIDENCE=0.5, MIN_FACE_SIZE=20, FACE_CROP_PADDING=0.1,
               JPEG_QUALITY=85, JSONResponse=lambda content: json.dumps(content),
               cv2=SimpleNamespace(IMWRITE_JPEG_QUALITY=1,
                   imencode=lambda *args: (True, np.array([1, 2, 3], dtype=np.uint8))))
    exec(compile(tree, str(SOURCE), "exec"), env)
    return env


class PipelineTest(unittest.IsolatedAsyncioTestCase):
    async def test_queue_time_is_separate_and_failure_releases_slot(self):
        env = helpers()
        slots = env['_inference_slots']
        await slots.acquire()
        profile = {}
        task = asyncio.create_task(env['_run_inference'](profile, lambda: 42))
        await asyncio.sleep(0.02)
        self.assertFalse(task.done())
        slots.release()
        self.assertEqual(42, await task)
        self.assertGreaterEqual(profile['queueWaitMs'], 15)
        self.assertGreaterEqual(profile['inferenceMs'], 0)

        def fail():
            raise RuntimeError('model failure')
        failed = {}
        with self.assertRaises(RuntimeError):
            await env['_run_inference'](failed, fail)
        self.assertIn('inferenceMs', failed)
        self.assertFalse(slots.locked())

    async def test_cancelled_waiter_does_not_release_another_requests_slot(self):
        env = helpers()
        slots = env['_inference_slots']
        await slots.acquire()
        profile = {}
        task = asyncio.create_task(env['_run_inference'](profile, lambda: 42))
        await asyncio.sleep(0)
        task.cancel()
        with self.assertRaises(asyncio.CancelledError):
            await task
        self.assertTrue(slots.locked())
        self.assertIn('queueWaitMs', profile)
        self.assertNotIn('inferenceMs', profile)
        slots.release()

    def test_face_response_preserves_filtering_normalisation_and_wire_shape(self):
        env = helpers()
        face = dict(face_confidence=0.9, facial_area=dict(x=10, y=10, w=30, h=30),
                    embedding=[3.0, 4.0])
        results = [face, dict(face, face_confidence=0.1),
                   dict(face, embedding=[0, 0]),
                   dict(face, facial_area=dict(x=500, y=500, w=30, h=30))]
        response = json.loads(env['_prepare_face_response'](np.zeros((100, 100, 3)), results))
        self.assertEqual(1, len(response['faces']))
        actual = response['faces'][0]
        self.assertEqual(face['facial_area'], actual['bbox'])
        self.assertEqual(0.9, actual['confidence'])
        np.testing.assert_allclose([0.6, 0.8], actual['embedding'])
        self.assertEqual(b'\x01\x02\x03', base64.b64decode(actual['crop_b64']))
        self.assertEqual({'faces': []}, json.loads(env['_prepare_face_response'](
            np.zeros((100, 100, 3)), [])))
