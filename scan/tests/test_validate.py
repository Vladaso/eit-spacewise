import unittest
from pathlib import Path

from eitscan.validate import clean_label, parse_known_height, run_file_path, upload_name, valid_job_id


class JobIdTest(unittest.TestCase):
    def test_accepts_run_names(self):
        for jid in ("20261109-025212-ab12cd", "sample-chair-1", "cli-x_1.2"):
            self.assertTrue(valid_job_id(jid), jid)

    def test_rejects_paths_and_junk(self):
        for jid in ("", "..", "a/b", "a\\b", "../runs", "a..b", ".hidden", "x" * 81, None, 5):
            self.assertFalse(valid_job_id(jid), jid)


class RunFilePathTest(unittest.TestCase):
    def test_allowed_files(self):
        runs = Path("/tmp/runs")
        self.assertEqual(run_file_path(runs, "j1", "result.json"), (runs / "j1" / "result.json").resolve())
        self.assertIsNotNone(run_file_path(runs, "j1", "frames/003.jpg"))

    def test_traversal_and_unlisted_files(self):
        runs = Path("/tmp/runs")
        for jid, name in (("j1", "../j2/result.json"), ("..", "result.json"), ("j1", "input/video.mp4"),
                          ("j1", "frames/../../x.jpg"), ("j1", "/etc/passwd"), ("j1", "frames/a.png")):
            self.assertIsNone(run_file_path(runs, jid, name), (jid, name))


class LabelTest(unittest.TestCase):
    def test_cleans(self):
        self.assertIsNone(clean_label(None))
        self.assertIsNone(clean_label("  \n\t "))
        self.assertEqual(clean_label("  my\tchair\x00 \u202e2 "), "my chair 2")
        self.assertEqual(len(clean_label("x" * 500)), 80)

    def test_html_is_kept_as_text(self):
        # escaping is the UI's job; the label itself is stored verbatim
        self.assertEqual(clean_label("<b>chair</b>"), "<b>chair</b>")


class KnownHeightTest(unittest.TestCase):
    def test_parses(self):
        self.assertIsNone(parse_known_height(None))
        self.assertIsNone(parse_known_height(""))
        self.assertIsNone(parse_known_height("null"))
        self.assertEqual(parse_known_height("82,5"), 82.5)
        self.assertEqual(parse_known_height(" 90 "), 90.0)
        self.assertEqual(parse_known_height(75), 75.0)

    def test_rejects(self):
        for v in ("abc", "nan", "inf", "-5", "0", "1e9", "0.5"):
            with self.assertRaises(ValueError, msg=v):
                parse_known_height(v)


class UploadNameTest(unittest.TestCase):
    def test_known_extensions(self):
        self.assertEqual(upload_name("IMG_0001.MOV", "video/quicktime", "video", "video"), "IMG_0001.mov")
        self.assertEqual(upload_name("photo.JPG", None, "image", "image"), "photo.jpg")

    def test_extension_from_content_type(self):
        self.assertEqual(upload_name("blob", "video/webm;codecs=vp9", "video", "video"), "blob.webm")
        self.assertEqual(upload_name("", "video/mp4", "video", "video"), "video.mp4")

    def test_strips_paths_and_unsafe_chars(self):
        self.assertEqual(upload_name("../../etc/x y.mp4", None, "video", "video"), "x_y.mp4")
        self.assertEqual(upload_name("C:\\Users\\a\\clip.mp4", None, "video", "video"), "clip.mp4")
        self.assertEqual(upload_name("...mp4", None, "video", "video"), "video.mp4")

    def test_rejects_other_types(self):
        with self.assertRaises(ValueError):
            upload_name("evil.sh", "text/x-shellscript", "video", "video")
        with self.assertRaises(ValueError):
            upload_name("clip.mp4", "video/mp4", "image", "image")


if __name__ == "__main__":
    unittest.main()
