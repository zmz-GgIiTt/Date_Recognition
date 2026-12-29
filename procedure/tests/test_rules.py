import csv
import unittest
from datetime import date
from pathlib import Path

from date_recognition.rules import parse_code_date, verify


CASES = Path(__file__).resolve().parents[1] / "docs" / "mvp" / "03-判定用例.csv"


def int_or_none(value):
    return int(value) if value else None


class DateRulesTests(unittest.TestCase):
    def test_custom_deduction(self):
        for deduction, expected, deviation, status in (
            (0, "2027-01-30", -1, "FAIL"),
            (1, "2027-01-29", 0, "PASS"),
            (2, "2027-01-28", 1, "FAIL"),
            (35, "2026-12-26", 34, "FAIL"),
        ):
            with self.subTest(deduction=deduction):
                result = verify("20261226", "20270129", days=35, deduction=deduction)
                self.assertEqual((result["expectedBb"], result["bbDeviationDays"], result["status"]),
                                 (expected, deviation, status))
        self.assertEqual(verify("20280228", "20280229", days=2, deduction=1)["status"], "PASS")
        self.assertEqual(verify("20261226", "20261226", days=1, deduction=1)["status"], "PASS")
        self.assertEqual(verify("20261226", "20270129", days=35, deduction=1,
                                order_pd="2026-12-25")["reasons"], ["PD_DIFF"])

    def test_invalid_deduction(self):
        for deduction in (-1, 36, True, None, 1.5, "1"):
            with self.subTest(deduction=deduction):
                result = verify("20261226", "20270129", days=35, deduction=deduction)
                self.assertEqual(result["reasons"], ["INVALID_RULE"])
                self.assertIsNone(result["expectedBb"])
        self.assertEqual(verify("20261226", "20261226", days=0, deduction=0)["status"], "REVIEW")
        self.assertEqual(verify("99991231", "99991231", days=1, deduction=0)["status"], "REVIEW")

    def test_documented_cases(self):
        with CASES.open(encoding="utf-8-sig", newline="") as stream:
            rows = list(csv.DictReader(stream))
        self.assertGreaterEqual(len(rows), 28)
        for row in rows:
            with self.subTest(case=row["id"], scenario=row["scenario"]):
                actual = verify(
                    row["pd8"] or None,
                    row["bb8"] or None,
                    days=int_or_none(row["days"]),
                    order_pd=row["orderPd"] or None,
                    reading=row["reading"],
                )
                self.assertEqual(actual, {
                    "status": row["status"],
                    "reasons": row["reasons"].split("|"),
                    "orderPd": row["orderPd"] or None,
                    "expectedBb": row["expectedBb"] or None,
                    "bbDeviationDays": int_or_none(row["bbDeviationDays"]),
                    "pdDeviationDays": int_or_none(row["pdDeviationDays"]),
                })

    def test_missing_readings_require_review_even_with_known_rule(self):
        for pd, bb in [(None, None), ("", "20270123"), ("20261221", None)]:
            with self.subTest(pd=pd, bb=bb):
                result = verify(pd, bb, days=35, order_pd="2026-12-21")
                self.assertEqual(result["status"], "REVIEW")
                self.assertEqual(result["reasons"], ["MISSING_FIELD"])
                self.assertIsNone(result["expectedBb"])

    def test_unreliable_reading_cannot_pass_using_matching_digits(self):
        for reason in ("AMBIGUOUS", "CONFLICT", "LOW_CONFIDENCE"):
            with self.subTest(reason=reason):
                result = verify("20261221", "20270123", days=35, reading=reason)
                self.assertEqual(result["status"], "REVIEW")
                self.assertEqual(result["reasons"], [reason])

    def test_no_ocr_repairs_or_lenient_dates(self):
        for raw in ("2026122", "202612211", "2O261221", "２０２６１２２１", "20261221\n", "2026-12-21"):
            with self.subTest(raw=raw):
                self.assertIsNone(parse_code_date(raw))
                self.assertEqual(verify(raw, "20270123", days=35)["status"], "REVIEW")
        for raw in ("19000229", "00000101", "20260001", "20261200"):
            with self.subTest(raw=raw):
                self.assertIsNone(parse_code_date(raw))
                self.assertEqual(verify(raw, "20270123")["reasons"], ["INVALID_PD"])
        self.assertEqual(parse_code_date("20000229"), date(2000, 2, 29))

    def test_invalid_order_does_not_pass(self):
        for raw in ("", "20270229", "2027-02-29", "2026-12-2", "2026-W52-1"):
            with self.subTest(order=raw):
                result = verify("20261221", "20270123", days=35, order_pd=raw)
                self.assertEqual(result["status"], "REVIEW")
                self.assertEqual(result["reasons"], ["INVALID_ORDER_PD"])
                self.assertEqual(result["bbDeviationDays"], 0)

    def test_invalid_or_unrepresentable_rule(self):
        for days in (True, 35.0, "35", -1, 10**30):
            with self.subTest(days=days):
                result = verify("20261221", "20270123", days=days)
                self.assertEqual(result["reasons"], ["INVALID_RULE"])
        self.assertEqual(verify("99991231", "99991231", days=3)["status"], "REVIEW")
        self.assertEqual(verify("99991231", "99991231", days=2)["status"], "PASS")


if __name__ == "__main__":
    unittest.main()
