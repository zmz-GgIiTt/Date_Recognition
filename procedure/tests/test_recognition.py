import os
from pathlib import Path
import unittest

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

from date_recognition.ocr import OCR, read_photo
from date_recognition.recognize import Field, parse_line, parse_side, recognize, select_fields, select_side
from date_recognition.rules import verify


class FieldTests(unittest.TestCase):
    def test_unlabelled_side_layout(self):
        self.assertEqual(parse_side("2026122600: 40"), ("PD", "20261226", "00:40"))
        self.assertEqual(parse_side("20261111 10：54"), ("PD", "20261111", "10:54"))
        for raw in ("20261111 25:00", "20261111 10:60", "202611111054",
                    "20261111 10:5", "2026O111 10:54", "LOT 20270129"):
            self.assertIsNone(parse_side(raw))
        pd_box = np.float32([[0, 0], [130, 0], [130, 26], [0, 26]])
        bb_box = np.float32([[0, 24], [85, 24], [85, 47], [0, 47]])
        pd = Field("PD", "20261226", "20261226 00:40", .99, pd_box, "00:40")
        bb = Field("BB", "20270129", "20270129", .99, bb_box)
        self.assertEqual(select_side([bb, pd])[1], "STABLE")
        self.assertEqual(select_side([pd])[1], "MISSING_FIELD")
        self.assertEqual(select_side([bb]), ({}, "MISSING_FIELD"))
        self.assertEqual(select_side([pd, bb, bb])[1], "AMBIGUOUS")
        for offset in ([0, -48], [0, 120], [64, 0]):
            bb.corners = bb_box + offset
            self.assertEqual(select_side([pd, bb])[1], "AMBIGUOUS")

    def test_strict_reading(self):
        self.assertEqual(parse_line("P:20261222"), ("PD", "20261222"))
        self.assertEqual(parse_line("E：20270204"), ("BB", "20270204"))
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
        short = Field("BB", "20270123", "E:20270123", 1, bb.corners)
        self.assertEqual(select_fields([pd, short])[1], "AMBIGUOUS")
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

    @unittest.skipUnless(os.environ.get("SIDE_SAMPLE"), "set SIDE_SAMPLE to the 469 x 227 side reference")
    def test_side_photo_and_variations(self):
        image = read_photo(os.environ["SIDE_SAMPLE"])
        self.assertEqual(image.shape[:2], (227, 469))
        jpeg = cv2.imencode(".jpg", image, [cv2.IMWRITE_JPEG_QUALITY, 80])[1]
        variants = {
            "original": image,
            "90": cv2.rotate(image, cv2.ROTATE_90_CLOCKWISE),
            "180": cv2.rotate(image, cv2.ROTATE_180),
            "270": cv2.rotate(image, cv2.ROTATE_90_COUNTERCLOCKWISE),
            "jpeg": cv2.imdecode(jpeg, cv2.IMREAD_COLOR),
            "smaller": cv2.resize(image, None, fx=.8, fy=.8, interpolation=cv2.INTER_AREA),
            "contrast": cv2.convertScaleAbs(image, alpha=.85, beta=28),
            "tilt": cv2.warpAffine(image, cv2.getRotationMatrix2D((235, 110), 8, 1), (469, 227)),
        }
        for name, photo in variants.items():
            with self.subTest(variant=name):
                fields, state = recognize(self.engine, photo)
                self.assertEqual(state, "STABLE")
                pd, bb = fields["PD"], fields["BB"]
                self.assertEqual((pd.digits, pd.time, bb.digits), ("20261226", "00:40", "20270129"))
                result = verify(pd.digits, bb.digits, days=35)
                self.assertEqual((result["expectedBb"], result["bbDeviationDays"]), ("2027-01-28", 1))
        for degraded in (image[:59], image[59:], cv2.GaussianBlur(image, (23, 23), 5)):
            self.assertNotEqual(recognize(self.engine, degraded)[1], "STABLE")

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
