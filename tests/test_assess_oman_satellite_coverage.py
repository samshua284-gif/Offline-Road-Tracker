import unittest
from shapely.geometry import box, mapping
from scripts.assess_oman_satellite_coverage import assess

class SatelliteCoverageTests(unittest.TestCase):
    def test_uses_union_of_scene_footprints_clipped_to_oman(self):
        boundary=box(0,0,10,10)
        report={"satelliteSources":[{"paginationComplete":True,"nextPageAvailable":False,
          "itemsScanned":20,"pagesScanned":1,"selectedScenes":[
            {"itemId":"a","geometry":mapping(box(0,0,6,10))},
            {"itemId":"b","geometry":mapping(box(4,0,10,10))}]}]}
        result=assess(report,boundary,"test-boundary")
        self.assertEqual(result["coveredAreaPercent"],100.0)
        self.assertEqual(result["uncoveredAreaPercent"],0.0)
        self.assertEqual(result["coverageStatus"],"footprint_assessment_only")

    def test_reports_partial_footprint_without_claiming_pixel_coverage(self):
        report={"satelliteSources":[{"paginationComplete":True,"nextPageAvailable":False,
          "itemsScanned":1,"pagesScanned":1,"selectedScenes":[
            {"itemId":"a","geometry":mapping(box(0,0,5,10))}]}]}
        result=assess(report,box(0,0,10,10),"test-boundary")
        self.assertEqual(result["coveredAreaPercent"],50.0)
        self.assertTrue(any("cloud-free pixel" in x for x in result["limitations"]))

    def test_rejects_truncated_stac_search(self):
        report={"satelliteSources":[{"paginationComplete":False,"nextPageAvailable":True,"selectedScenes":[]}]}
        with self.assertRaisesRegex(ValueError,"truncated"):
            assess(report,box(0,0,10,10),"test")

    def test_reports_scenes_without_geometry(self):
        report={"satelliteSources":[{"paginationComplete":True,"nextPageAvailable":False,
          "selectedScenes":[{"itemId":"missing","geometry":None},
            {"itemId":"valid","geometry":mapping(box(0,0,10,10))}]}]}
        result=assess(report,box(0,0,10,10),"test")
        self.assertEqual(result["scenesMissingGeometry"],["missing"])

if __name__ == "__main__":
    unittest.main()
