import tempfile
import unittest
from pathlib import Path

from collect import delta, read, releases, telegram, update


class Statistics(unittest.TestCase):
    def test_assets(self):
        def release(name, key, draft=False):
            return dict(draft=draft, prerelease=False, assets=[
                dict(name=name, state="uploaded", id=key, download_count=5, created_at="2025")])
        data = releases([[release("a.apk", 1), release("debug.apk", 2, True)],
                         [release("a.msi", 3), release("a-Portable.zip", 4), release("a.mapping.txt.gz", 5)]])
        self.assertEqual(list(data), ["1", "3", "4"])
        self.assertEqual(delta({"1": [0, 6, "2025"], "3": [1, 2, "2025"]}, data, "2024"), [0, 3, 5])
        self.assertEqual(delta({}, data, "2026"), [0, 0, 0])
        with self.assertRaises(ValueError):
            releases([])

    def test_public_channel(self):
        text = ('data-post="PinPlannerApp/9" href="https://github.com/Sonnik73/Pin/releases/tag/v1.44" '
                '<span class="tgme_widget_message_views">1.2K</span>'
                '<time datetime="2026-03-02T03:00:00+03:00">')
        self.assertEqual(telegram(text), {"9": ["2026-03-02T00:00:00Z", "1.2K", "v1.44"]})
        with self.assertRaises(ValueError):
            telegram("")

    def test_first_repeat_gap_and_post(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            for i in range(1, 11):
                posts = {"9": ["2026-01-08T10:00:00Z", "50", "v1.44"]} if i >= 9 else {}
                update(folder, f"2026-01-{i:02}T00:00:00Z",
                       {"1": [0, i if i < 10 else 14, "2025"], "2": [1, 2*i, "2025"]}, posts)
            update(folder, "2026-01-10T20:00:00Z", {}, {})
            rows = read(folder / "daily.csv")
            self.assertEqual(len(rows), 10)
            self.assertEqual(rows[0][4:7], ["", "", ""])
            self.assertEqual(rows[-1][4:7], ["5", "2", "0"])
            self.assertIn("5.0 / 1.0 | 2.0 / 2.0", (folder / "README.md").read_text())
            update(folder, "2026-01-12T00:00:00Z", {"1": [0, 16, "2025"], "2": [1, 20, "2025"]}, {})
            self.assertIn("48.0 | 2", (folder / "README.md").read_text())
