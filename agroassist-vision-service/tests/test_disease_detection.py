import importlib.util
import io
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import patch


SERVICE_DIR = Path(__file__).resolve().parents[1]
ROUTE_PATH = SERVICE_DIR / "routers" / "disease_detection.py"


class FakeImage:
    def convert(self, _mode):
        return self


class FakeFile:
    filename = "leaf.jpg"

    async def read(self):
        return b"test image"


class FakeBoxes:
    def __init__(self, confidences, classes):
        self.conf = types.SimpleNamespace(tolist=lambda: confidences)
        self.cls = types.SimpleNamespace(tolist=lambda: classes)

    def __len__(self):
        return len(self.conf.tolist())


class FakeResult:
    def __init__(self, boxes):
        self.boxes = boxes


class FakeModel:
    def __init__(self, names, boxes):
        self.names = names
        self.boxes = boxes
        self.info_called = False
        self.called = False

    def info(self):
        self.info_called = True

    def __call__(self, _image):
        self.called = True
        return [FakeResult(self.boxes)]


class DiseaseDetectionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        sys.path.insert(0, str(SERVICE_DIR))
        ultralytics = types.ModuleType("ultralytics")
        ultralytics.YOLO = object
        python_multipart = types.ModuleType("python_multipart")
        python_multipart.__version__ = "0.0.13"
        pil = types.ModuleType("PIL")
        pil.Image = types.SimpleNamespace(open=lambda _file: FakeImage())
        cls.module_stubs = {
            "ultralytics": ultralytics,
            "python_multipart": python_multipart,
            "PIL": pil,
        }
        with patch.dict(sys.modules, cls.module_stubs):
            spec = importlib.util.spec_from_file_location("disease_detection_tested", ROUTE_PATH)
            cls.route = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(cls.route)

    @classmethod
    def tearDownClass(cls):
        sys.path.remove(str(SERVICE_DIR))

    def run_route(self, crop, models):
        paths = []

        def make_model(path):
            paths.append(path)
            return models[len(paths) - 1]

        with patch.dict(sys.modules, self.module_stubs), patch.object(self.route, "YOLO", side_effect=make_model):
            coroutine = self.route.predict_disease(FakeFile(), crop)
            try:
                coroutine.send(None)
            except StopIteration as completed:
                response = completed.value
            else:
                self.fail("The test upload unexpectedly suspended while reading")
        return response, paths

    def test_second_model_labels_are_used_for_second_model_crop(self):
        model = FakeModel({0: "banana_black_sigatoka"}, FakeBoxes([0.93], [0]))
        response, paths = self.run_route("banana", [model])
        self.assertEqual([self.route.MODEL2_PATH], paths)
        self.assertIn("banana_black_sigatoka", response["message"])
        self.assertTrue(model.called)

    def test_first_model_is_selected_for_supported_crop(self):
        model = FakeModel({0: "tomato_early_blight"}, FakeBoxes([0.88], [0]))
        response, paths = self.run_route("tomato", [model])
        self.assertEqual([self.route.MODEL1_PATH], paths)
        self.assertIn("tomato_early_blight", response["message"])

    def test_empty_model_result_returns_no_detection_message(self):
        model = FakeModel({0: "unused"}, FakeBoxes([], []))
        response, _paths = self.run_route("tomato", [model])
        self.assertEqual("unable to detect disease", response["message"])


if __name__ == "__main__":
    unittest.main()
