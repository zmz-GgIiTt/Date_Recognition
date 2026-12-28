import os
from pathlib import Path
import unittest

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

from date_recognition.ocr import OCR, read_photo
from date_recognition.recognize import Field, parse_line, recognize, select_fields
from date_recognition.rules import verify


class FieldTests(unittest.TestCase):
    def test_strict_reading(self):
        self.assertEqual(parse_line(" pd ： 2026 1221 "), ("PD", "20261221"))
        self.assertEqual(parse_line("BB:20270229"), ("BB", "20270229"))
        for bad in ("PD:2O261221", "BB:2026122", "BD:20260101", "BB20260101",
                    "BB:202701240", "20270124", "lot PD:20261221"):
            self.assertIsNone(parse_line(bad))

    def test_no_cross_bottle_pairing(self):
        box = np.float32([[0, 0], [200, 0], [200, 30], [0, 30]])
        pd = Field("PD", "20261221", "PD:20261221", 1, box)
        bb = Field("BB", "20270123", "BB:20270123", 1, box + [0, 35])
        self.assertEqual(select_fields([pd, bb])[1], "STABLE")
        self.assertEqual(select_fields([pd, pd, bb])[1], "AMBIGUOUS")
        bb.corners += [0, 200]
        self.assertEqual(select_fields([pd, bb])[1], "AMBIGUOUS")


class InferenceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.engine = OCR()

    def check_pair(self, image, pd, bb):
        fields, state = recognize(self.engine, image)
        self.assertEqual(state, "STABLE")
        self.assertEqual((fields["PD"].digits, fields["BB"].digits), (pd, bb))

    @unittest.skipUnless(os.environ.get("CAP_SAMPLE"), "set CAP_SAMPLE to the original reference photo")
    def test_original_and_quarter_turns(self):
        image = read_photo(os.environ["CAP_SAMPLE"])
        for n in range(4):
            with self.subTest(quarter_turns=n):
                self.check_pair(np.ascontiguousarray(np.rot90(image, n)), "20261221", "20270124")
        jpeg = cv2.imencode(".jpg", image, [cv2.IMWRITE_JPEG_QUALITY, 75])[1]
        self.check_pair(cv2.imdecode(jpeg, cv2.IMREAD_COLOR), "20261221", "20270124")
        degraded = cv2.GaussianBlur(image, (39, 39), 7)
        self.assertNotEqual(recognize(self.engine, degraded)[1], "STABLE")
        # Coordinates only apply to this 1073 x 805 negative test fixture.
        if image.shape[:2] == (805, 1073):
            image[:, 665:700] = 205
            fields, state = recognize(self.engine, image)
            self.assertEqual(state, "MISSING_FIELD")
            self.assertEqual(set(fields), {"PD"})

    def test_blank(self):
        self.assertEqual(recognize(self.engine, np.zeros((450, 600, 3), np.uint8)),
                         ({}, "MISSING_FIELD"))

    @unittest.skipUnless(Path("C:/Windows/Fonts/arial.ttf").exists(), "requires Windows Arial")
    def test_rendered_dates(self):
        font = ImageFont.truetype("C:/Windows/Fonts/arial.ttf", 45)
        for pd, bb, days, status in (
            ("20270118", "20270215", 30, "PASS"),
            ("20280201", "20280229", 30, "PASS"),
            ("20261221", "20270123", 35, "PASS"),
            ("20270101", "20270203", 35, "PASS"),
            ("20271130", "20271228", 30, "PASS"),
            ("20261221", "20261220", 30, "FAIL"),
            ("20270201", "20270229", 30, "FAIL"),
        ):
            with self.subTest(pd=pd, bb=bb):
                im = Image.new("RGB", (900, 640), (100, 112, 121))
                draw = ImageDraw.Draw(im)
                draw.ellipse([160, 65, 660, 565], fill=(224, 224, 224))
                for y, raw in [(245, "PD:" + pd), (305, "BB:" + bb)]:
                    draw.text((255, y), raw, fill=(80, 80, 80), font=font)
                self.check_pair(cv2.cvtColor(np.asarray(im), cv2.COLOR_RGB2BGR), pd, bb)
                self.assertEqual(verify(pd, bb, days=days)["status"], status)
