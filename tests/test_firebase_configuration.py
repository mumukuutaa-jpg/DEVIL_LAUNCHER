"""Offline regression checks for the production Firebase Android configuration."""
import json
from pathlib import Path
import unittest
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]


class FirebaseConfigurationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.config = json.loads(
            (ROOT / "app_pojavlauncher/google-services.json").read_text()
        )

    def test_database_url_matches_owner_supplied_regional_instance(self):
        self.assertEqual(
            self.config["project_info"]["firebase_url"],
            "https://devil-launcher-default-rtdb.asia-southeast1.firebasedatabase.app",
        )

    def test_database_url_is_https_without_path_or_credentials(self):
        url = urlparse(self.config["project_info"]["firebase_url"])
        self.assertEqual(url.scheme, "https")
        self.assertFalse(url.username or url.password or url.query or url.fragment)
        self.assertIn(url.path, ("", "/"))

    def test_production_android_client_exists(self):
        packages = [c["client_info"]["android_client_info"]["package_name"]
                    for c in self.config["client"]]
        self.assertEqual(packages.count("com.devillauncher.pro"), 1)

    def test_existing_project_identity_is_preserved(self):
        self.assertEqual(self.config["project_info"]["project_id"], "devil-launcher")
        self.assertEqual(self.config["project_info"]["project_number"], "92394688137")


if __name__ == "__main__":
    unittest.main()
