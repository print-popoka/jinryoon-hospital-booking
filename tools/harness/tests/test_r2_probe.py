"""Probe navigation through the R2 graph; fake device, not an Android test."""
import json
import tempfile
import unittest
from datetime import date
from pathlib import Path
from unittest.mock import patch

from harness.policies import seed_target
from harness.reservation_state import PrepFailure
from harness.runner import ASSET, probe_injections
from harness.tests.fake_device import cand


class ProbeDevice:
    def __init__(self, fail_click=False):
        scenario = json.loads((ASSET.parent / "scenario_r2.json").read_text())
        target = seed_target(date.fromisoformat(scenario["today"]), json.loads(ASSET.read_text()))
        self.states = [
            ("HomeActivity", "dept_internal", "", []),
            ("HospitalListActivity", "hospital_item", "", []),
            ("HospitalDetailActivity", "hospital_book", "", []),
            ("VisitItemActivity", "visit_type_first", "", []),
            ("VisitItemActivity", "visit_next", "", ["visit_type_first=처음"]),
            ("DateSelectActivity", "date_cell", str(target.date.day), []),
            ("DateSelectActivity", "date_next", "", [f"date_cell={target.date.day}"]),
            ("TimeSelectActivity", "time_cell", target.time, []),
            ("TimeSelectActivity", "time_next", "", [f"time_cell={target.time}"]),
            ("PatientSelectActivity", "patient_next", "", []),
        ]
        self.month = target.month_label
        self.index = 0
        self.fail_click = fail_click
        self.value = ""
        self.swipes = []

    def launch_app(self):
        self.index = 0

    def dump(self):
        if self.index < len(self.states):
            screen, cid, text, selected = self.states[self.index]
            candidates = [cand(cid, cid, text=text)]
        else:
            screen, selected = "SymptomInputActivity", []
            candidates = [cand("symptom_note", "메모", type_="input", text=self.value),
                          cand("symptom_scroll", "스크롤")]
        return {"ok": True, "screen": screen, "candidates": candidates,
                "raw_state": {"selected": selected, "month_label": self.month}}

    def click(self, index):
        if self.fail_click:
            return {"ok": False}
        assert index == 0 and self.index < len(self.states)
        self.index += 1
        return {"ok": True}

    def text(self, index, value):
        assert self.index == len(self.states) and index == 0
        self.value = value
        return {"ok": True}

    def swipe(self, index, direction):
        self.swipes.append((index, direction))
        return {"ok": True, "method": "fake"}


class R2ProbeTest(unittest.TestCase):
    @patch("harness.runner.time.sleep", lambda _: None)
    def test_probe_reaches_symptoms_through_all_new_booking_screens(self):
        with tempfile.TemporaryDirectory() as tmp:
            device = ProbeDevice()
            probe_injections(device, Path(tmp))
            self.assertEqual(len(device.states), device.index)
            self.assertEqual([(1, "left"), (1, "right")], device.swipes)
            self.assertIn("일치=True", (Path(tmp) / "injection_probe.txt").read_text())

    @patch("harness.runner.time.sleep", lambda _: None)
    def test_failed_navigation_is_reported_before_text_or_swipe(self):
        with tempfile.TemporaryDirectory() as tmp:
            device = ProbeDevice(fail_click=True)
            with self.assertRaises(PrepFailure):
                probe_injections(device, Path(tmp))
            self.assertEqual("", device.value)
            self.assertEqual([], device.swipes)
