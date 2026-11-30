import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from delivery.adapters import android_analytics as analytics


DEBUG_CONFIG = Path(__file__).resolve().parents[2] / "app/src/debug/google-services.json"


def sdk_config(package=analytics.PACKAGE, app_id=analytics.APP_ID, project=analytics.PROJECT_ID):
    return json.dumps(
        {
            "project_info": {"project_id": project, "project_number": "17775979634"},
            "client": [
                {
                    "client_info": {
                        "android_client_info": {"package_name": package},
                        "mobilesdk_app_id": app_id,
                    },
                    "api_key": [{"current_key": "AIza" + "x" * 35}],
                }
            ],
        }
    )


def resource_dump(name, value, package=analytics.PACKAGE):
    return f"Package '{package}':\n0x7f0a0001 - string/{name}\n\t(default) - [STR] \"{value}\"\n"


class AndroidAnalyticsTest(unittest.TestCase):
    def test_release_configuration_is_validated_before_replacing_the_file(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            target = root / "app/src/release/google-services.json"
            analytics.configure(root, sdk_config())
            for invalid in (
                "",
                "{",
                DEBUG_CONFIG.read_text(),
                sdk_config(package="other.app"),
                sdk_config(project="other-project"),
                sdk_config(app_id="1:123:android:abcd"),
            ):
                with self.subTest(input=invalid), self.assertRaises(ValueError):
                    analytics.configure(root, invalid)
                self.assertEqual(target.read_text(), sdk_config())

    def test_packaged_identifiers_must_match_in_the_android_app(self):
        project = resource_dump("project_id", analytics.PROJECT_ID)
        app = resource_dump("google_app_id", analytics.APP_ID)
        with patch.object(
            analytics.subprocess, "check_output", side_effect=[analytics.PACKAGE, project, app]
        ):
            analytics.verify(Path("app.aab"), Path("bundletool.jar"))

        invalid = [
            ["other.package"],
            [analytics.PACKAGE, ""],
            [analytics.PACKAGE, resource_dump("project_id", "chess-tournament-placeholder")],
            [analytics.PACKAGE, resource_dump("project_id", analytics.PROJECT_ID, "other.package")],
            [analytics.PACKAGE, project, resource_dump("google_app_id", "1:123:android:abcd")],
            [analytics.PACKAGE, project, app + '\t(fr) - [STR] "other-app"\n'],
        ]
        for output in invalid:
            with self.subTest(output=output), patch.object(
                analytics.subprocess, "check_output", side_effect=output
            ), self.assertRaises(ValueError):
                analytics.verify(Path("app.aab"), Path("bundletool.jar"))
