"""Cloud-free chain order: satellite first, hybrid and bundle follow.

All package workflows share one concurrency group with
cancel-in-progress false, so GitHub keeps one running and one pending
run per group and cancels extra pending runs. A push touching shared
trigger paths (audit script, source catalog) starts satellite, road
and terrain together and the pending satellite/hybrid runs get
cancelled. The satellite-first chain must therefore be started by a
push touching satellite-only paths; hybrid then follows via
workflow_run on satellite success and the country bundle follows
hybrid, with no road/terrain competition.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
WORKFLOWS = ROOT / ".github" / "workflows"


def workflow(name):
    return (WORKFLOWS / name).read_text(encoding="utf-8")


class SatelliteTriggerPriorityTest(unittest.TestCase):
    def test_shared_concurrency_group_serializes_packages(self):
        for name in ("build-oman-satellite-package.yml",
                     "build-oman-hybrid-package.yml",
                     "build-oman-country-bundle.yml",
                     "build-oman-road-package.yml",
                     "build-oman-terrain-package.yml"):
            text = workflow(name)
            self.assertIn("group: oman-offline-data-release", text, name)
            self.assertIn("cancel-in-progress: false", text, name)

    def test_hybrid_follows_satellite_and_bundle_follows_hybrid(self):
        hybrid = workflow("build-oman-hybrid-package.yml")
        self.assertIn("workflow_run:", hybrid)
        self.assertIn(
            "Build and publish verified Oman satellite package", hybrid)
        bundle = workflow("build-oman-country-bundle.yml")
        self.assertIn("workflow_run:", bundle)
        self.assertIn(
            "Build and publish verified Oman Hybrid package", bundle)

    def test_satellite_script_is_satellite_only_trigger(self):
        satellite = workflow("build-oman-satellite-package.yml")
        self.assertIn('"scripts/build_oman_satellite_package.py"', satellite)
        for name in ("build-oman-hybrid-package.yml",
                     "build-oman-road-package.yml",
                     "build-oman-terrain-package.yml",
                     "build-oman-country-bundle.yml"):
            self.assertNotIn(
                "scripts/build_oman_satellite_package.py",
                workflow(name), name)
        script = (ROOT / "scripts/build_oman_satellite_package.py").read_text(
            encoding="utf-8")
        self.assertIn("Trigger priority: satellite publishes first", script)
        self.assertIn("DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT = 99.0", script)


if __name__ == "__main__":
    unittest.main()
