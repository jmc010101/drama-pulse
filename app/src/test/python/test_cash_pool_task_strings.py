"""Check the cash pool's localized countdown, progress and task labels."""
import unittest
import re
import xml.etree.ElementTree as ET
from pathlib import Path

RESOURCES = Path(__file__).resolve().parents[2] / "main" / "res"


class CashPoolTaskStringsTest(unittest.TestCase):
    def test_countdown_and_progress_arguments(self):
        for path in sorted(RESOURCES.glob("values*/cash_pool_strings.xml")):
            with self.subTest(locale=path.parent.name):
                strings = ET.parse(path)
                label = strings.findtext("string[@name='cash_pool_countdown']")
                self.assertTrue(label)
                self.assertNotIn("%", label)
                remaining = strings.findtext("plurals[@name='cash_pool_more_episodes']/item[@quantity='other']")
                self.assertIn("%1$s", remaining or "")
                for name in ("cash_pool_progress_minutes", "cash_pool_progress_seconds", "cash_pool_episodes"):
                    value = strings.findtext(f"string[@name='{name}']")
                    self.assertEqual(["%1$s", "%2$s"], re.findall(r"%\d+\$[a-z]", value or ""))

    def test_join_strings_are_translated_and_preserve_the_amount_argument(self):
        joins = {
            "cash_pool_ready_to_join", "cash_pool_join_now", "cash_pool_join_success_title",
            "cash_pool_join_membership", "cash_pool_join_description", "cash_pool_join_expected_prize",
            "cash_pool_join_view_tasks", "cash_pool_tasks_locked_until_join",
        }
        for path in sorted(RESOURCES.glob("values*/cash_pool_strings.xml")):
            strings = ET.parse(path)
            for name in joins:
                with self.subTest(locale=path.parent.name, name=name):
                    value = strings.findtext(f"string[@name='{name}']")
                    self.assertTrue(value)
                    placeholders = re.findall(r"%\d+\$[a-z]", value)
                    self.assertEqual(["%1$s"] if name == "cash_pool_join_membership" else [], placeholders)

    def test_english_drama_label_uses_the_configured_quantity(self):
        strings = ET.parse(RESOURCES / "values" / "cash_pool_strings.xml")
        dramas = strings.find("plurals[@name='cash_pool_task_dramas']")
        self.assertIsNotNone(dramas, "The drama task needs quantity-specific labels")
        self.assertEqual("Finish a drama", dramas.findtext("item[@quantity='one']"))
        self.assertEqual("Finish 2 dramas", dramas.findtext("item[@quantity='other']").replace("%1$s", "2"))

    def test_check_in_label_describes_today(self):
        for folder, expected in (("values", "Check in today"), ("values-zh-rCN", "当日完成签到")):
            with self.subTest(folder=folder):
                strings = ET.parse(RESOURCES / folder / "cash_pool_strings.xml")
                self.assertEqual(expected, strings.findtext("string[@name='cash_pool_task_check_in']"))

    def test_all_translations_support_multiple_dramas_and_a_countless_check_in_label(self):
        for path in sorted(RESOURCES.glob("values*/cash_pool_strings.xml")):
            with self.subTest(locale=path.parent.name):
                strings = ET.parse(path)
                self.assertIsNone(strings.find("string[@name='cash_pool_task_dramas']"))
                other = strings.findtext("plurals[@name='cash_pool_task_dramas']/item[@quantity='other']")
                self.assertIn("%1$s", other or "")
                check_in = strings.findtext("string[@name='cash_pool_task_check_in']")
                self.assertTrue(check_in)
                self.assertNotIn("%", check_in)
